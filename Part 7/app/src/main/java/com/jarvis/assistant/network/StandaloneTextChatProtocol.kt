package com.jarvis.assistant.network

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonParseException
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
        val document = try {
            JsonParser.parseString(body)
        } catch (_: JsonParseException) {
            // Do not attach provider content or parser diagnostics to the user-visible failure.
            throw noTextReply()
        }
        val parts = document.objectOrNull()?.get("candidates").arrayOrNull()
            ?.firstOrNull().objectOrNull()?.get("content").objectOrNull()?.get("parts").arrayOrNull()
            ?: throw noTextReply()
        return parts.mapNotNull { part ->
            part.takeIf { it.isJsonObject }?.asJsonObject?.let { obj ->
                if (obj.get("thought")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
                        ?.asBoolean == true) null
                else obj.get("text")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            }
        }.joinToString("").trim().take(12000).takeIf { it.isNotBlank() }
            ?: throw noTextReply()
    }
    private fun JsonElement?.objectOrNull(): JsonObject? = this?.takeIf { it.isJsonObject }?.asJsonObject
    private fun JsonElement?.arrayOrNull(): JsonArray? = this?.takeIf { it.isJsonArray }?.asJsonArray
    private fun noTextReply() = IOException("No text reply was returned.")
}
