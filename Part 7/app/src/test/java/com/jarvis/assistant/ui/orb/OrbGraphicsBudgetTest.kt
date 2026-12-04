package com.jarvis.assistant.ui.orb

import org.junit.Assert.assertEquals
import org.junit.Test

class OrbGraphicsBudgetTest {
    @Test fun sustainedMissesLowerQualityButAnIsolatedGapDoesNot() {
        val budget = OrbGraphicsBudget(OrbGraphicsQuality.ULTRA)
        budget.onActiveFrame(9_000, 1_000)
        assertEquals(OrbGraphicsQuality.ULTRA, budget.effective)
        repeat(11) { budget.onActiveFrame(1_400, 1_000) }
        assertEquals(OrbGraphicsQuality.ULTRA, budget.effective)
        budget.onActiveFrame(1_400, 1_000)
        assertEquals(OrbGraphicsQuality.HIGH, budget.effective)
    }

    @Test fun recoveryIsSlowAndNeverExceedsDeviceLimit() {
        val budget = OrbGraphicsBudget(OrbGraphicsQuality.ULTRA)
        budget.setLimits(OrbGraphicsQuality.ULTRA, OrbGraphicsQuality.BALANCED)
        assertEquals(OrbGraphicsQuality.BALANCED, budget.effective)
        repeat(12) { budget.onActiveFrame(1_400, 1_000) }
        assertEquals(OrbGraphicsQuality.LOW, budget.effective)
        repeat(179) { budget.onActiveFrame(1_000, 1_000) }
        assertEquals(OrbGraphicsQuality.LOW, budget.effective)
        repeat(200) { budget.onActiveFrame(1_000, 1_000) }
        assertEquals(OrbGraphicsQuality.BALANCED, budget.effective)
    }
}
