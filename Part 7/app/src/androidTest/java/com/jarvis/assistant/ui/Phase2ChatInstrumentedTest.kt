package com.jarvis.assistant.ui

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.view.View
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.R
import com.jarvis.assistant.audio.MicrophoneOwnership
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.ui.chat.ChatHistoryBottomSheet
import com.jarvis.assistant.ui.home.MainActivity
import com.jarvis.assistant.ui.directives.VoiceModeActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Phase2ChatInstrumentedTest {
    @Test fun textDraftAndHistoryNeverStartVoice() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val intent = Intent(context, MainActivity::class.java)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertFalse(JarvisConversationService.isSessionOn.value)
                assertNull(MicrophoneOwnership.owner.value)
                activity.selectTab(MainActivity.TAB_CHAT)
                val send = activity.findViewById<View>(R.id.btnSendMessage)
                val voice = activity.findViewById<View>(R.id.btnChatVoice)
                val minimum = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                assertTrue(send.layoutParams.height >= minimum)
                assertTrue(voice.layoutParams.width >= minimum)
                assertNotNull(voice.contentDescription)
                activity.findViewById<EditText>(R.id.etMessageInput).setText("Test draft")
                assertFalse(send.isEnabled)
                assertTrue(activity.findViewById<View>(R.id.tvChatSubtitle).isShown)
                assertNull(MicrophoneOwnership.owner.value)
            }
            val monitor = instrumentation.addMonitor(
                VoiceModeActivity::class.java.name,
                Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null),
                true
            )
            try {
                scenario.onActivity { activity ->
                    val connect = activity.findViewById<View>(R.id.btnChatConnect)
                    assertTrue(connect.isShown)
                    assertTrue(connect.isEnabled)
                    assertTrue(connect.performClick())
                    assertFalse(JarvisConversationService.isSessionOn.value)
                    assertNull(MicrophoneOwnership.owner.value)
                    assertEquals("Test draft", activity.findViewById<EditText>(R.id.etMessageInput).text.toString())
                }
                assertTrue(instrumentation.checkMonitorHit(monitor, 1))
            } finally {
                instrumentation.removeMonitor(monitor)
            }
            scenario.recreate()
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val draft = activity.findViewById<EditText>(R.id.etMessageInput)
                assertTrue(draft.isShown)
                assertEquals("Test draft", draft.text.toString())
                activity.findViewById<View>(R.id.btnChatMenu).performClick()
                activity.supportFragmentManager.executePendingTransactions()
                val sheet = activity.supportFragmentManager.findFragmentByTag(ChatHistoryBottomSheet.TAG)
                assertNotNull(sheet)
                (sheet as ChatHistoryBottomSheet).dismissNow()
                assertFalse(JarvisConversationService.isSessionOn.value)
                assertNull(MicrophoneOwnership.owner.value)
            }
        }
    }
}
