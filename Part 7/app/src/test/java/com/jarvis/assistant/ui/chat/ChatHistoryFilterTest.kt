package com.jarvis.assistant.ui.chat

import com.jarvis.assistant.data.model.ChatTurn
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatHistoryFilterTest {
    private val turns = listOf(
        ChatTurn(id = "one", userTranscript = "Build logs", jarvisResponse = "Android results"),
        ChatTurn(id = "two", userTranscript = "नमस्ते", jarvisResponse = "Good morning"),
        ChatTurn(id = "three", userTranscript = "Android settings", jarvisResponse = "Notifications")
    )

    @Test fun matchesCaseInsensitivelyAcrossMessageSides() {
        assertEquals(listOf(turns[0]), ChatHistoryFilter.matching(turns, "  build ANDROID  "))
    }

    @Test fun matchesHindiAndTreatsNonmatchingInputLiterally() {
        assertEquals(listOf(turns[1]), ChatHistoryFilter.matching(turns, "नमस्ते morning"))
        assertEquals(emptyList<ChatTurn>(), ChatHistoryFilter.matching(turns, ".*"))
    }

    @Test fun emptyQueryPreservesDefaultOrder() {
        assertEquals(turns, ChatHistoryFilter.matching(turns, "\t "))
    }
}
