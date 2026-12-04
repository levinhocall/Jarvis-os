package com.jarvis.assistant.ui.orb

import com.jarvis.assistant.JarvisApp
import org.json.JSONObject

internal enum class RealtimeOrbPreset { OBSIDIAN, QUANTUM, ETHEREAL, AURORA, ARC, MINIMAL, CUSTOM }
internal enum class RealtimeOrbQuality { AUTO, LOW, BALANCED, HIGH, ULTRA }

internal data class RealtimeOrbConfiguration(
    val preset: RealtimeOrbPreset = RealtimeOrbPreset.QUANTUM,
    val quality: RealtimeOrbQuality = RealtimeOrbQuality.AUTO,
    val density: Float = .72f,
    val size: Float = 1f,
    val motionSpeed: Float = 1f,
    val motionIntensity: Float = .78f,
    val glow: Float = .65f,
    val responsiveness: Float = 1f,
    val customColor: Int = 0xFF5B9CFF.toInt()
) {
    fun withPreset(next: RealtimeOrbPreset): RealtimeOrbConfiguration = when (next) {
        RealtimeOrbPreset.OBSIDIAN -> copy(preset = next, density = .44f, size = .94f,
            motionSpeed = .75f, motionIntensity = .45f, glow = .25f, responsiveness = .82f)
        RealtimeOrbPreset.QUANTUM -> copy(preset = next, density = .72f, size = 1f,
            motionSpeed = 1f, motionIntensity = .78f, glow = .65f, responsiveness = 1f)
        RealtimeOrbPreset.ETHEREAL -> copy(preset = next, density = .58f, size = 1f,
            motionSpeed = .67f, motionIntensity = .55f, glow = .78f, responsiveness = .76f)
        RealtimeOrbPreset.AURORA -> copy(preset = next, density = .67f, size = 1.04f,
            motionSpeed = .85f, motionIntensity = .68f, glow = .56f, responsiveness = .88f)
        RealtimeOrbPreset.ARC -> copy(preset = next, density = .80f, size = 1.08f,
            motionSpeed = 1.12f, motionIntensity = .86f, glow = .75f, responsiveness = 1f)
        RealtimeOrbPreset.MINIMAL -> copy(preset = next, density = .14f, size = .86f,
            motionSpeed = .55f, motionIntensity = .24f, glow = .18f, responsiveness = .64f)
        RealtimeOrbPreset.CUSTOM -> copy(preset = next)
    }
}

/** Realtime values are namespaced so existing renderer settings survive a write. */
internal object RealtimeOrbPreferences {
    private const val PREFIX = "realtime_orb_"

    fun read(): RealtimeOrbConfiguration = decode(JarvisApp.instance.preferences.orbEyeOptions)

    fun save(config: RealtimeOrbConfiguration) {
        val prefs = JarvisApp.instance.preferences
        prefs.orbEyeOptions = encode(prefs.orbEyeOptions, config)
    }

    internal fun decode(raw: String): RealtimeOrbConfiguration {
        val json = parse(raw)
        val defaults = RealtimeOrbConfiguration()
        val preset = RealtimeOrbPreset.entries.firstOrNull { it.name == json.optString(key("preset")) }
            ?: when (json.optString("neuralPalette")) {
                "emerald" -> RealtimeOrbPreset.AURORA
                "violet" -> RealtimeOrbPreset.QUANTUM
                else -> defaults.preset
            }
        val selected = defaults.withPreset(preset)
        val quality = RealtimeOrbQuality.entries.firstOrNull { it.name == json.optString(key("quality")) }
            ?: selected.quality
        return selected.copy(
            quality = quality,
            density = number(json, "density", "density", selected.density, 0f, 1f),
            size = number(json, "size", "size", selected.size, .7f, 1.15f),
            motionSpeed = number(json, "speed", "speed", selected.motionSpeed, .4f, 1.6f),
            motionIntensity = number(json, "intensity", "movement", selected.motionIntensity, 0f, 1f),
            glow = number(json, "glow", "glow", selected.glow, 0f, 1f),
            responsiveness = number(json, "response", "responsiveness", selected.responsiveness, 0f, 1f),
            customColor = opaque(json.optInt(key("color"), selected.customColor))
        )
    }

    internal fun encode(raw: String, config: RealtimeOrbConfiguration): String = parse(raw).apply {
        val defaults = RealtimeOrbConfiguration().withPreset(config.preset)
        put(key("preset"), config.preset.name)
        put(key("quality"), config.quality.name)
        put(key("density"), bounded(config.density, defaults.density, 0f, 1f).toDouble())
        put(key("size"), bounded(config.size, defaults.size, .7f, 1.15f).toDouble())
        put(key("speed"), bounded(config.motionSpeed, defaults.motionSpeed, .4f, 1.6f).toDouble())
        put(key("intensity"), bounded(config.motionIntensity, defaults.motionIntensity, 0f, 1f).toDouble())
        put(key("glow"), bounded(config.glow, defaults.glow, 0f, 1f).toDouble())
        put(key("response"), bounded(config.responsiveness, defaults.responsiveness, 0f, 1f).toDouble())
        put(key("color"), opaque(config.customColor))
    }.toString()

    private fun parse(raw: String): JSONObject = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
    private fun key(suffix: String): String = PREFIX + suffix
    private fun opaque(color: Int): Int = color or 0xFF000000.toInt()

    private fun number(
        json: JSONObject, name: String, legacyName: String, fallback: Float, low: Float, high: Float
    ): Float = bounded(json.optDouble(key(name), json.optDouble(legacyName, fallback.toDouble())).toFloat(),
        fallback, low, high)

    private fun bounded(value: Float, fallback: Float, low: Float, high: Float): Float =
        if (value.isFinite()) value.coerceIn(low, high) else fallback
}
