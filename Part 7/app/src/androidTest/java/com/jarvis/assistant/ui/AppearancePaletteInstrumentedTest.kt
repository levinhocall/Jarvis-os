package com.jarvis.assistant.ui

import android.content.Context
import android.graphics.Color
import android.view.ContextThemeWrapper
import androidx.core.graphics.ColorUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.R
import com.jarvis.assistant.data.preferences.AppPreferences
import com.jarvis.assistant.util.ThemeManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppearancePaletteInstrumentedTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun amoledSelectionPersistsAndUsesTrueBlack() {
        val namespace = "appearance-palette-test-" + java.util.UUID.randomUUID()
        val encryptedNamespace = "$namespace-encrypted"
        try {
            AppPreferences(context, namespace, encryptedNamespace).appTheme = "amoled"
            assertEquals("amoled", AppPreferences(context, namespace, encryptedNamespace).appTheme)
            assertEquals(Color.BLACK, ThemeManager.getThemeBgColor(context, "amoled", null))
        } finally {
            context.deleteSharedPreferences(namespace)
            context.deleteSharedPreferences(encryptedNamespace)
        }
    }

    @Test fun primaryAndSupportingTextMeetMinimumContrastOnCoreSurfaces() {
        val styles = listOf(
            R.style.Theme_JarvisAssistant_Light,
            R.style.Theme_JarvisAssistant_Dark,
            R.style.Theme_JarvisAssistant_Amoled,
        )
        for (style in styles) {
            val themed = ContextThemeWrapper(context, style)
            val foreground = listOf(R.attr.themeTextPrimary, R.attr.themeTextMuted)
            val backgrounds = listOf(R.attr.themeBg, R.attr.themeSurface, R.attr.themeInputBg)
            for (text in foreground) for (background in backgrounds) {
                assertTrue("Core text contrast is insufficient in style $style",
                    ColorUtils.calculateContrast(themed.token(text), themed.token(background)) >= 4.5)
            }
            assertTrue("Accent button contrast is insufficient in style $style",
                ColorUtils.calculateContrast(
                    themed.token(com.google.android.material.R.attr.colorOnPrimary),
                    themed.token(R.attr.themeAccent),
                ) >= 4.5)
        }
    }

    private fun Context.token(attr: Int): Int {
        val a = obtainStyledAttributes(intArrayOf(attr))
        return try { a.getColor(0, Color.TRANSPARENT) } finally { a.recycle() }
    }
}
