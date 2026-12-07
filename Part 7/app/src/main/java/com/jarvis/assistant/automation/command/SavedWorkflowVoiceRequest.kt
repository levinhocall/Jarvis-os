package com.jarvis.assistant.automation.command

/**
 * Recognizes an explicit review-only request from finalized speech. The title is returned
 * as data for an exact saved-workflow lookup; it is never interpreted as an action.
 */
internal object SavedWorkflowVoiceRequest {
    private const val GAP = "[\\t\\p{Zs}]+"

    private val wakePrefix = Regex(
        "^(?:(?:hey|hi|ok|hello)$GAP)?jarvis(?:[,，][\\t\\p{Zs}]*|$GAP)" +
            "|^(?:हे$GAP)?जार्विस(?:[,，][\\t\\p{Zs}]*|$GAP)",
        RegexOption.IGNORE_CASE,
    )
    private val commands = listOf(
        "(?:review|open)${GAP}(?:saved${GAP})?workflow${GAP}(.{1,160})",
        "(?:saved${GAP})?workflow${GAP}(.{1,160}?)${GAP}(?:review${GAP}karo|kholo|dikhao)",
        "(?:वर्कफ़्लो|वर्कफ्लो|वर्कफ़्लो)${GAP}(.{1,160}?)${GAP}(?:खोलो|दिखाओ|देखो)",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    private val negatedTitle = Regex(
        "(?:^|$GAP)(?:not|don't|do not|dont|mat|nahi|nahin|मत|नहीं|नही|ना)(?:$GAP|$)" +
            "|(?:^|$GAP)na$", RegexOption.IGNORE_CASE,
    )

    fun nameFromFinalTranscript(finalTranscript: String): String? {
        if (finalTranscript.length > 220 || finalTranscript.any {
                (it.isISOControl() && it != '\t') || it == '\u2028' || it == '\u2029'
            }
        ) return null

        val spokenCommand = finalTranscript.trim().trimEnd('.', ',', '!', '?', '।', '॥').trimEnd()
            .replaceFirst(wakePrefix, "")
        val title = commands.firstNotNullOfOrNull {
            it.matchEntire(spokenCommand)?.groupValues?.get(1)
        }?.trim()
        return title?.takeIf { it.isNotBlank() && !negatedTitle.containsMatchIn(it) }
    }
}
