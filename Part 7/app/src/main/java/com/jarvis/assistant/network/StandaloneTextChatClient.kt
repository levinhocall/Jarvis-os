package com.jarvis.assistant.network

import com.jarvis.assistant.automation.agent.awaitCouncilResponse
import com.jarvis.assistant.data.preferences.AppPreferences
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Sends only the current explicitly submitted text, without Live audio, tools or memory. */
internal class StandaloneTextChatClient(private val preferences: AppPreferences) {
    suspend fun reply(message: String): String {
        val body = StandaloneTextChatProtocol.request(message)
        val key = preferences.getNextActiveKey("gemini")?.trim().orEmpty()
        check(key.isNotEmpty()) { "Missing Gemini configuration." }
        val model = GeminiModelCatalog.resolve(key, GeminiRequestKind.FAST_TEXT)
        val response = http.newCall(
            Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/$model:generateContent")
                .header("x-goog-api-key", key)
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
        ).awaitCouncilResponse()
        when (response.code) {
            429 -> preferences.reportKeyRateLimit("gemini", key)
            401 -> preferences.reportKeyInvalid("gemini", key)
        }
        if (!response.isSuccessful) throw IOException("Text provider rejected the request.")
        val reply = StandaloneTextChatProtocol.reply(response.body)
        preferences.reportKeySuccess("gemini", key)
        return reply
    }

    private companion object {
        val http = OkHttpClient.Builder()
            .callTimeout(35, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .build()
    }
}
