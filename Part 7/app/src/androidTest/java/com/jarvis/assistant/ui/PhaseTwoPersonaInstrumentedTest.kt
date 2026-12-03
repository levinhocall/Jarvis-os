package com.jarvis.assistant.ui

import android.content.Intent
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.ui.settings.PersonaActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhaseTwoPersonaInstrumentedTest {
    @Test fun voiceAndNamePreviewAreLiveWithoutSaving() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = (context.applicationContext as JarvisApp).preferences
        val previousVoice = preferences.voice
        val previousName = preferences.userName
        ActivityScenario.launch<PersonaActivity>(Intent(context, PersonaActivity::class.java)).use { screen ->
            screen.onActivity {
                it.findViewById<RadioGroup>(R.id.rgVoiceGroup).check(R.id.rbVoiceKore)
                it.findViewById<EditText>(R.id.etUserName).setText("Emulator preview")
                assertTrue(it.findViewById<TextView>(R.id.tvPersonaPreview).text.endsWith("Kore"))
                assertEquals(
                    context.getString(R.string.phase2_persona_greeting, "Emulator preview"),
                    it.findViewById<TextView>(R.id.tvPersonaGreeting).text.toString()
                )
                assertEquals(previousVoice, preferences.voice)
                assertEquals(previousName, preferences.userName)
            }
        }
    }
}
