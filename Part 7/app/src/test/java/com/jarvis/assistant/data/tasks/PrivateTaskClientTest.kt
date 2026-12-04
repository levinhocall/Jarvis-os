package com.jarvis.assistant.data.tasks

import org.junit.Assert.assertEquals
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
}
