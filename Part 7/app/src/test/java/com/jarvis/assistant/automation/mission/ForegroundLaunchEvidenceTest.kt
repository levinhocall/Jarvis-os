package com.jarvis.assistant.automation.mission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundLaunchEvidenceTest {
    @Test fun dispatchWithoutForegroundObservationIsNotVerifiedButMayHaveMutated() {
        val (accepted, evidence) = result(true, null)
        assertTrue(accepted)
        assertFalse(evidence.isVerified)
        assertEquals(EvidenceType.UNVERIFIED, evidence.evidenceType)
    }

    @Test fun samePackageIsNotEnoughIfTheDispatchWasRejected() {
        val (accepted, evidence) = result(false, "com.example.app")
        assertFalse(accepted)
        assertFalse(evidence.isVerified)
        assertEquals("rejected", evidence.details)
    }

    @Test fun dispatchedActionWithMatchingForegroundIsVerified() {
        val (accepted, evidence) = result(true, "com.example.app")
        assertTrue(accepted)
        assertTrue(evidence.isVerified)
        assertEquals(EvidenceType.UI_STATE_CHANGE, evidence.evidenceType)
    }

    private fun result(dispatched: Boolean, observed: String?) =
        foregroundLaunchEvidence(dispatched, "com.example.app", observed, "verified", "not observed", "rejected")
}
