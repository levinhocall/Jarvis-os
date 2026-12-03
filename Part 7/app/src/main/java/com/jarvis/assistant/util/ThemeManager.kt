package com.jarvis.assistant.util

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R

object ThemeManager {

    fun resolveThemeKey(context: Context, key: String): String =
        if (key != "system") key else if (context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) "dark" else "light"

    fun applyNightPreference(key: String) {
        val mode = when (key) {
            "dark", "amoled" -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
            "light" -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
            else -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(mode)
    }

    fun cycleHomeTheme(context: android.content.Context): String {
        val preferences = JarvisApp.instance.preferences
        val previous = preferences.appTheme
        val next = HomeThemePolicy.next(previous)
        preferences.appTheme = next
        applyNightPreference(next)
        // AppCompat performs the required resource rebind; voice/database services retain ownership.
        if (context is Activity) {
            applyTheme(context)
            if (previous !in setOf("system", "light", "dark")) context.recreate()
        }
        return next
    }

    fun isLight(colorInt: Int): Boolean {
        val r = Color.red(colorInt) / 255.0
        val g = Color.green(colorInt) / 255.0
        val b = Color.blue(colorInt) / 255.0
        val lum = 0.299 * r + 0.587 * g + 0.114 * b
        return lum > 0.55
    }

    fun getThemeBgColor(themeKey: String, customHex: String?): Int =
        getThemeBgColor(JarvisApp.instance, themeKey, customHex)

    fun getThemeBgColor(context: Context, themeKey: String, customHex: String?): Int =
        when (resolveThemeKey(context, themeKey)) {
            "dark" -> ContextCompat.getColor(context, R.color.jarvis_dark_bg)
            "amoled" -> ContextCompat.getColor(context, R.color.jarvis_amoled_bg)
            "red" -> Color.parseColor("#0E0307")
            "sunset" -> Color.parseColor("#FFF0EA")
            "custom" -> runCatching { Color.parseColor(customHex ?: "#FFFFFF") }.getOrDefault(Color.WHITE)
            else -> ContextCompat.getColor(context, R.color.jarvis_light_bg)
        }

    fun applyTheme(activity: Activity) {
        val prefs = try { JarvisApp.instance.preferences } catch (_: Exception) { null }
        val themeKey = resolveThemeKey(activity, prefs?.appTheme ?: "sunset")

        val bgColor = getThemeBgColor(activity, themeKey, prefs?.customThemeColor)
        val (themeRes, isLightStatusBar) = when (themeKey) {
            "dark" -> R.style.Theme_JarvisAssistant_Dark to false
            "amoled" -> R.style.Theme_JarvisAssistant_Amoled to false
            "red" -> R.style.Theme_JarvisAssistant_Red to false
            "sunset" -> R.style.Theme_JarvisAssistant_Sunset to true
            "custom" -> if (isLight(bgColor)) R.style.Theme_JarvisAssistant_CustomLight to true
                else R.style.Theme_JarvisAssistant_CustomDark to false
            else -> R.style.Theme_JarvisAssistant_Light to true
        }

        activity.setTheme(themeRes)
        activity.window.setBackgroundDrawable(ColorDrawable(bgColor))
        activity.window.decorView.setBackgroundColor(bgColor)
        activity.window.statusBarColor = bgColor
        activity.window.navigationBarColor = bgColor

        val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
        controller.isAppearanceLightStatusBars = isLightStatusBar
        controller.isAppearanceLightNavigationBars = isLightStatusBar

        try {
            activity.findViewById<View>(android.R.id.content)?.setBackgroundColor(bgColor)
        } catch (_: Exception) {}
        activity.window.decorView.post {
            try {
                activity.findViewById<View>(android.R.id.content)?.setBackgroundColor(bgColor)
            } catch (_: Exception) {}
        }
    }

    fun applyDynamicBackground(view: View) {
        val prefs = try { JarvisApp.instance.preferences } catch (_: Exception) { null }
        val themeKey = prefs?.appTheme ?: "sunset"
        view.setBackgroundColor(getThemeBgColor(view.context, themeKey, prefs?.customThemeColor))
    }
}
