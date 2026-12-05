package com.jarvis.assistant.audio.wake

import com.jarvis.assistant.audio.AudioCaptureFailure
import com.jarvis.assistant.audio.wake.WakeCaptureRecovery.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

class WakeCaptureRecoveryTest {
    @Test fun recorderRevocationStopsEvenDuringStalePermissionGrant() {
        val recovery = WakeCaptureRecovery()
        assertEquals(Decision.PermissionBlocked, recovery.afterFailure(true, AudioCaptureFailure.PERMISSION_REVOKED, false))
        assertEquals(Decision.Retry(1, 1_000), recovery.afterFailure(true, null, false))
    }

    @Test fun voskPermissionFailureAlsoStopsBeforeRetry() {
        val recovery = WakeCaptureRecovery()
        assertEquals(Decision.PermissionBlocked, recovery.afterFailure(false, null, false))
        assertEquals(Decision.PermissionBlocked, recovery.afterFailure(true, null, true))
    }

    @Test fun recoverableFailuresRemainBoundedAndNewStandbyResetsTheBudget() {
        val recovery = WakeCaptureRecovery()
        assertEquals(Decision.Retry(1, 1_000), recovery.afterFailure(true, AudioCaptureFailure.RECOVERY_EXHAUSTED, false))
        assertEquals(Decision.Retry(2, 2_000), recovery.afterFailure(true, AudioCaptureFailure.PROCESSING_FAILED, false))
        assertEquals(Decision.Retry(3, 4_000), recovery.afterFailure(true, null, false))
        repeat(2) { assertEquals(Decision.Exhausted, recovery.afterFailure(true, null, false)) }
        recovery.reset()
        assertEquals(Decision.Retry(1, 1_000), recovery.afterFailure(true, null, false))
    }
}
