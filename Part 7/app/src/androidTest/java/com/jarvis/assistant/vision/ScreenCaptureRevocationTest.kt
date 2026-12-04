package com.jarvis.assistant.vision

import android.app.UiAutomation
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 36)
class ScreenCaptureRevocationTest {
    @Test
    fun screenOffStopsActiveCaptureAndClearsFrames() {
        // This intentionally sleeps the device. It is opt-in on disposable CI emulators only.
        assumeTrue(InstrumentationRegistry.getArguments().getString("jarvisSyntheticProjection") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val capture = ScreenCaptureManager.getInstance()
        val power = checkNotNull(context.getSystemService(PowerManager::class.java))
        val automation = instrumentation.getUiAutomation()
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        }
        assertFalse(capture.isSharing.value)

        ActivityScenario.launch(ProjectionFixtureActivity::class.java).use { scenario ->
            try {
                scenario.onActivity { it.requestConsent() }
                assertTrue("Approve the actual Android consent for the synthetic display", waitFor {
                    val root = automation.rootInActiveWindow ?: return@waitFor false
                    if (root.packageName?.toString() != "com.android.systemui") return@waitFor false
                    root.findAccessibilityNodeInfosByViewId("android:id/button1").firstOrNull { node ->
                        node.isVisibleToUser && node.isClickable &&
                            node.text?.toString()?.lowercase() in setOf("start now", "share", "share screen", "share entire screen", "start")
                    }?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                })
                assertTrue("The real projection must produce a fresh frame before sleep", waitFor { capture.hasRecentFrame() })
                assertNotNull(capture.captureSnapshotJpeg())
                assertTrue("The emulator must be interactive before the system event", power.isInteractive)
                sendSystemKey(automation, KeyEvent.KEYCODE_SLEEP)
                assertTrue("The emulator actually went to sleep", waitFor { !power.isInteractive })
                assertTrue("JARVIS ends the active projection after Android turns the screen off", waitFor { !capture.isSharing.value })
                assertNull(capture.activeSessionId())
                assertFalse(capture.hasReceivedFrame.value)
                assertNull(capture.captureSnapshotJpeg())
            } finally {
                // Preserve cleanup even if assertions fail; never treat explicit cleanup as OS proof.
                capture.stopCapture()
                context.stopService(Intent(context, ProjectionFixtureService::class.java))
                if (!power.isInteractive) sendSystemKey(automation, KeyEvent.KEYCODE_WAKEUP)
            }
        }
    }

    private fun sendSystemKey(automation: UiAutomation, key: Int) {
        val t = SystemClock.uptimeMillis()
        automation.injectInputEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, key, 0), true)
        automation.injectInputEvent(KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, key, 0), true)
    }

    private fun waitFor(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 12_000L
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return true
            SystemClock.sleep(100)
        }
        return false
    }
}
