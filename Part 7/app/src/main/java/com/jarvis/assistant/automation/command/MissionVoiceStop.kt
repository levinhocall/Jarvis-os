package com.jarvis.assistant.automation.command

import java.text.Normalizer
import java.util.Locale

/** Exact commands from a final user transcript, not from streaming speech or model output. */
internal object MissionVoiceStop {
    private val spaces = Regex("[\\s\\p{Zs}]+")
    private val wakePrefix =
        Regex("^(?:hey jarvis|hi jarvis|ok jarvis|hello jarvis|jarvis|हे जार्विस|जार्विस)(?:[,，] *| +)")
    private val phrases = setOf(
        "stop", "stop task", "stop the task", "stop mission", "stop the mission", "cancel",
        "cancel task", "cancel automation", "cancel mission", "cancel the mission", "stop jarvis",
        "ruko", "ruk jao", "bas karo", "task rok do", "mission rok do", "mission band karo",
        "mission cancel karo", "task cancel kar do", "रुको", "रुक जाओ", "बस करो", "रोक दो",
        "मिशन रोक दो", "मिशन बंद करो", "काम रोक दो", "टास्क कैंसल करो",
    ).map { Normalizer.normalize(it, Normalizer.Form.NFC) }.toSet()

    fun matches(finalTranscript: String): Boolean {
        if (finalTranscript.length > 120) return false
        val clean = spaces.replace(Normalizer.normalize(finalTranscript, Normalizer.Form.NFC), " ")
            .trim().trimEnd('.', ',', '!', '?', '।', '॥', ' ').lowercase(Locale.ROOT)
            .replaceFirst(wakePrefix, "")
        return clean in phrases
    }
}
