package com.jarvis.assistant.vision

import com.jarvis.assistant.automation.accessibility.FinancialScreenPolicy
import com.jarvis.assistant.automation.grounding.ScreenContext

/** Bounded, read-only projection. No model calls, storage, clicks, or screenshot fallback. */
internal sealed interface PassiveScreenRead {
    data class Readable(val labels: List<String>) : PassiveScreenRead
    data class Unavailable(val reason: String) : PassiveScreenRead

    companion object {
        private val restrictedPackages = setOf("com.android.systemui", "com.android.permissioncontroller",
            "com.google.android.permissioncontroller", "com.android.packageinstaller",
            "com.google.android.packageinstaller", "com.android.settings")

        /**
         * Last check before returning or processing observed labels. This binds the read to
         * the service instance/window revision that produced it; it does not prove that
         * Android has delivered every pending window event.
         */
        fun isCurrent(
            screen: ScreenContext,
            activeConnectionToken: Long?,
            activeWindowRevision: Long,
            deviceLocked: Boolean,
            protectedWindowObserved: Boolean
        ): Boolean = !deviceLocked && !protectedWindowObserved &&
            screen.isFresh && screen.connectionToken > 0L &&
            screen.connectionToken == activeConnectionToken &&
            screen.windowRevision == activeWindowRevision

        fun fromScreen(screen: ScreenContext, ownPackage: String): PassiveScreenRead {
            val pkg = screen.foregroundPackage
            if (screen.isSecureWindow || pkg in restrictedPackages || FinancialScreenPolicy.isProtected(pkg)) {
                return Unavailable("This screen is protected or belongs to Android security controls.")
            }
            if (!screen.isFresh || pkg.isBlank()) return Unavailable("The active screen changed or could not be read. Try again.")
            if (pkg == ownPackage) return Unavailable("JARVIS is in the foreground. Open the target app and ask JARVIS to read it from there.")
            val labels = screen.elements.asSequence()
                .filter { it.isVisibleToUser && !it.isEditable && !it.isPassword && !it.isProtected && it.packageName == pkg }
                .flatMap { sequenceOf(it.text, it.contentDescription.orEmpty()) }
                .map { it.trim().take(180) }.filter { it.isNotBlank() }.distinct().take(24).toList()
            return if (labels.isEmpty()) Unavailable("No readable text was exposed. This does not mean the screen is blank.")
            else Readable(labels)
        }
    }
}
