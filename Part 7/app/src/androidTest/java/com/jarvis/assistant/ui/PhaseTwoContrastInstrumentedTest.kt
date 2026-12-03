package com.jarvis.assistant.ui

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import androidx.core.graphics.ColorUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.R
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhaseTwoContrastInstrumentedTest {
    @Test fun filledAndNeutralVoiceButtonsUseReadableResolvedColors() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.runOnMainSync {
            val themes = listOf(
                R.style.Theme_JarvisAssistant_Light,
                R.style.Theme_JarvisAssistant_Dark,
                R.style.Theme_JarvisAssistant_Amoled
            )
            themes.forEach { theme ->
                val themed = ContextThemeWrapper(context, theme)
                val inflater = LayoutInflater.from(themed)
                val voice: View = inflater.inflate(R.layout.activity_voice_mode, null)
                val handsFree: View = inflater.inflate(R.layout.activity_hands_free, null)
                listOf(
                    voice.findViewById<Button>(R.id.startVoice),
                    voice.findViewById<Button>(R.id.toggleTranscript),
                    handsFree.findViewById<Button>(R.id.btnConfigureApi)
                ).forEach { button ->
                    assertNull("A tint must not replace the tested surface color", button.backgroundTintList)
                    val shape = (button.background as RippleDrawable).getDrawable(0) as GradientDrawable
                    val fill = checkNotNull(shape.color).defaultColor
                    val ratio = ColorUtils.calculateContrast(button.currentTextColor, fill)
                    assertTrue("Button ${button.id} at theme $theme has contrast $ratio", ratio >= 4.5)
                }
            }
        }
    }
}
