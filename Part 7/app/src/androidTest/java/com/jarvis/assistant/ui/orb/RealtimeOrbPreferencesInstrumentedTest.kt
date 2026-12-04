package com.jarvis.assistant.ui.orb

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RealtimeOrbPreferencesInstrumentedTest {
    @Test fun configurationRoundTripsWithoutChangingOtherOrbPreferences() {
        val original = """{"renderer":"legacy","density":0.1,"blink":false}"""
        val draft = RealtimeOrbConfiguration().withPreset(RealtimeOrbPreset.CUSTOM)
            .copy(quality = RealtimeOrbQuality.HIGH, density = .58f, customColor = 0xFF4499CC.toInt())
        val encoded = RealtimeOrbPreferences.encode(original, draft)
        assertEquals(draft, RealtimeOrbPreferences.decode(encoded))
        val preserved = JSONObject(encoded)
        assertEquals("legacy", preserved.getString("renderer"))
        assertEquals(0.1, preserved.getDouble("density"), .0001)
        assertTrue(!preserved.getBoolean("blink"))
    }

    @Test fun invalidSavedValuesAreBoundedAndCustomColorIsOpaque() {
        val original = """{"size":15,"density":0.17,"realtime_orb_density":-1,"realtime_orb_color":43520}"""
        val restored = RealtimeOrbPreferences.decode(original)
        assertEquals(1.15f, restored.size, .0001f)
        assertEquals(0f, restored.density, .0001f)
        assertEquals(255, restored.customColor ushr 24)
        val repaired = RealtimeOrbPreferences.decode(
            RealtimeOrbPreferences.encode("broken JSON", restored.copy(glow = Float.NaN))
        )
        assertEquals(.65f, repaired.glow, .0001f)
    }
}
