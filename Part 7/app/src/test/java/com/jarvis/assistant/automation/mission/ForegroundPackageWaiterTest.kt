package com.jarvis.assistant.automation.mission

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ForegroundPackageWaiterTest {
    private val target = "com.example.destination"

    @Test fun delayedLaunchVerifiesWithinDeadline() = runTest {
        val observed = ForegroundPackageWaiter.await(target) {
            if (currentTime >= 850L) target else "com.example.previous"
        }
        assertEquals(target, observed)
        assertEquals(1050L, currentTime)
    }

    @Test fun briefOrWrongForegroundNeverVerifies() = runTest {
        val observed = ForegroundPackageWaiter.await(target) {
            when (currentTime) {
                150L -> target
                300L -> null
                else -> "com.example.different"
            }
        }
        assertNull(observed)
        assertEquals(ForegroundPackageWaiter.TIMEOUT_MS, currentTime)
    }

    @Test fun cancellationStopsFurtherObservations() = runTest {
        var observations = 0
        val check = launch { ForegroundPackageWaiter.await(target) { observations++; null } }
        advanceTimeBy(400L)
        check.cancelAndJoin()
        val before = observations
        advanceUntilIdle()
        assertEquals(3, before)
        assertEquals(before, observations)
    }
}
