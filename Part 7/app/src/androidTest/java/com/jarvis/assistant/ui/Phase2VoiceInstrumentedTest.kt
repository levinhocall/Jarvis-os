package com.jarvis.assistant.ui

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.audio.MicrophoneOwnership
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.ui.directives.VoiceModeActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Phase2VoiceInstrumentedTest {
    @Test fun openingAndRecreatingVoiceKeepsMicrophoneOffUntilExplicitAction() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = (context.applicationContext as JarvisApp).preferences
        assumeTrue(prefs.apiKey.isBlank() && prefs.getNextActiveKey("gemini").isNullOrBlank())
        assumeTrue(!JarvisConversationService.isSessionOn.value && !JarvisConversationService.isStandby.value)
        assumeTrue(MicrophoneOwnership.owner.value == null)

        ActivityScenario.launch<VoiceModeActivity>(
            Intent(context, VoiceModeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ).use { scenario ->
            fun assertIdle(activity: VoiceModeActivity) {
                val status = activity.findViewById<TextView>(R.id.voiceStatus)
                assertEquals(activity.getString(R.string.plasma_idle), status.text.toString())
                assertTrue(ViewCompat.isAccessibilityHeading(status))
                assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, status.accessibilityLiveRegion)
                val orbFrame = activity.findViewById<FrameLayout>(R.id.voiceOrbFrame)
                assertSame(orbFrame.parent, status.parent)
                assertTrue(orbFrame.isShown)
                assertTrue((0 until orbFrame.childCount).any { orbFrame.getChildAt(it).isShown })
                assertRoundedSurface(orbFrame.parent as View)
                for (id in listOf(R.id.backVoice, R.id.voiceSettings)) {
                    val control = activity.findViewById<View>(id)
                    assertTrue(control.isShown && control.isEnabled)
                    assertFalse(control.contentDescription.isNullOrBlank())
                    val touchTarget = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                    assertTrue(control.layoutParams.width >= touchTarget)
                    assertTrue(control.layoutParams.height >= touchTarget)
                }
                assertTrue(activity.findViewById<View>(R.id.startVoice).isShown)
                assertFalse(activity.findViewById<View>(R.id.voiceControls).isShown)
                assertFalse(JarvisConversationService.isSessionOn.value)
                assertFalse(JarvisConversationService.isStandby.value)
                assertNull(MicrophoneOwnership.owner.value)
            }

            scenario.onActivity { activity ->
                assertIdle(activity)
                val toggle = activity.findViewById<View>(R.id.toggleTranscript)
                val panel = activity.findViewById<View>(R.id.transcriptPanel)
                assertFalse(panel.isShown)
                assertTrue(toggle.performClick())
                assertTrue(panel.isShown)
                assertRoundedSurface(panel)
                assertNull(MicrophoneOwnership.owner.value)
                assertTrue(toggle.performClick())
                assertFalse(panel.isShown)
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertIdle(activity)
                assertTrue(activity.findViewById<View>(R.id.startVoice).performClick())
                assertEquals(activity.getString(R.string.plasma_key_required),
                    activity.findViewById<TextView>(R.id.voiceReason).text.toString())
                assertFalse(JarvisConversationService.isSessionOn.value)
                assertNull(MicrophoneOwnership.owner.value)
            }
        }
    }

    private fun assertRoundedSurface(view: View) {
        val background = view.background as? GradientDrawable
        assertTrue("Voice panel should use a rounded shape", background != null && background.cornerRadius > 0f)
    }
}
