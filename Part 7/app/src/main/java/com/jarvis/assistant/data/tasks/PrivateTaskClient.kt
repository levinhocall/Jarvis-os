package com.jarvis.assistant.data.tasks

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer

enum class PrivateStorageReadiness { READABLE, NOT_READY }

enum class PrivateTaskStatus { QUEUED, RUNNING, SUCCEEDED, FAILED, CANCELLED }

data class PrivateTask(
    val id: String,
    val status: PrivateTaskStatus,
    val databaseReadable: Boolean = false,
)
data class PrivateTaskCancellation(val task: PrivateTask, val cancelled: Boolean)

/** Messages deliberately omit the origin, credentials, request body and server response body. */
class PrivateTaskClientException internal constructor(
    message: String,
    internal val ownerTokenRejected: Boolean = false,
) : IOException(message)

/** Opt-in client for private storage readiness and the single local health-check task. */
class PrivateTaskClient internal constructor(origin: String, private val transport: Call.Factory) {
    constructor(origin: String) : this(origin, HTTP)

    private val base = parseOrigin(origin)
    internal val serverOrigin: String get() = base.toString()

    private enum class Endpoint(val segment: String) { TASKS("tasks"), READINESS("ready") }
    private data class Payload(val statusCode: Int, val json: JsonObject)

    suspend fun checkStorageReadiness(bearerToken: String): PrivateStorageReadiness {
        val payload = call("GET", bearerToken, endpoint = Endpoint.READINESS)
        return decodeReadiness(payload.statusCode, payload.json)
    }

    suspend fun submitHealthCheck(
        bearerToken: String,
        requestKey: String = UUID.randomUUID().toString(),
    ): PrivateTask {
        require(REQUEST_KEY.matches(requestKey)) { "Invalid task request key." }
        val payload = JsonObject().apply {
            addProperty("kind", "local_health_check")
            addProperty("request_key", requestKey)
        }.toString().toRequestBody(JSON)
        return call("POST", bearerToken, body = payload, status = 202).let { decodeTask(it.json, null) }
    }

    suspend fun getTask(bearerToken: String, id: String): PrivateTask =
        call("GET", bearerToken, id).let { decodeTask(it.json, id) }

    suspend fun cancelTask(bearerToken: String, id: String): PrivateTaskCancellation {
        val json = call("DELETE", bearerToken, id).json
        val task = decodeTask(json, id)
        val cancelled = json.get("cancelled").booleanValue() ?: throw invalidResponse()
        if (cancelled && task.status != PrivateTaskStatus.CANCELLED) throw invalidResponse()
        return PrivateTaskCancellation(task, cancelled)
    }

    private suspend fun call(
        method: String,
        bearerToken: String,
        id: String? = null,
        body: RequestBody? = null,
        status: Int = 200,
        endpoint: Endpoint = Endpoint.TASKS,
    ): Payload {
        require(BEARER.matches(bearerToken)) { "Enter a valid private task server bearer token." }
        require(id == null || TASK_ID.matches(id)) { "Invalid task identifier." }
        val target = base.newBuilder()
            .addPathSegment("v1").addPathSegment(endpoint.segment)
            .apply { if (id != null) addPathSegment(id) }
            .build()
        val request = Request.Builder()
            .url(target)
            .header("Authorization", "Bearer $bearerToken")
            .header("Accept", "application/json")
            .method(method, body)
            .build()
        return suspendCancellableCoroutine { continuation ->
            val call = transport.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(PrivateTaskClientException("Private task server could not be reached."))
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        Result.success(response.use {
                            val json = readJson(it, status, endpoint == Endpoint.READINESS)
                            Payload(it.code, json)
                        })
                    } catch (error: Exception) {
                        Result.failure(error)
                    }
                    if (!continuation.isActive) return
                    result.fold(
                        { continuation.resume(it) },
                        { error ->
                            continuation.resumeWithException(
                                error as? PrivateTaskClientException ?: invalidResponse()
                            )
                        },
                    )
                }
            })
        }
    }

    private fun readJson(response: Response, expectedStatus: Int, allowNotReady: Boolean): JsonObject {
        if (response.code != expectedStatus && !(allowNotReady && response.code == 503)) {
            throw PrivateTaskClientException(when (response.code) {
                in 300..399 -> "Private task server redirects are not allowed."
                401, 403 -> "Private task server rejected the bearer token."
                404 -> "Private task or endpoint was not found."
                409 -> "The task request key conflicts with another request."
                429 -> "Private task server is at capacity. Try again later."
                503 -> "Private task service is not available."
                else -> "Private task server could not complete the request."
            }, ownerTokenRejected = response.code == 401 || response.code == 403)
        }
        val body = response.body ?: throw invalidResponse()
        if (body.contentType()?.let { it.type == "application" && it.subtype == "json" } != true ||
            body.contentLength() > MAX_RESPONSE_BYTES
        ) throw invalidResponse()
        val source = body.source()
        val buffer = Buffer()
        while (buffer.size <= MAX_RESPONSE_BYTES) {
            val read = source.read(buffer, MAX_RESPONSE_BYTES + 1L - buffer.size)
            if (read == -1L) break
        }
        if (buffer.size > MAX_RESPONSE_BYTES) throw invalidResponse()
        return JsonParser.parseString(buffer.readUtf8()).asJsonObject
    }

    companion object {
        private val REQUEST_KEY = Regex("[A-Za-z0-9_.:-]{1,128}")
        private val TASK_ID = Regex("[0-9a-f]{32}")
        private val BEARER = Regex("[A-Za-z0-9._~+/-]{32,1024}={0,8}")
        private const val MAX_RESPONSE_BYTES = 8_192L
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val HTTP = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .writeTimeout(3, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()

        internal fun parseOrigin(origin: String): HttpUrl {
            val invalid = "Use an HTTPS server origin with no path, credentials, query, or fragment."
            require(origin.length in 1..512 && origin.none { it.isWhitespace() || it.isISOControl() || it == '\\' }) { invalid }
            val uri = runCatching { URI(origin) }.getOrNull() ?: throw IllegalArgumentException(invalid)
            require(uri.scheme.equals("https", true) && uri.host != null && uri.rawUserInfo == null &&
                uri.rawQuery == null && uri.rawFragment == null && (uri.rawPath.isEmpty() || uri.rawPath == "/")
            ) { invalid }
            return origin.toHttpUrlOrNull() ?: throw IllegalArgumentException(invalid)
        }

        internal fun sameOrigin(first: String?, second: String): Boolean =
            first != null && runCatching { parseOrigin(first) == parseOrigin(second) }.getOrDefault(false)

        internal fun decodeReadiness(statusCode: Int, json: JsonObject): PrivateStorageReadiness {
            val status = json.get("status").stringValue()
            val readable = json.get("storage_ready").booleanValue()
            return when {
                statusCode == 200 && status == "ready" && readable == true -> PrivateStorageReadiness.READABLE
                statusCode == 503 && status == "not_ready" && readable == false -> PrivateStorageReadiness.NOT_READY
                else -> throw invalidResponse()
            }
        }

        internal fun decodeTask(json: JsonObject, expectedId: String?): PrivateTask {
            val id = json.get("id").stringValue() ?: throw invalidResponse()
            if (!TASK_ID.matches(id) || (expectedId != null && id != expectedId)) throw invalidResponse()
            val state = when (json.get("status").stringValue()) {
                "queued" -> PrivateTaskStatus.QUEUED
                "running" -> PrivateTaskStatus.RUNNING
                "succeeded" -> PrivateTaskStatus.SUCCEEDED
                "failed" -> PrivateTaskStatus.FAILED
                "cancelled" -> PrivateTaskStatus.CANCELLED
                else -> throw invalidResponse()
            }
            val result = json.get("result")
            if (result == null || result.isJsonNull) return PrivateTask(id, state)
            if (state != PrivateTaskStatus.SUCCEEDED ||
                json.get("kind").stringValue() != "local_health_check" ||
                !result.isJsonObject || result.asJsonObject.get("database_reachable").booleanValue() != true
            ) throw invalidResponse()
            return PrivateTask(id, state, databaseReadable = true)
        }

        private fun JsonElement?.stringValue(): String? =
            this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

        private fun JsonElement?.booleanValue(): Boolean? =
            this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean

        private fun invalidResponse() = PrivateTaskClientException("Private task server returned an invalid response.")
    }
}
