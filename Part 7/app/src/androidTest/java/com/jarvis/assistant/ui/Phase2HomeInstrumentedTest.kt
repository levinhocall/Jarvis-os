package com.jarvis.assistant.ui

import android.content.Intent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.R
import com.jarvis.assistant.audio.MicrophoneOwnership
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.ui.home.MainActivity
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
}
