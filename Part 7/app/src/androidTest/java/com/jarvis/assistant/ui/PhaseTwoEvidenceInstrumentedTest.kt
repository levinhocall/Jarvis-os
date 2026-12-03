package com.jarvis.assistant.ui

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.view.View
import androidx.appcompat.app.AppCompatDelegate
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.ui.directives.VoiceModeActivity
import com.jarvis.assistant.ui.home.MainActivity
import com.jarvis.assistant.ui.memory.MemoryActivity
import com.jarvis.assistant.ui.permission.PermissionActivity
import com.jarvis.assistant.ui.settings.SettingsFragment
import com.jarvis.assistant.ui.settings.SetupGuideBottomSheet
import com.jarvis.assistant.util.ThemeManager
import android.provider.MediaStore
import java.io.OutputStream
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

        assumeTrue(Build.VERSION.SDK_INT >= 29)
        // Gradle can uninstall the tested APK after instrumentation. The disposable
        // runner pulls only these opt-in synthetic test frames from Downloads.
        fun publish(name: String, mime: String, write: (OutputStream) -> Unit) {
            val resolver = context.contentResolver
            val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/JarvisPhase2Evidence")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }))
            try {
                checkNotNull(resolver.openOutputStream(uri)).use(write)
                check(resolver.update(uri, ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }, null, null) == 1)
            } catch (failure: Throwable) {
                resolver.delete(uri, null, null)
                throw failure
            }
        }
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
                publish("$name.png", "image/png") { stream ->
                    assertTrue("PNG encoding failed for $name", bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
                }
            } finally {
                bitmap.recycle()
            }
        }

        val appLaunchMeasurements = mutableListOf<Pair<String, Long>>()

        fun captureHomeAndChat(themeSuffix: String, default: Boolean = false) {
            val launch = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            val started = SystemClock.elapsedRealtime()
            ActivityScenario.launch<MainActivity>(launch).use { app ->
                appLaunchMeasurements += themeSuffix.ifBlank { "default" } to (SystemClock.elapsedRealtime() - started)
                val suffix = if (themeSuffix.isBlank()) "" else "-$themeSuffix"
                frame("home$suffix", settleMillis = 2_500)
                app.onActivity { it.selectTab(MainActivity.TAB_CHAT) }
                frame("chat$suffix")
                if (default) {
                    app.onActivity { it.selectTab(MainActivity.TAB_CODING) }
                    frame("coding")
                    app.onActivity { it.selectTab(MainActivity.TAB_SETTINGS) }
                    frame("settings")
                    var openedGuide = false
                    app.onActivity { activity ->
                        val entry = activity.findViewById<View>(R.id.btnSetupGuide)
                        if (entry != null) {
                            assertTrue("Setup guide could not be opened", entry.performClick())
                            val manager = activity.supportFragmentManager.fragments
                                .filterIsInstance<SettingsFragment>().single().childFragmentManager
                            val guide = manager.findFragmentByTag(SetupGuideBottomSheet.TAG)
                            assertTrue("Setup guide is not rendered", guide?.view?.findViewById<View>(R.id.setupTitle) != null)
                            openedGuide = true
                        }
                    }
                    if (openedGuide) frame("setup")
                }
            }
        }

        val previousTheme = prefs.appTheme
        val previousNightMode = AppCompatDelegate.getDefaultNightMode()
        captureHomeAndChat("", default = true)
        try {
            for (theme in listOf("light", "amoled")) {
                instrumentation.runOnMainSync {
                    prefs.appTheme = theme
                    ThemeManager.applyNightPreference(theme)
                }
                captureHomeAndChat(theme)
            }
        } finally {
            instrumentation.runOnMainSync {
                prefs.appTheme = previousTheme
                AppCompatDelegate.setDefaultNightMode(previousNightMode)
            }
        }
        val observations = buildString {
            appendLine("Android SDK: ${Build.VERSION.SDK_INT}; emulator hardware: ${Build.HARDWARE}")
            appendLine("Font scale: ${context.resources.configuration.fontScale}; default emulator viewport")
            appendLine("Wall-clock duration of ActivityScenario.launch(MainActivity), milliseconds")
            appendLine("Disposable emulator, one observation per theme; includes instrumentation/activity lifecycle overhead.")
            appendLine("Process is already instrumented; these are not cold startup, FPS, jank or device benchmarks.")
            appLaunchMeasurements.forEach { (theme, millis) -> appendLine("$theme=$millis") }
        }
        publish("emulator-launch-observations.txt", "text/plain") { it.write(observations.toByteArray(Charsets.UTF_8)) }

        val voice = Intent(context, VoiceModeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        // Capture genuine idle voice. The test does not tap Start or configure a provider.
        ActivityScenario.launch<VoiceModeActivity>(voice).use { frame("voice") }
        val memory = Intent(context, MemoryActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ActivityScenario.launch<MemoryActivity>(memory).use { frame("memory") }
        val permissionsScreen = Intent(context, PermissionActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ActivityScenario.launch<PermissionActivity>(permissionsScreen).use { frame("permissions") }
    }
}
