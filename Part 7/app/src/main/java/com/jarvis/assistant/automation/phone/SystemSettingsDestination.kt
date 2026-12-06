package com.jarvis.assistant.automation.phone

import android.provider.Settings
import java.util.Locale

/** Only navigate to an official Android screen; never toggle a setting. */
internal enum class SystemSettingsDestination(val action: String, val displayName: String) {
    WIFI(Settings.ACTION_WIFI_SETTINGS, "Wi-Fi"),
    BLUETOOTH(Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth");

    companion object {
        private val verbFirst = Regex("^(?:open|launch|kholo|खोलो) (.+)$")
        private val verbLast = Regex("^(.+?) (?:kholo|open karo|खोलो|खोल दो|दिखाओ)$")

        fun commandTarget(command: String): String? {
            val clean = command.trim().trimEnd('.', '!', '?', '।').lowercase(Locale.ROOT)
            val target = (verbFirst.matchEntire(clean) ?: verbLast.matchEntire(clean))
                ?.groupValues?.get(1) ?: return null
            return target.takeIf { fromTarget(it) != null }
        }

        fun fromTarget(target: String): SystemSettingsDestination? = when (target.trim().lowercase(Locale.ROOT)) {
            "wifi settings", "wi-fi settings", "wi fi settings", "वाई-फाई सेटिंग्स", "वाईफाई सेटिंग्स" -> WIFI
            "bluetooth settings", "blue tooth settings", "ब्लूटूथ सेटिंग्स" -> BLUETOOTH
            else -> null
        }
    }
}
