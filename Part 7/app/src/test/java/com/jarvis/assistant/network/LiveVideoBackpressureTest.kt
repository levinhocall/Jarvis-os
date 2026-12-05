package com.jarvis.assistant.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveVideoBackpressureTest {
    @Test fun periodicFramesDropAtBudgetAndResumeAsQueueDrains() {
        val budget = 64L * 1024L
        assertFalse(skipLiveVideoFrame(periodic = true) { 0L })
        assertFalse(skipLiveVideoFrame(periodic = true) { budget - 1 })
        assertTrue(skipLiveVideoFrame(periodic = true) { budget })
        assertTrue(skipLiveVideoFrame(periodic = true) { Long.MAX_VALUE })
        assertFalse(skipLiveVideoFrame(periodic = true) { 0L })
    }

    @Test fun explicitSnapshotsKeepTheirExistingSendPath() {
        assertFalse(skipLiveVideoFrame(periodic = false) { error("should not consult preview budget") })
    }
}
