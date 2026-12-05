package com.jarvis.assistant.network

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException

internal object StandaloneTextChatProtocol {
    const val MAX_INPUT_CHARS = 8000

    fun request(message: String): String {
        require(message.isNotBlank() && message.length <= MAX_INPUT_CHARS)
        return JsonObject().apply {
            add("contents", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("role", "user")
                    add("parts", JsonArray().apply { add(JsonObject().apply { addProperty("text", message) }) })
                })
            })
            add("generationConfig", JsonObject().apply { addProperty("maxOutputTokens", 1600) })
        }.toString()
    }

    fun reply(body: String): String {
        val parts = JsonParser.parseString(body).asJsonObject.getAsJsonArray("candidates")
            ?.firstOrNull()?.asJsonObject?.getAsJsonObject("content")?.getAsJsonArray("parts")
            ?: throw IOException("No text reply was returned.")
        return parts.mapNotNull { part ->
            part.takeIf { it.isJsonObject }?.asJsonObject?.let { obj ->
                if (obj.get("thought")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
                        ?.asBoolean == true) null
                else obj.get("text")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            }
        }.joinToString("").trim().take(12000).takeIf { it.isNotBlank() }
            ?: throw IOException("No text reply was returned.")
    }
}
