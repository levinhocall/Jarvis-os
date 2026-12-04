package com.jarvis.assistant.automation.agent

import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class ApprovedLlmToolCallTest {
    @Test fun parametersAreSnapshottedAndApprovalIsSingleUse() {
        val arguments = mutableMapOf<String, Any?>("title" to "original")
        val proof = ApprovedLlmToolCall("example", arguments)
        arguments["title"] = "replacement"
        assertEquals("original", proof.arguments["title"])
        assertTrue(proof.claim())
        assertFalse(proof.claim())
    }

    @Test fun mutableValuesAndNonFiniteArgumentsNeverClaim() {
        assertFalse(ApprovedLlmToolCall("example", mapOf("title" to mutableListOf("draft"))).claim())
        assertFalse(ApprovedLlmToolCall("example", mapOf("level" to Double.NaN)).claim())
        assertTrue(ApprovedLlmToolCall("example", emptyMap())
            .isExpired(System.nanoTime() + TimeUnit.MINUTES.toNanos(3)))
    }
}
