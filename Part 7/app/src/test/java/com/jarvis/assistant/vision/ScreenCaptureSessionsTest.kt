package com.jarvis.assistant.vision

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenCaptureSessionsTest {
    @Test
    fun cancelledSessionCannotPublishOrStopAfterRestart() {
        val sessions = ScreenCaptureSessions()
        val first = sessions.begin()
        assertTrue(sessions.matches(first))
        sessions.end()
        assertNull(sessions.current)
        assertFalse(sessions.matches(first))

        val replacement = sessions.begin()
        assertFalse(sessions.matches(first))
        assertTrue(sessions.matches(replacement))
    }

    @Test
    fun repeatedStopDoesNotReviveARevokedSession() {
        val sessions = ScreenCaptureSessions()
        val id = sessions.begin()
        sessions.end()
        sessions.end()
        assertFalse(sessions.matches(id))
        assertNull(sessions.current)
    }
}
