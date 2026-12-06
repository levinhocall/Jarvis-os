package com.jarvis.assistant.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.WindowInsets
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.audio.MicrophoneOwnership
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.ui.directives.VoiceModeActivity
import com.jarvis.assistant.ui.home.MainActivity
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in checks against real emulator UI. Run via verify-phase-two-adaptive-emulator.sh. */
@RunWith(AndroidJUnit4::class)
class PhaseTwoAdaptiveInstrumentedTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Before fun disposableEmulatorOnly() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("phase2Adaptive") == "true")
        assertTrue("Use the Android 16 emulator", Build.VERSION.SDK_INT >= 36 &&
            (Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish"))
        val context = instrumentation.targetContext
        val prefs = (context.applicationContext as JarvisApp).preferences
        assertTrue("Use disposable app state without a voice API key",
            prefs.apiKey.isBlank() && prefs.getNextActiveKey("gemini").isNullOrBlank())
        checkInactiveVoice()
        // Pregrant only on the dedicated emulator, avoiding an Android permission dialog in Voice.
        for (permission in listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, permission)
        }
    }

    @Test fun homeChatAndVoiceAreReachableInLargeTextLandscape() {
        open(MainActivity::class.java).use { scenario ->
            orient(scenario, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE) {
                scenario.onActivity {
                    assertFullyVisible(it.requireControl(R.id.btnTopChat))
                    val composer = it.requireControl(R.id.btnBarKeyboard)
                    composer.requestRectangleOnScreen(Rect(0, 0, composer.width, composer.height), true)
                }
                await(scenario, "Home composer and Voice are reachable in landscape") {
                    isFullyVisible(it.requireControl(R.id.btnBarKeyboard)) &&
                        isFullyVisible(it.requireControl(R.id.btnBarVoice))
                }
                // Exercise navigation independently of the IME, which has its own test.
                scenario.onActivity { it.selectTab(MainActivity.TAB_CHAT) }
                await(scenario, "Chat composer and send are visible in landscape") { activity ->
                    isFullyVisible(activity.requireControl(R.id.etMessageInput)) &&
                        isFullyVisible(activity.requireControl(R.id.btnSendMessage))
                }
            }
        }

        open(VoiceModeActivity::class.java).use { scenario ->
            orient(scenario, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE) {
                await(scenario, "Voice header visible in landscape") {
                    isFullyVisible(it.requireControl(R.id.backVoice)) &&
                        isFullyVisible(it.requireControl(R.id.voiceSettings))
                }
                scenario.onActivity {
                    val start = it.requireControl(R.id.startVoice)
                    start.requestRectangleOnScreen(Rect(0, 0, start.width, start.height), true)
                }
                await(scenario, "Voice start control reachable by scrolling in landscape") {
                    isFullyVisible(it.requireControl(R.id.startVoice))
                }
                scenario.onActivity {
                    val transcript = it.requireControl(R.id.toggleTranscript)
                    transcript.requestRectangleOnScreen(Rect(0, 0, transcript.width, transcript.height), true)
                }
                await(scenario, "Voice transcript control fully reachable in large-text landscape") {
                    isFullyVisible(it.requireControl(R.id.toggleTranscript))
                }
                scenario.onActivity { activity ->
                    val transcript = activity.requireControl(R.id.toggleTranscript)
                    val insets = checkNotNull(activity.window.decorView.rootWindowInsets)
                        .getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    val safeBottom = activity.windowManager.currentWindowMetrics.bounds.bottom - insets.bottom
                    val location = IntArray(2)
                    transcript.getLocationOnScreen(location)
                    assertTrue("Voice transcript control intersects the bottom system inset",
                        location[1] + transcript.height <= safeBottom + 1)
                    assertTrue(transcript.performClick())
                    assertTrue(activity.requireControl(R.id.transcriptPanel).isShown)
                }
            }
        }
        checkInactiveVoice()
    }

    @Test fun portraitChatComposerAndSendDoNotOverlapRealKeyboardAtLargeText() {
        open(MainActivity::class.java).use { scenario ->
            orient(scenario, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT) {
                scenario.onActivity {
                    val composer = it.requireControl(R.id.btnBarKeyboard)
                    composer.requestRectangleOnScreen(Rect(0, 0, composer.width, composer.height), true)
                }
                await(scenario, "Home composer is reachable in portrait") {
                    isFullyVisible(it.requireControl(R.id.btnBarKeyboard))
                }
                scenario.onActivity { assertTrue(it.requireControl(R.id.btnBarKeyboard).performClick()) }
                await(scenario, "Real software keyboard visible") { activity ->
                    activity.window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
                }
                scenario.onActivity { activity ->
                    val ime = checkNotNull(activity.window.decorView.rootWindowInsets).getInsets(WindowInsets.Type.ime())
                    assertTrue("Native IME reported no bottom inset", ime.bottom > 0)
                    val imeTop = activity.windowManager.currentWindowMetrics.bounds.bottom - ime.bottom
                    for (id in listOf(R.id.etMessageInput, R.id.btnSendMessage)) {
                        val control = activity.requireControl(id)
                        assertFullyVisible(control)
                        val location = IntArray(2)
                        control.getLocationOnScreen(location)
                        assertTrue("Control ${control.resources.getResourceEntryName(id)} intersects IME",
                            location[1] + control.height <= imeTop + 1)
                    }
                }
            }
        }
        checkInactiveVoice()
    }

    private fun checkInactiveVoice() {
        assertFalse("Test must not start a real voice session", JarvisConversationService.isSessionOn.value)
        assertFalse("Test must not start wake listening", JarvisConversationService.isStandby.value)
        assertNull("Test must not own microphone capture", MicrophoneOwnership.owner.value)
    }

    private fun <T : Activity> open(activity: Class<T>): ActivityScenario<T> =
        ActivityScenario.launch<T>(Intent(instrumentation.targetContext, activity)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))

    private fun <T : Activity> orient(
        scenario: ActivityScenario<T>,
        requested: Int,
        expected: Int,
        afterReconfiguration: () -> Unit,
    ) {
        var original = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        scenario.onActivity { original = it.requestedOrientation }
        try {
            scenario.onActivity { it.requestedOrientation = requested }
            await(scenario, "requested screen orientation and viewport font scale") {
                it.resources.configuration.orientation == expected &&
                    abs(it.resources.configuration.fontScale - 1.5f) < 0.02f
            }
            scenario.onActivity { assertEquals(expected, it.resources.configuration.orientation) }
            afterReconfiguration()
        } finally {
            scenario.onActivity { it.requestedOrientation = original }
        }
    }

    private fun <T : Activity> await(
        scenario: ActivityScenario<T>,
        description: String,
        condition: (T) -> Boolean,
    ) {
        repeat(50) {
            instrumentation.waitForIdleSync()
            var ready = false
            scenario.onActivity { ready = condition(it) }
            if (ready) return
            SystemClock.sleep(100)
        }
        throw AssertionError("Did not observe: $description")
    }

    private fun Activity.requireControl(id: Int): View =
        checkNotNull(findViewById<View>(id)) { "Missing control: ${resources.getResourceEntryName(id)}" }

    private fun isFullyVisible(view: View): Boolean {
        val visible = Rect()
        return view.isShown && view.width > 0 && view.height > 0 && view.getGlobalVisibleRect(visible) &&
            visible.width() >= view.width - 1 && visible.height() >= view.height - 1
    }

    private fun assertFullyVisible(view: View) =
        assertTrue("Clipped or hidden control: ${view.resources.getResourceEntryName(view.id)}", isFullyVisible(view))
}
