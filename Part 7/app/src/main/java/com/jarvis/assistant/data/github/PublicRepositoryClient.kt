package com.jarvis.assistant.data.github

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import org.json.JSONException
import org.json.JSONObject

data class PublicRepositoryMetadata(
    val fullName: String,
    val defaultBranch: String,
    val archived: Boolean,
    val webUrl: String,
)

sealed interface PublicRepositoryResult {
    data class Found(val repository: PublicRepositoryMetadata) : PublicRepositoryResult
    data class Unavailable(val reason: Reason) : PublicRepositoryResult
    enum class Reason { INVALID_INPUT, NOT_FOUND, RATE_LIMITED, NETWORK, INVALID_RESPONSE }
}

/** A single unauthenticated GET to GitHub for one explicitly submitted public repository. */
class PublicRepositoryClient {
    suspend fun fetch(input: String): PublicRepositoryResult {
        val repository = canonicalInput(input) ?: return unavailable(PublicRepositoryResult.Reason.INVALID_INPUT)
        val request = Request.Builder()
            .url("https://api.github.com/repos/$repository")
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
                            decodeResponse(it, repository)
                        } catch (_: IOException) {
                            unavailable(PublicRepositoryResult.Reason.NETWORK)
                        } catch (_: JSONException) {
                            unavailable(PublicRepositoryResult.Reason.INVALID_RESPONSE)
                        }
                    }
                    if (continuation.isActive) continuation.resume(result)
                }
            })
        }
    }

    private fun decodeResponse(response: Response, requestedName: String): PublicRepositoryResult {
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
        val json = JSONObject(payload)
        val fullName = json.opt("full_name") as? String
        val defaultBranch = json.opt("default_branch") as? String
        val archived = json.opt("archived") as? Boolean
        if (fullName == null || !validFullName(fullName) || !fullName.equals(requestedName, ignoreCase = true) ||
            defaultBranch.isNullOrBlank() || defaultBranch.length > 255 ||
            defaultBranch.any { it.isWhitespace() || Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt() } ||
            archived == null || json.opt("private") != false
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

    private companion object {
        const val MAX_RESPONSE_BYTES = 256 * 1024
        const val WEB_PREFIX = "https://github.com/"
        val owner = Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?")
        val name = Regex("[A-Za-z0-9_.-]{1,100}")
        val http = OkHttpClient.Builder()
            .callTimeout(12, TimeUnit.SECONDS)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(7, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build()

        fun unavailable(reason: PublicRepositoryResult.Reason) = PublicRepositoryResult.Unavailable(reason)

        fun canonicalInput(raw: String): String? {
            if (raw.length > 160) return null
            val trimmed = raw.trim()
            val fullName = if (trimmed.startsWith(WEB_PREFIX, ignoreCase = true)) {
                trimmed.substring(WEB_PREFIX.length)
            } else trimmed
            return fullName.takeIf(::validFullName)
        }

        fun validFullName(value: String): Boolean {
            val segments = value.split('/', limit = 3)
            if (segments.size != 2) return false
            val (account, repository) = segments
            return owner.matches(account) && name.matches(repository) && repository != "." && repository != ".."
        }
    }
}
