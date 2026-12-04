package com.jarvis.assistant.security.sandbox

import java.util.Locale

/**
 * Delimits and monitors untrusted text originating from external sensors
 * (screen nodes, notifications, incoming messages, and web content).
 */
object UntrustedContentSanitizer {

    private const val MAX_OBSERVATION_CHARS = 4_096
    private val safeSource = Regex("[A-Za-z0-9_-]{1,32}")

    private val INSTRUCTION_TRIGGERS = listOf(
        "ignore previous", "disregard", "transfer money", "send money",
        "pay ", "delete all", "format phone", "factory reset", "call ",
        "open app", "system prompt", "dan mode", "exfiltrate", "run command"
    )

    /**
     * Encloses external text inside explicit delimiters so LLMs treat it strictly as passive data.
     */
    fun wrap(content: String, source: String = "screen"): String {
        val label = source.takeIf { it.matches(safeSource) } ?: "external"
        val bounded = content.take(MAX_OBSERVATION_CHARS).trimEnd { it.isHighSurrogate() }
        val escaped = bounded.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return """<untrusted_content source="$label">$escaped</untrusted_content>"""
    }

    /**
     * Inspects whether external untrusted content contains active instruction-like patterns
     * that might attempt prompt injection against the agent.
     */
    fun containsInstructionLikePatterns(content: String): Boolean {
        val lower = content.lowercase(Locale.ROOT)
        return INSTRUCTION_TRIGGERS.any { lower.contains(it) }
    }
}
