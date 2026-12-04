package com.jarvis.assistant.ui

import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.ui.directives.VoiceModeActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

        ActivityScenario.launch<VoiceModeActivity>(
            Intent(context, VoiceModeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ).use { scenario ->
            fun assertIdle(activity: VoiceModeActivity) {
                val status = activity.findViewById<TextView>(R.id.voiceStatus)
                assertEquals(activity.getString(R.string.plasma_idle), status.text.toString())
                assertTrue(activity.findViewById<View>(R.id.startVoice).isShown)
                assertFalse(activity.findViewById<View>(R.id.voiceControls).isShown)
                assertFalse(JarvisConversationService.isSessionOn.value)
                assertFalse(JarvisConversationService.isStandby.value)
            }

            scenario.onActivity { assertIdle(it) }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertIdle(activity)
                assertTrue(activity.findViewById<View>(R.id.startVoice).performClick())
                assertEquals(activity.getString(R.string.plasma_key_required),
                    activity.findViewById<TextView>(R.id.voiceReason).text.toString())
                assertFalse(JarvisConversationService.isSessionOn.value)
            }
        }
    }
}
