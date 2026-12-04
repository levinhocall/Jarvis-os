package com.jarvis.assistant.ui.orb

import org.junit.Assert.assertEquals
import org.junit.Test

class RealtimeOrbStateTest {
    @Test fun mutingTheMicrophoneDoesNotHideConfirmedPlayback() {
        assertEquals(OrbState.SPEAKING, resolveRealtimeOrbState(
            PlasmaVisualState.AI_SPEAKING, muted = true, executing = false))
        assertEquals(OrbState.MUTED, resolveRealtimeOrbState(
            PlasmaVisualState.IDLE, muted = true, executing = false))
    }

    @Test fun realInterruptAndDisconnectOutrankWorkPresentation() {
        assertEquals(OrbState.IDLE, resolveRealtimeOrbState(
            PlasmaVisualState.INTERRUPTED, muted = false, executing = true))
        assertEquals(OrbState.OFFLINE, resolveRealtimeOrbState(
            PlasmaVisualState.DISCONNECTED, muted = true, executing = true))
        assertEquals(OrbState.ERROR, resolveRealtimeOrbState(
            PlasmaVisualState.ERROR, muted = false, executing = true))
    }
}
