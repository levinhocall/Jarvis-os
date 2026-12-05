package com.jarvis.assistant.ui

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.audio.MicrophoneOwnership
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.ui.chat.ChatHistoryBottomSheet
import com.jarvis.assistant.ui.home.MainActivity
import com.jarvis.assistant.ui.directives.VoiceModeActivity
import com.jarvis.assistant.ui.settings.ApiConnectionActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Phase2ChatInstrumentedTest {
    @Test fun emptyChatOpensGeminiSetupAndPreservesDraftWithoutStartingVoice() {
        val app = JarvisApp.instance
        assumeTrue("Requires disposable app without a configured provider",
            app.preferences.apiKey.isBlank() && app.preferences.getApiKeyPool("gemini").isEmpty())
        val repository = app.conversationRepository
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(ApiConnectionActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val previousSession = runBlocking { repository.restoreMostRecentActiveSession() }
                val session = runBlocking { repository.createNewSession("New Chat") }
                try {
                    scenario.onActivity { it.selectTab(MainActivity.TAB_CHAT) }
                    val deadline = SystemClock.uptimeMillis() + 5_000
                    var visible = false
                    do {
                        scenario.onActivity {
                            visible = it.findViewById<View>(R.id.btnChatProviderSetup)
                                ?.let { setup -> setup.isShown && setup.width > 0 && setup.height > 0 } == true
                        }
                        if (!visible) SystemClock.sleep(50)
                    } while (!visible && SystemClock.uptimeMillis() < deadline)
                    assertTrue("Empty Chat never displayed the provider CTA", visible)
                    scenario.onActivity { activity ->
                        val setup = activity.findViewById<TextView>(R.id.btnChatProviderSetup)
                        val min = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                        assertTrue(setup.width >= min && setup.height >= min)
                        assertEquals(activity.getString(R.string.phase2_chat_setup_gemini), setup.text.toString())
                        assertTrue(activity.findViewById<View>(R.id.btnChatVoice).isShown)
                        activity.findViewById<EditText>(R.id.etMessageInput).setText("Keep my draft")
                        assertFalse(activity.findViewById<View>(R.id.btnSendMessage).isEnabled)
                        assertTrue(setup.performClick())
                    }
                    val settings = checkNotNull(
                        instrumentation.waitForMonitorWithTimeout(monitor, 5_000) as? ApiConnectionActivity
                    ) { "Chat CTA did not open provider settings" }
                    instrumentation.runOnMainSync {
                        assertNotNull(settings.findViewById<View>(R.id.etApiKey))
                        assertFalse(JarvisConversationService.isServiceRunning())
                        assertNull(MicrophoneOwnership.owner.value)
                        settings.finish()
                    }
                    instrumentation.waitForIdleSync()
                    scenario.onActivity { activity ->
                        assertEquals("Keep my draft", activity.findViewById<EditText>(R.id.etMessageInput).text.toString())
                        assertFalse(JarvisConversationService.isSessionOn.value)
                        assertFalse(JarvisConversationService.isServiceRunning())
                        assertNull(MicrophoneOwnership.owner.value)
                    }
                } finally {
                    runBlocking {
                        repository.deleteSession(session.id)
                        if (previousSession != null) repository.selectSession(previousSession)
                    }
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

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
