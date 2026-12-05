package com.jarvis.assistant.ui

import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.audio.MicrophoneOwnership
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.ui.chat.ChatComposerState
import com.jarvis.assistant.ui.home.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
class StandaloneTextChatInstrumentedTest {
    @Test fun realSendRetriesDraftAndShowsReplyWithoutStartingVoice() {
        val app = JarvisApp.instance
        assumeTrue("Requires a disposable app without a configured provider",
            app.preferences.apiKey.isBlank() && app.preferences.getApiKeyPool("gemini").isEmpty())
        val repository = app.conversationRepository
        val received = CopyOnWriteArrayList<String>()
        val question = "Who is Tony Stark?"
        val answer = "Tony Stark is Iron Man."
        val instrumentation = InstrumentationRegistry.getInstrumentation()

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val previousSession = runBlocking { repository.restoreMostRecentActiveSession() }
            val session = runBlocking { repository.createNewSession("New Chat") }
            try {
                scenario.onActivity { activity ->
                    val draft = ViewModelProvider(activity)[ChatComposerState::class.java]
                    draft.standaloneTextReplyOverride = { text ->
                        check(!JarvisConversationService.isServiceRunning())
                        check(MicrophoneOwnership.owner.value == null)
                        received.add(text)
                        if (received.size == 1) throw IOException("Synthetic error")
                        answer
                    }
                    activity.selectTab(MainActivity.TAB_CHAT)
                }
                assertTrue(eventually(scenario) { it.findViewById<View>(R.id.btnSendMessage)?.isShown == true })
                scenario.onActivity { activity ->
                    activity.findViewById<EditText>(R.id.etMessageInput).setText(question)
                    assertVoiceIdle()
                    assertTrue(activity.findViewById<View>(R.id.btnSendMessage).isEnabled)
                }
                tapVisibleSend(scenario)
                assertTrue("Failed send must restore Send and retain the question", eventually(scenario) { activity ->
                    received.size == 1 && activity.findViewById<View>(R.id.btnSendMessage).isEnabled &&
                        activity.findViewById<EditText>(R.id.etMessageInput).text.toString() == question
                })
                assertTrue(runBlocking { repository.getMessages(session.id).isEmpty() })
                tapVisibleSend(scenario)
                assertTrue("The second tap did not reach the text provider", eventually(scenario) {
                    received.size >= 2
                })
                assertEquals(listOf(question, question), received.toList())
                assertTrue("Standalone Chat did not clear the submitted draft", eventually(scenario) { activity ->
                    activity.findViewById<EditText>(R.id.etMessageInput).text.isEmpty()
                })
                scenario.onActivity { assertVoiceIdle() }
                val saved = runBlocking { repository.getMessages(session.id) }
                assertEquals("Stored Chat roles", listOf("USER", "ASSISTANT"), saved.map { it.role })
                assertEquals("Stored Chat text", listOf(question, answer), saved.map { it.content })
                assertTrue("Active Chat did not render the typed question and canned reply in one row",
                    eventually(scenario) { activity ->
                        val chatRows = activity.findViewById<ViewGroup>(R.id.rvChatMessages)
                        (0 until chatRows.childCount).any { index ->
                            val row = chatRows.getChildAt(index)
                            val user = row.findViewById<TextView>(R.id.tvUserMessage)
                            val assistant = row.findViewById<TextView>(R.id.tvAssistantMessage)
                            user?.isShown == true && assistant?.isShown == true &&
                                user.text.toString() == question && assistant.text.toString() == answer
                        }
                    })
            } finally {
                scenario.onActivity { activity ->
                    ViewModelProvider(activity)[ChatComposerState::class.java].standaloneTextReplyOverride = null
                }
                instrumentation.waitForIdleSync()
                runBlocking {
                    repository.deleteSession(session.id)
                    if (previousSession != null) repository.selectSession(previousSession)
                }
            }
        }
    }

    private fun assertVoiceIdle() {
        assertFalse(JarvisConversationService.isSessionOn.value)
        assertFalse(JarvisConversationService.isServiceRunning())
        assertNull(MicrophoneOwnership.owner.value)
    }

    private fun tapVisibleSend(scenario: ActivityScenario<MainActivity>) {
        val rect = Rect()
        scenario.onActivity { activity ->
            val send = activity.findViewById<View>(R.id.btnSendMessage)
            assertTrue(send.isEnabled && send.getLocalVisibleRect(rect))
            val location = IntArray(2)
            send.getLocationOnScreen(location)
            rect.offset(location[0], location[1])
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val now = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action,
                rect.exactCenterX(), rect.exactCenterY(), 0)
            try { instrumentation.sendPointerSync(event) } finally { event.recycle() }
        }
    }

    private fun eventually(scenario: ActivityScenario<MainActivity>, predicate: (MainActivity) -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 8_000
        do {
            var ready = false
            scenario.onActivity { ready = predicate(it) }
            if (ready) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
