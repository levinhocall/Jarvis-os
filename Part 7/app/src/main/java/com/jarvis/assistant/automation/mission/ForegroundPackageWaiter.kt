package com.jarvis.assistant.automation.mission

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Observe a launch once dispatched; never dispatch or retry it from this verifier. */
internal object ForegroundPackageWaiter {
    const val TIMEOUT_MS = 2_000L
    const val SAMPLE_INTERVAL_MS = 150L

    suspend fun await(expectedPackage: String, sample: suspend () -> String?): String? {
        if (expectedPackage.isBlank()) return null
        var matchedPreviously = false
        return withTimeoutOrNull(TIMEOUT_MS) {
            while (true) {
                val matched = sample() == expectedPackage
                if (matched && matchedPreviously) break
                matchedPreviously = matched
                delay(SAMPLE_INTERVAL_MS)
            }
            expectedPackage
        }
    }
}
