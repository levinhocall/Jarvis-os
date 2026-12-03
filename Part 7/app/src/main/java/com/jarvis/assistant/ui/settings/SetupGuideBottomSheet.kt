package com.jarvis.assistant.ui.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.jarvis.assistant.databinding.BottomSheetSetupGuideBinding

/** Optional setup only. None of these screens is required to dismiss this guide. */
class SetupGuideBottomSheet : BottomSheetDialogFragment() {
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = BottomSheetSetupGuideBinding.inflate(inflater, container, false).apply {
        ViewCompat.setAccessibilityHeading(setupTitle, true)
        setupAppearance.setOnClickListener { choose(APPEARANCE) }
        setupLanguage.setOnClickListener { choose(LANGUAGE) }
        setupVoice.setOnClickListener { choose(VOICE) }
        setupProvider.setOnClickListener { choose(PROVIDER) }
        setupPrivacy.setOnClickListener { choose(PRIVACY) }
        setupPermissions.setOnClickListener { choose(PERMISSIONS) }
        setupDone.setOnClickListener { dismiss() }
    }.root

    private fun choose(destination: String) {
        val manager = parentFragmentManager
        if (manager.isStateSaved) return
        // Remove this sheet first, then let Settings open the chosen real surface.
        dismiss()
        manager.setFragmentResult(RESULT_KEY, bundleOf(DESTINATION to destination))
    }

    companion object {
        const val TAG = "setup-guide"
        const val RESULT_KEY = "jarvis-setup-route"
        const val DESTINATION = "destination"
        const val APPEARANCE = "appearance"
        const val LANGUAGE = "language"
        const val VOICE = "voice"
        const val PROVIDER = "provider"
        const val PRIVACY = "privacy"
        const val PERMISSIONS = "permissions"
    }
}
