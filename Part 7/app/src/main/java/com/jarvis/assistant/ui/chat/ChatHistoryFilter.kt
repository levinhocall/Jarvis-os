package com.jarvis.assistant.ui.chat

import com.jarvis.assistant.data.model.ChatTurn

/** Filters the recent turns already read from the local store; no external search. */
internal object ChatHistoryFilter {
    private val whitespace = Regex("\\s+")

    fun matching(turns: List<ChatTurn>, query: String): List<ChatTurn> {
        val tokens = query.trim().split(whitespace).filter(String::isNotBlank)
        if (tokens.isEmpty()) return turns
        return turns.filter { turn ->
            tokens.all { token ->
                turn.userTranscript.contains(token, ignoreCase = true) ||
                    turn.jarvisResponse.contains(token, ignoreCase = true)
            }
        }
    }
}
