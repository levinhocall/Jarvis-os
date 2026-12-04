package com.jarvis.assistant.data.github

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody

data class PublicRepositoryMetadata(
    val fullName: String,
    val defaultBranch: String,
    val archived: Boolean,
    val webUrl: String,
)

sealed interface PublicRepositoryResult {
    data class Found(val repository: PublicRepositoryMetadata) : PublicRepositoryResult
    data class BranchFound(val head: PublicBranchHead) : PublicRepositoryResult
    data class Unavailable(val reason: Reason) : PublicRepositoryResult
    enum class Reason { INVALID_INPUT, NOT_FOUND, RATE_LIMITED, NETWORK, INVALID_RESPONSE }
}

data class PublicBranchHead(val branch: String, val sha: String)

/** One bounded, unauthenticated GitHub GET for each explicit lookup. */
class PublicRepositoryClient {
    suspend fun fetch(input: String): PublicRepositoryResult {
        val repository = canonicalInput(input) ?: return unavailable(PublicRepositoryResult.Reason.INVALID_INPUT)
        return request(API.newBuilder().addPathSegments("repos/$repository").build()) {
            decodeRepository(it, repository)
        }
    }

    suspend fun fetchDefaultBranch(repository: PublicRepositoryMetadata): PublicRepositoryResult {
        val target = branchEndpoint(repository) ?: return unavailable(PublicRepositoryResult.Reason.INVALID_INPUT)
        return request(target) { data ->
            decodeBranch(data, repository)?.let { PublicRepositoryResult.BranchFound(it) }
                ?: unavailable(PublicRepositoryResult.Reason.INVALID_RESPONSE)
        }
    }

    private suspend fun request(url: HttpUrl, decode: (JsonObject) -> PublicRepositoryResult): PublicRepositoryResult {
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2026-03-10")
            .header("User-Agent", "JARVIS-OS")
            .build()
        return suspendCancellableCoroutine { continuation ->
            val call = http.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            if (!continuation.isActive) return@suspendCancellableCoroutine
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resume(unavailable(PublicRepositoryResult.Reason.NETWORK))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = response.use {
                        if (!continuation.isActive) return
                        try {
                            decodeResponse(it, decode)
                        } catch (_: IOException) {
                            unavailable(PublicRepositoryResult.Reason.NETWORK)
                        } catch (_: JsonParseException) {
                            unavailable(PublicRepositoryResult.Reason.INVALID_RESPONSE)
                        }
                    }
                    if (continuation.isActive) continuation.resume(result)
                }
            })
        }
    }

    private fun decodeResponse(response: Response, decode: (JsonObject) -> PublicRepositoryResult): PublicRepositoryResult {
        val reason = when (response.code) {
            200 -> null
            404 -> PublicRepositoryResult.Reason.NOT_FOUND
            429 -> PublicRepositoryResult.Reason.RATE_LIMITED
            403 -> if (response.header("X-RateLimit-Remaining") == "0" || response.header("Retry-After") != null) {
                PublicRepositoryResult.Reason.RATE_LIMITED
            } else PublicRepositoryResult.Reason.NETWORK
            in 500..599 -> PublicRepositoryResult.Reason.NETWORK
            else -> PublicRepositoryResult.Reason.INVALID_RESPONSE
        }
        if (reason != null) return unavailable(reason)
        val payload = response.body?.readBounded() ?: return unavailable(PublicRepositoryResult.Reason.INVALID_RESPONSE)
        val json = JsonParser.parseString(payload)
        return if (json.isJsonObject) decode(json.asJsonObject)
        else unavailable(PublicRepositoryResult.Reason.INVALID_RESPONSE)
    }

    private fun decodeRepository(json: JsonObject, requestedName: String): PublicRepositoryResult {
        val fullName = json.get("full_name").stringValue()
        val defaultBranch = json.get("default_branch").stringValue()
        val archived = json.get("archived").booleanValue()
        if (fullName == null || !validFullName(fullName) || !fullName.equals(requestedName, ignoreCase = true) ||
            defaultBranch == null || !validBranch(defaultBranch) || archived == null ||
            json.get("private").booleanValue() != false
        ) return unavailable(PublicRepositoryResult.Reason.INVALID_RESPONSE)
        return PublicRepositoryResult.Found(
            PublicRepositoryMetadata(fullName, defaultBranch, archived, "https://github.com/$fullName"),
        )
    }

    private fun ResponseBody.readBounded(): String? {
        if (contentLength() > MAX_RESPONSE_BYTES) return null
        val input = byteStream()
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > MAX_RESPONSE_BYTES) return null
            output.write(buffer, 0, count)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    companion object {
        private val API = requireNotNull("https://api.github.com/".toHttpUrlOrNull())
        private val COMMIT_SHA = Regex("[0-9a-f]{40}")

        internal fun branchEndpoint(repo: PublicRepositoryMetadata): HttpUrl? {
            if (!validFullName(repo.fullName) || !validBranch(repo.defaultBranch)) return null
            return API.newBuilder().addPathSegments("repos/${repo.fullName}/branches")
                .addPathSegment(repo.defaultBranch).build()
        }

        internal fun decodeBranch(json: JsonObject, repo: PublicRepositoryMetadata): PublicBranchHead? {
            if (branchEndpoint(repo) == null) return null
            val name = json.get("name").stringValue() ?: return null
            if (name != repo.defaultBranch) return null
            val commit = json.get("commit")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
            val sha = commit.get("sha").stringValue()?.takeIf(COMMIT_SHA::matches) ?: return null
            val source = commit.get("url").stringValue()?.toHttpUrlOrNull() ?: return null
            val expected = API.newBuilder().addPathSegments("repos/${repo.fullName}/commits/$sha").build()
            if (source != expected) return null
            return PublicBranchHead(name, sha)
        }

        private fun JsonElement?.stringValue(): String? =
            this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

        private fun JsonElement?.booleanValue(): Boolean? =
            this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean

        private fun validBranch(branch: String): Boolean =
            branch.isNotBlank() && branch.length <= 255 &&
                branch.none { it.isWhitespace() || it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() } &&
                branch.split('/').none { it.isBlank() || it == "." || it == ".." } &&
                branch.none { it == '\\' || it == '?' || it == '#' }

        private const val MAX_RESPONSE_BYTES = 256 * 1024
        private const val WEB_PREFIX = "https://github.com/"
        private val owner = Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?")
        private val name = Regex("[A-Za-z0-9_.-]{1,100}")
        private val http = OkHttpClient.Builder()
            .callTimeout(12, TimeUnit.SECONDS)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(7, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build()

        private fun unavailable(reason: PublicRepositoryResult.Reason) = PublicRepositoryResult.Unavailable(reason)

        private fun canonicalInput(raw: String): String? {
            if (raw.length > 160) return null
            val trimmed = raw.trim()
            val fullName = if (trimmed.startsWith(WEB_PREFIX, ignoreCase = true)) {
                trimmed.substring(WEB_PREFIX.length)
            } else trimmed
            return fullName.takeIf(::validFullName)
        }

        private fun validFullName(value: String): Boolean {
            val segments = value.split('/', limit = 3)
            if (segments.size != 2) return false
            val (account, repository) = segments
            return owner.matches(account) && name.matches(repository) && repository != "." && repository != ".."
        }
    }
}
