package com.jarvis.assistant.ui

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.ui.directives.VoiceModeActivity
import com.jarvis.assistant.ui.home.MainActivity
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real app frames for design review; not visual assertions or a replacement for the runtime suite.
 * Run only on a fresh, disposable emulator, never a device with a person's app data.
 */
@RunWith(AndroidJUnit4::class)
class PhaseTwoEvidenceInstrumentedTest {
    @Test fun captureExistingEntryScreens() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("phase2Evidence") == "true")
        assertTrue("Capture is restricted to Android Emulator",
            Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = (context.applicationContext as JarvisApp).preferences
        assertTrue("Use a fresh emulator without a voice provider key",
            prefs.apiKey.isBlank() && prefs.getNextActiveKey("gemini").isNullOrBlank())
        assertFalse("Do not capture an active voice session", JarvisConversationService.isSessionOn.value)
        assertFalse("Do not capture an active standby microphone", JarvisConversationService.isStandby.value)

        val dir = File(context.cacheDir, "phase2-evidence").apply { mkdirs() }
        assertTrue("Evidence directory unavailable", dir.isDirectory)
        val permissions = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        // Grant only on the disposable emulator to keep OS permission dialogs out of the frames.
        // No UI action enabling the microphone is invoked, and voice has no provider credentials.
        for (permission in permissions) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, permission)
        }

        fun frame(name: String, settleMillis: Long = 750) {
            instrumentation.waitForIdleSync()
            SystemClock.sleep(settleMillis)
            assertFalse("Unexpected active voice while capturing $name", JarvisConversationService.isSessionOn.value)
            assertFalse("Unexpected standby microphone while capturing $name", JarvisConversationService.isStandby.value)
            val automation = instrumentation.uiAutomation
            fun activePackage() = automation.rootInActiveWindow?.packageName?.toString()
            repeat(10) { if (activePackage() != context.packageName) SystemClock.sleep(150) }
            assertTrue("App window is not focused for $name", activePackage() == context.packageName)
            val bitmap = checkNotNull(automation.takeScreenshot()) {
                "Emulator screenshot unavailable for $name"
            }
            try {
                File(dir, "$name.png").outputStream().use { stream ->
                    assertTrue("PNG encoding failed for $name", bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
                }
            } finally {
                bitmap.recycle()
            }
        }

        val launch = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ActivityScenario.launch<MainActivity>(launch).use { app ->
            frame("home", settleMillis = 2_500)
            app.onActivity { it.selectTab(MainActivity.TAB_CHAT) }
            frame("chat")
            app.onActivity { it.selectTab(MainActivity.TAB_SETTINGS) }
            frame("settings")
        }
        val voice = Intent(context, VoiceModeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        // The existing Voice screen requests a session on first resume. With permissions settled
        // and real provider configuration absent, it renders its genuine idle/configuration state.
        ActivityScenario.launch<VoiceModeActivity>(voice).use { frame("voice") }
    }
}
