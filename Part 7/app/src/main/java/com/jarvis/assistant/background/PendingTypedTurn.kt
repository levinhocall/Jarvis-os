package com.jarvis.assistant.background

/** One local typed request awaiting finalization. Never writes input into the spoken command path. */
internal class PendingTypedTurn {
    private var pending: String? = null

    @Synchronized fun offer(displayText: String, send: () -> Boolean): Boolean {
        if (pending != null || displayText.isBlank() || !send()) return false
        pending = displayText
        return true
    }

    /** Actual spoken transcription wins if there was a concurrent speech turn. */
    @Synchronized fun finish(spoken: String): String {
        val text = spoken.ifBlank { pending.orEmpty() }
        pending = null
        return text
    }

    @Synchronized fun hasPending(): Boolean = pending != null

    @Synchronized fun clear() { pending = null }
}
