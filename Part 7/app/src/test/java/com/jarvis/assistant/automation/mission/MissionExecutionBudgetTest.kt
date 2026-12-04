package com.jarvis.assistant.automation.mission

import org.junit.Assert.assertEquals
import org.junit.Test

class MissionExecutionBudgetTest {
    @Test fun capsPlannerSuppliedBoundsBeforeArithmetic() {
        val budget = MissionExecutionBudget.from(Long.MAX_VALUE, Int.MAX_VALUE, true, true, false)
        assertEquals(2, budget.maxRetries)
        assertEquals(120_000L, budget.attemptTimeoutMs)
        assertEquals(362_000L, budget.overallTimeoutMs)
    }

    @Test fun retriesRequireBothPermissionsAndMustNotBeConsequential() {
        for ((registered, planned, consequential) in listOf(
            Triple(false, true, false), Triple(true, false, false), Triple(true, true, true),
        )) {
            val budget = MissionExecutionBudget.from(120_000, 2, registered, planned, consequential)
            assertEquals(0, budget.maxRetries)
            assertEquals(122_000L, budget.overallTimeoutMs)
        }
    }

    @Test fun corruptedNegativeValuesDoNotCreateAnUnboundedLoop() {
        val budget = MissionExecutionBudget.from(Long.MIN_VALUE, Int.MIN_VALUE, true, true, false)
        assertEquals(0, budget.maxRetries)
        assertEquals(2_001L, budget.overallTimeoutMs)
    }
}
