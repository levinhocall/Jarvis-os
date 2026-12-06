package com.jarvis.assistant.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Rect
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.R
import com.jarvis.assistant.audio.MicrophoneOwnership
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.ui.directives.VoiceModeActivity
import com.jarvis.assistant.ui.home.MainActivity
import com.jarvis.assistant.ui.memory.MemoryActivity
import com.jarvis.assistant.ui.vision.NeuralLensActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Phase2HomeInstrumentedTest {
    @Test fun openComposerAndBackDoesNotStartAMicrophoneSession() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.bottomDock).visibility)
                val composer = activity.findViewById<View>(R.id.btnBarKeyboard)
                assertTrue(composer.isShown)
                assertTrue(composer.performClick())
                assertTrue(activity.findViewById<View>(R.id.etMessageInput).isShown)
                assertFalse(JarvisConversationService.isSessionOn.value)
                assertNull(MicrophoneOwnership.owner.value)
                activity.onBackPressedDispatcher.onBackPressed()
                assertTrue(composer.isShown)
                assertNull(MicrophoneOwnership.owner.value)
            }
        }
    }

    @Test fun homeScanAndMemoryOpenTheirExistingScreensWithoutStartingVoice() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        listOf(
            R.id.btnHomeScan to NeuralLensActivity::class.java,
            R.id.btnHomeMemory to MemoryActivity::class.java
        ).forEach { (id, target) ->
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
                instrumentation.waitForIdleSync()
                val monitor = instrumentation.addMonitor(target.name, null, false)
                var launched: Activity? = null
                try {
                    scenario.onActivity { activity ->
                        val shortcut = checkNotNull(activity.findViewById<View>(id))
                        val minimum = (48f * activity.resources.displayMetrics.density).toInt()
                        val bounds = Rect()
                        assertTrue(shortcut.isShown && shortcut.getGlobalVisibleRect(bounds))
                        assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
                        assertNull(MicrophoneOwnership.owner.value)
                        assertTrue(shortcut.performClick())
                    }
                    launched = instrumentation.waitForMonitorWithTimeout(monitor, 5_000)
                    assertTrue("Home shortcut must open ${target.simpleName}", target.isInstance(launched))
                    instrumentation.waitForIdleSync()
                    assertFalse(JarvisConversationService.isSessionOn.value)
                    assertNull(MicrophoneOwnership.owner.value)
                } finally {
                    instrumentation.removeMonitor(monitor)
                    launched?.let { opened -> instrumentation.runOnMainSync { opened.finish() } }
                }
            }
        }
    }

    @Test fun distinctHomeVoiceTargetOpensIdleVoiceWithoutStartingCapture() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
            instrumentation.waitForIdleSync()
            val monitor = instrumentation.addMonitor(VoiceModeActivity::class.java.name, null, false)
            var launched: Activity? = null
            try {
                scenario.onActivity { activity ->
                    val composer = activity.findViewById<View>(R.id.btnBarKeyboard)
                    val voice = activity.findViewById<View>(R.id.btnBarVoice)
                    val dock = activity.findViewById<View>(R.id.layoutHomeActionBar)
                    assertTrue(dock.isShown && dock.background != null)
                    val minimumTarget = (48f * activity.resources.displayMetrics.density).toInt()
                    assertTrue(voice.width >= minimumTarget && voice.height >= minimumTarget)
                    val composerBounds = Rect()
                    val voiceBounds = Rect()
                    assertTrue(composer.isShown && composer.getGlobalVisibleRect(composerBounds))
                    assertTrue(voice.isShown && voice.getGlobalVisibleRect(voiceBounds))
                    assertTrue(voiceBounds.width() >= minimumTarget && voiceBounds.height() >= minimumTarget)
                    assertFalse("The two visible controls must not overlap", Rect.intersects(composerBounds, voiceBounds))
                    assertEquals(activity.getString(R.string.phase2_home_open_voice), voice.contentDescription)
                    val status = checkNotNull(activity.findViewById<TextView>(R.id.tvListeningStatus))
                    assertTrue(status.isShown)
                    assertEquals(activity.getString(R.string.phase2_home_voice_off), status.text.toString())
                    assertNull(MicrophoneOwnership.owner.value)
                    assertTrue(voice.performClick())
                }
                val voiceActivity = instrumentation.waitForMonitorWithTimeout(monitor, 5_000)
                launched = voiceActivity
                assertTrue("Home Voice must open VoiceModeActivity", voiceActivity is VoiceModeActivity)
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    checkNotNull(voiceActivity)
                    assertTrue(voiceActivity.findViewById<View>(R.id.startVoice).isShown)
                    assertFalse(voiceActivity.findViewById<View>(R.id.voiceControls).isShown)
                    assertFalse(JarvisConversationService.isSessionOn.value)
                    assertNull(MicrophoneOwnership.owner.value)
                }
            } finally {
                instrumentation.removeMonitor(monitor)
                launched?.let { voiceActivity -> instrumentation.runOnMainSync { voiceActivity.finish() } }
            }
        }
    }
}
