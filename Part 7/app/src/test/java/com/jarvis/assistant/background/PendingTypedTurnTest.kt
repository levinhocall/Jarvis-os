package com.jarvis.assistant.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingTypedTurnTest {
    @Test fun usesOriginalTypedTextWhenThereIsNoSpeechTranscript() {
        val turns = PendingTypedTurn()
        assertTrue(turns.offer("Tony Stark कौन है?\nExplain briefly.") { true })
        assertEquals("Tony Stark कौन है?\nExplain briefly.", turns.finish(""))
        assertEquals("", turns.finish(""))
    }

    @Test fun rejectedSendsAndInterruptionDoNotLeakIntoLaterTurn() {
        val turns = PendingTypedTurn()
        assertFalse(turns.offer("offline") { false })
        assertEquals("", turns.finish(""))
        assertTrue(turns.offer("cancelled") { true })
        turns.clear()
        assertEquals("", turns.finish(""))
    }

    @Test fun simultaneousTypedRequestsAreNotMispaired() {
        val turns = PendingTypedTurn()
        assertTrue(turns.offer("first") { true })
        assertFalse(turns.offer("second") { error("Must not transmit another request yet") })
        assertEquals("actual speech", turns.finish("actual speech"))
        assertTrue(turns.offer("after completion") { true })
        assertEquals("after completion", turns.finish(""))
    }
}
