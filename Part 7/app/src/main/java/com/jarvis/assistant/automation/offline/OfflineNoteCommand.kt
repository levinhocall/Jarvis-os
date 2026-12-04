package com.jarvis.assistant.automation.offline

/** Offline notes are explicit and take precedence over hardware words inside the note. */
internal object OfflineNoteCommand {
    const val MAX_CHARS = 1_500
    const val MAX_TEMP_NOTES = 64
    private val prefix = Regex(
        "^(?:remember(?:\\s+that)?|note|yaad\\s+rakhna|याद\\s+रखो)(?=$|[:\\s])",
        RegexOption.IGNORE_CASE,
    )

    sealed interface Parsed {
        data object Other : Parsed
        data object Empty : Parsed
        data object TooLong : Parsed
        data class Save(val text: String) : Parsed
    }

    fun parse(input: String): Parsed {
        val value = input.trimStart()
        val match = prefix.find(value) ?: return Parsed.Other
        val text = value.substring(match.range.last + 1).trim().removePrefix(":").trim()
        return when {
            text.isBlank() -> Parsed.Empty
            text.length > MAX_CHARS -> Parsed.TooLong
            else -> Parsed.Save(text)
        }
    }
}

internal class TemporaryOfflineNotes {
    private val items = LinkedHashMap<String, String>()

    @Synchronized
    fun save(key: String, sanitized: String) {
        require(sanitized.isNotBlank() && sanitized.length <= OfflineNoteCommand.MAX_CHARS)
        items[key] = sanitized
        if (items.size > OfflineNoteCommand.MAX_TEMP_NOTES) items.remove(items.keys.first())
    }

    @Synchronized
    fun search(query: String): List<String> =
        items.entries.toList().asReversed().asSequence()
            .filter { it.key.contains(query, ignoreCase = true) || it.value.contains(query, ignoreCase = true) }
            .take(8).map { "${it.key}: ${it.value}" }.toList()
}
