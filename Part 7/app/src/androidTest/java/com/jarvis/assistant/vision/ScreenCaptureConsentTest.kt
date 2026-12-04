package com.jarvis.assistant.vision

import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.R
import com.jarvis.assistant.ui.home.MainActivity
import org.xmlpull.v1.XmlPullParser
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 34)
class ScreenCaptureConsentTest {
    @Test
    fun accessibilityConfigurationCannotTakeScreenshots() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.resources.getXml(R.xml.accessibility_service_config).use { xml ->
            while (xml.eventType != XmlPullParser.START_TAG && xml.eventType != XmlPullParser.END_DOCUMENT) {
                xml.next()
            }
            assertTrue(xml.name == "accessibility-service")
            assertFalse(xml.getAttributeBooleanValue(
                "http://schemas.android.com/apk/res/android", "canTakeScreenshot", false,
            ))
        }
        assertNull("No image without active Android consent", ScreenCaptureManager.getInstance().captureSnapshotJpeg())
    }

    @Test
    fun dismissingAndroidConsentDoesNotStartScreenCapture() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val capture = ScreenCaptureManager.getInstance()
        assertFalse(capture.isSharing.value)

        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
            val automation = instrumentation.uiAutomation
            fun visiblePackage() = automation.rootInActiveWindow?.packageName?.toString()
            assertTrue("JARVIS is the foreground activity", waitFor { visiblePackage() == context.packageName })
            scenario.onActivity { activity ->
                // Exercise the production result handler without requiring personal provider
                // credentials or starting any recording. The test only dismisses consent.
                val manager = checkNotNull(activity.getSystemService(MediaProjectionManager::class.java))
                activity.screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
            }
            val approvedSystemPackages = setOf(
                "com.android.systemui",
                "com.android.permissioncontroller",
                "com.google.android.permissioncontroller",
            )
            assertTrue("Android must display its real consent window", waitFor {
                visiblePackage() in approvedSystemPackages
            })
            val downTime = SystemClock.uptimeMillis()
            assertTrue(automation.injectInputEvent(
                KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0), true,
            ))
            assertTrue(automation.injectInputEvent(
                KeyEvent(downTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0), true,
            ))
            assertTrue("Dismissing consent returns to JARVIS", waitFor { visiblePackage() == context.packageName })
            scenario.onActivity {
                assertFalse(capture.isSharing.value)
                assertFalse(capture.hasReceivedFrame.value)
                assertNull(capture.activeSessionId())
                assertNull(capture.captureSnapshotJpeg())
            }
        }
    }

    private fun waitFor(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 10_000L
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return true
            SystemClock.sleep(100L)
        }
        return false
    }
}
