package com.jarvis.assistant.automation.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SystemSettingsDestinationTest {
    @Test fun recognizesOnlyExplicitNavigationInEnglishHindiAndHinglish() {
        assertEquals("wi-fi settings", SystemSettingsDestination.commandTarget("Open Wi-Fi settings"))
        assertEquals("ब्लूटूथ सेटिंग्स", SystemSettingsDestination.commandTarget("ब्लूटूथ सेटिंग्स खोलो।"))
        assertEquals("bluetooth settings", SystemSettingsDestination.commandTarget("Bluetooth settings kholo"))
        assertNull(SystemSettingsDestination.commandTarget("Open Bluetooth settings and turn it off"))
        assertNull(SystemSettingsDestination.commandTarget("Bluetooth settings"))
    }


    @Test fun mapsOnlyExactNavigationTargets() {
        assertEquals(SystemSettingsDestination.WIFI, SystemSettingsDestination.fromTarget("Wi-Fi settings"))
        assertEquals(SystemSettingsDestination.BLUETOOTH, SystemSettingsDestination.fromTarget("ब्लूटूथ सेटिंग्स"))
        listOf("turn on bluetooth", "wifi", "bluetooth settings and turn it off",
            "android.settings.WIFI_SETTINGS", "settings").forEach {
            assertNull(SystemSettingsDestination.fromTarget(it))
        }
    }
}
