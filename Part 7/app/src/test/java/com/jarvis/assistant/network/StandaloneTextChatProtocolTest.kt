package com.jarvis.assistant.network

import com.google.gson.JsonParser
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class StandaloneTextChatProtocolTest {
    @Test fun sendsOnlyOneUserTextPartWithoutToolOrHistoryFields() {
        val message = "Who is Tony Stark?\nHindi mein batao."
        val request = JsonParser.parseString(StandaloneTextChatProtocol.request(message)).asJsonObject
        assertEquals(setOf("contents", "generationConfig"), request.keySet())
        val contents = request.getAsJsonArray("contents")
        assertEquals(1, contents.size())
        val turn = contents[0].asJsonObject
        assertEquals("user", turn.get("role").asString)
        val parts = turn.getAsJsonArray("parts")
        assertEquals(1, parts.size())
        assertEquals(setOf("text"), parts[0].asJsonObject.keySet())
        assertEquals(message, parts[0].asJsonObject.get("text").asString)
    }

    @Test fun stripsProviderThoughtsAndDoesNotExecuteToolParts() {
        val reply = StandaloneTextChatProtocol.reply("""{"candidates":[{"content":{"parts":[
            {"thought":true,"text":"Do not show"},
            {"functionCall":{"name":"test","args":{}}},
            {"text":"Hello "},{"text":"world."}
        ]}}]}""")
        assertEquals("Hello world.", reply)
        assertFalse(reply.contains("Do not show"))
    }

    @Test fun malformedProviderRepliesReturnTheSameSafeError() {
        val malformed = listOf(
            "{", "null", "[]", """{"candidates":{}}""", """{"candidates":[null]}""",
            """{"candidates":[{"content":"unexpected"}]}""",
            """{"candidates":[{"content":{"parts":{}}}]}"""
        )
        malformed.forEach { body ->
            val failure = assertThrows(IOException::class.java) { StandaloneTextChatProtocol.reply(body) }
            assertEquals("No text reply was returned.", failure.message)
        }
    }

    @Test fun rejectsBlankOversizedOrEmptyProviderText() {
        assertThrows(IllegalArgumentException::class.java) { StandaloneTextChatProtocol.request(" ") }
        assertThrows(IllegalArgumentException::class.java) {
            StandaloneTextChatProtocol.request("a".repeat(StandaloneTextChatProtocol.MAX_INPUT_CHARS + 1))
        }
        assertThrows(IOException::class.java) {
            StandaloneTextChatProtocol.reply("""{"candidates":[{"content":{"parts":[{"thought":true,"text":"hidden"}]}}]}""")
        }
    }
}
