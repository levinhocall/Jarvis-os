package com.jarvis.assistant.automation.macro

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenTextWaiterTest {
    private val pkg = "com.example.fixture"
    private val window = WaitWindow(19, 4)
    private val partial = WaitScreen(pkg, listOf("Ready"), true, window)

    @Test
    fun absenceNeedsCompleteObservationButPresenceCanUsePartialOne() = runTest {
        assertFalse(ScreenTextWaiter.await(pkg, "Loading", false, 600) { partial })
        assertTrue(ScreenTextWaiter.await(pkg, "Loading", false, 600) { partial.copy(complete = true) })
        assertTrue(ScreenTextWaiter.await(pkg, "Ready", true, 600) { partial })
    }

    @Test
    fun changingRevisionRestartsConfirmation() = runTest {
        var samples = 0
        assertTrue(ScreenTextWaiter.await(pkg, "Ready", true, 1000) {
            samples++
            partial.copy(window = if (samples == 1) window else window.copy(revision = 5))
        })
        assertEquals(3, samples)
    }

    @Test
    fun revokedOrReplacedServiceCannotConfirmAcrossTwoSamples() = runTest {
        var samples = 0
        assertFalse(ScreenTextWaiter.await(pkg, "Loading", false, 850) {
            samples++
            partial.copy(window = WaitWindow(samples.toLong(), 4), complete = true)
        })
        assertFalse(ScreenTextWaiter.await(pkg, "Ready", true, 600) {
            partial.copy(window = WaitWindow(0, 4))
        })
    }
}
