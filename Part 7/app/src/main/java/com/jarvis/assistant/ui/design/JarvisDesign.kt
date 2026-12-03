package com.jarvis.assistant.ui.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.R

/** Shared spacing, hit areas and timings, usable by future Compose surfaces. */
object JarvisDesign {
    val compactGap = 8.dp
    val contentGap = 16.dp
    val sectionGap = 24.dp
    val minimumTouchArea = 48.dp
    val controlRadius = 20.dp
    const val MICRO_MOTION_MS = 140
    const val STANDARD_MOTION_MS = 220
}

/**
 * Bridges the same resource colors used by View themes. Call with the stored
 * appearance key; use [MaterialTheme] tokens in modern standalone Compose surfaces.
 * Legacy/custom themes use system Compose colors until those surfaces migrate.
 */
@Composable
fun JarvisDesignTheme(appearanceKey: String, content: @Composable () -> Unit) {
    val appearance = when (appearanceKey) {
        "amoled", "dark", "light" -> appearanceKey
        else -> if (isSystemInDarkTheme()) "dark" else "light"
    }
    MaterialTheme(colorScheme = jarvisColorScheme(appearance), content = content)
}

@Composable
private fun jarvisColorScheme(appearance: String): ColorScheme {
    val background = colorResource(when (appearance) {
        "amoled" -> R.color.jarvis_amoled_bg
        "dark" -> R.color.jarvis_dark_bg
        else -> R.color.jarvis_light_bg
    })
    val surface = colorResource(when (appearance) {
        "amoled" -> R.color.jarvis_amoled_surface
        "dark" -> R.color.jarvis_dark_surface
        else -> R.color.jarvis_light_surface
    })
    val primary = colorResource(when (appearance) {
        "amoled" -> R.color.jarvis_amoled_accent
        "dark" -> R.color.jarvis_dark_accent
        else -> R.color.jarvis_light_accent
    })
    val onPrimary = colorResource(when (appearance) {
        "amoled" -> R.color.jarvis_amoled_on_accent
        "dark" -> R.color.jarvis_dark_on_accent
        else -> R.color.jarvis_light_on_accent
    })
    val text = colorResource(when (appearance) {
        "amoled" -> R.color.jarvis_amoled_primary_text
        "dark" -> R.color.jarvis_dark_primary_text
        else -> R.color.jarvis_light_primary_text
    })
    val muted = colorResource(when (appearance) {
        "amoled" -> R.color.jarvis_amoled_muted
        "dark" -> R.color.jarvis_dark_muted
        else -> R.color.jarvis_light_muted
    })
    val outline = colorResource(when (appearance) {
        "amoled" -> R.color.jarvis_amoled_border
        "dark" -> R.color.jarvis_dark_border
        else -> R.color.jarvis_light_border
    })
    return (if (appearance == "light") lightColorScheme() else darkColorScheme()).copy(
        primary = primary,
        onPrimary = onPrimary,
        background = background,
        onBackground = text,
        surface = surface,
        onSurface = text,
        onSurfaceVariant = muted,
        outlineVariant = outline,
    )
}
