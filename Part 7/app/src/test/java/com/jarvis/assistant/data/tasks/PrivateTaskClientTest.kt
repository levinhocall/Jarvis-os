package com.jarvis.assistant.data.tasks

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PrivateTaskClientTest {
    @Test fun onlyAcceptsBareHttpsOrigin() {
        assertEquals("https://jarvis.example/", PrivateTaskClient.parseOrigin("https://jarvis.example").toString())
        listOf(
            "http://jarvis.example", "https://jarvis.example/path",
            "https://jarvis.example/?auth=x", "https://user@jarvis.example",
            "https://jarvis.example/#fragment",
        ).forEach { candidate ->
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                PrivateTaskClient.parseOrigin(candidate)
            }
        }
    }

    @Test fun acceptsDatabaseProofOnlyForSuccessfulKnownCheck() {
        assertEquals(true, PrivateTaskClient.decodeTask(
            response("succeeded", """{"database_reachable":true}"""), ID,
        ).databaseReadable)
        assertEquals(false, PrivateTaskClient.decodeTask(response("succeeded", "null"), ID).databaseReadable)
        assertEquals(false, PrivateTaskClient.decodeTask(
            JsonParser.parseString("""{"id":"$ID","status":"succeeded"}""").asJsonObject, ID,
        ).databaseReadable)
        listOf(
            response("queued", """{"database_reachable":true}"""),
            response("succeeded", """{"database_reachable":"true"}"""),
            response("succeeded", """{"database_reachable":true}""", kind = "unexpected"),
        ).forEach {
            assertThrows(PrivateTaskClientException::class.java) { PrivateTaskClient.decodeTask(it, ID) }
        }
    }

    @Test fun sameServerComparisonCanonicalizesButNeverCrossesOrigins() {
        assertEquals(true, PrivateTaskClient.sameOrigin("https://Jarvis.example:443/", "https://jarvis.example"))
        assertEquals(false, PrivateTaskClient.sameOrigin("https://jarvis.example:5443", "https://jarvis.example"))
        assertEquals(false, PrivateTaskClient.sameOrigin("https://jarvis.example", "https://other.example"))
        assertEquals(false, PrivateTaskClient.sameOrigin(null, "https://jarvis.example"))
        assertEquals(false, PrivateTaskClient.sameOrigin("https://user@jarvis.example", "https://jarvis.example"))
    }

    @Test fun storageReadinessNeedsMatchingHttpStatusAndBoolean() {
        val ready = JsonParser.parseString("""{"status":"ready","storage_ready":true}""").asJsonObject
        val notReady = JsonParser.parseString("""{"status":"not_ready","storage_ready":false}""").asJsonObject
        val stringFlag = JsonParser.parseString("""{"status":"ready","storage_ready":"true"}""").asJsonObject
        assertEquals(PrivateStorageReadiness.READABLE, PrivateTaskClient.decodeReadiness(200, ready))
        assertEquals(PrivateStorageReadiness.NOT_READY, PrivateTaskClient.decodeReadiness(503, notReady))
        for ((status, response) in listOf(200 to notReady, 503 to ready, 200 to stringFlag, 401 to ready)) {
            assertThrows(PrivateTaskClientException::class.java) {
                PrivateTaskClient.decodeReadiness(status, response)
            }
        }
    }

    private fun response(state: String, result: String, kind: String = "local_health_check") =
        JsonParser.parseString(
            """{"id":"$ID","kind":"$kind","status":"$state","result":$result}""",
        ).asJsonObject

    private companion object {
        const val ID = "0123456789abcdef0123456789abcdef"
    }
}
