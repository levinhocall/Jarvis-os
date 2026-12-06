package com.jarvis.assistant.automation

import android.app.UiAutomation
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.automation.command.CommandParser
import com.jarvis.assistant.automation.phone.PhoneControlManager
import com.jarvis.assistant.automation.command.JarvisCommand
import com.jarvis.assistant.vision.ProjectionFixtureActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SystemSettingsNavigationTest {
    @Test
    fun requestedWifiSettingsBecomesForegroundInAnotherPackage() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val packages = context.packageManager.queryIntentActivities(
            Intent(Settings.ACTION_WIFI_SETTINGS),
            PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY,
        ).map { it.activityInfo }.filter { it.exported }.distinctBy { it.packageName to it.name }
        assertEquals("The disposable Android fixture needs one Wi-Fi Settings handler", 1, packages.size)
        val settingsPackage = packages.single().packageName
        assertNotEquals(context.packageName, settingsPackage)

        val utterance = "Wi-Fi settings kholo"
        val command = CommandParser.parse(utterance)
        assertEquals("OPEN_SYSTEM_SETTINGS_PAGE", command.matchedPattern)
        val target = (command.command as JarvisCommand.OpenApp).packageName
        ActivityScenario.launch(ProjectionFixtureActivity::class.java).use { scenario ->
            assertTrue("JARVIS must be in the foreground before launch", waitForPackage(automation, context.packageName))
            try {
                scenario.onActivity { activity ->
                    assertEquals(
                        "Requested Android Wi-Fi settings. No setting was changed.",
                        PhoneControlManager(activity).openApp(target),
                    )
                }
                assertTrue("System Settings must actually become foreground", waitForPackage(automation, settingsPackage))
            } finally {
                if (activePackage(automation) == settingsPackage) {
                    val now = SystemClock.uptimeMillis()
                    automation.injectInputEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0), true)
                    automation.injectInputEvent(KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0), true)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun activePackage(automation: UiAutomation): String? {
        val root = automation.rootInActiveWindow ?: return null
        return try { root.packageName?.toString() } finally { root.recycle() }
    }

    private fun waitForPackage(automation: UiAutomation, packageName: String): Boolean {
        val deadline = SystemClock.uptimeMillis() + 12_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (activePackage(automation) == packageName) return true
            SystemClock.sleep(80)
        }
        return false
    }
}
