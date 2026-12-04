package com.jarvis.assistant.vision

import android.content.Context
import android.app.KeyguardManager
import com.jarvis.assistant.automation.accessibility.JarvisAccessibilityService
import com.jarvis.assistant.automation.grounding.ScreenGroundingEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class TacticalScanResult(
    val success: Boolean,
    val summary: String,
    val detectedProduct: String? = null,
    val detectedPrice: String? = null,
    val detectedRating: String? = null,
    val platform: String = "App"
)

object TacticalScannerManager {
    suspend fun scanCurrentScreen(context: Context): TacticalScanResult = withContext(Dispatchers.Default) {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        if (keyguard == null || keyguard.isDeviceLocked || keyguard.isKeyguardLocked) {
            return@withContext TacticalScanResult(false, "Unlock the device before reading the screen.")
        }
        val a11y = JarvisAccessibilityService.instance
            ?: return@withContext TacticalScanResult(false, "Accessibility is off. Enable it in Android settings to read a supported screen.")
        val screen = ScreenGroundingEngine.captureScreen(a11y, forReadOnly = true)
        val verdict = PassiveScreenRead.fromScreen(screen, context.packageName)
        val allTexts = when (verdict) {
            is PassiveScreenRead.Readable -> verdict.labels
            is PassiveScreenRead.Unavailable -> return@withContext TacticalScanResult(false, verdict.reason)
        }
        val pkgName = screen.foregroundPackage.lowercase(Locale.ROOT)
        val platform = when {
            pkgName.contains("flipkart") -> "Flipkart"
            pkgName.contains("amazon") -> "Amazon"
            pkgName.contains("chrome") || pkgName.contains("browser") -> "Web"
            pkgName.contains("whatsapp") -> "WhatsApp"
            pkgName.contains("youtube") -> "YouTube"
            else -> "Screen"
        }

        // Regex patterns
        val priceRegex = Regex("(?:₹|rs\\.?|inr)\\s*([\\d,]+)", RegexOption.IGNORE_CASE)
        val ratingRegex = Regex("([1-5]\\.\\d)\\s*(?:★|stars?|out of 5)?", RegexOption.IGNORE_CASE)

        var detectedPrice: String? = null
        var detectedRating: String? = null
        val candidateTitles = mutableListOf<String>()

        for (text in allTexts) {
            val trimmed = text.trim()
            if (trimmed.length in 8..80 && !trimmed.contains("₹") && !trimmed.startsWith("http")) {
                candidateTitles.add(trimmed)
            }
            if (detectedPrice == null) {
                val match = priceRegex.find(trimmed)
                if (match != null) {
                    detectedPrice = "₹" + match.groupValues[1]
                }
            }
            if (detectedRating == null) {
                val match = ratingRegex.find(trimmed)
                if (match != null) {
                    detectedRating = match.groupValues[1] + "★"
                }
            }
        }

        val detectedProduct = candidateTitles.firstOrNull() ?: "Item on $platform"

        val facts = if (detectedPrice != null) {
            val ratingText = detectedRating?.let { " (rating $it)" }.orEmpty()
            "Visible on $platform: $detectedProduct at $detectedPrice$ratingText."
        } else {
            "Visible on $platform: ${allTexts.take(4).joinToString(", ")}."
        }
        val suffix = if (screen.traversalTruncated) " Only part of the screen was read." else ""
        TacticalScanResult(
            success = true, summary = facts + suffix, detectedProduct = detectedProduct,
            detectedPrice = detectedPrice, detectedRating = detectedRating, platform = platform
        )
    }
}
