package com.jarvis.assistant.ui.settings

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.data.model.GeminiConstants
import com.jarvis.assistant.databinding.FragmentSettingsBinding
import com.jarvis.assistant.ui.memory.MemoryActivity
import com.jarvis.assistant.ui.permission.PermissionActivity
import com.jarvis.assistant.ui.voice.VoiceEnrollmentActivity
import com.jarvis.assistant.security.SecurityGuardManager

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!
    private val preferences by lazy { JarvisApp.instance.preferences }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        com.jarvis.assistant.util.ThemeManager.applyDynamicBackground(binding.root)
        androidx.core.view.ViewCompat.setAccessibilityHeading(binding.tvSettingsTitle, true)

        loadUserData()
        setupClickListeners()
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            com.jarvis.assistant.util.ThemeManager.applyDynamicBackground(binding.root)
            loadUserData()
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _binding != null) {
            binding.root.visibility = View.VISIBLE
            com.jarvis.assistant.util.ThemeManager.applyDynamicBackground(binding.root)
            loadUserData()
        } else if (hidden && _binding != null) {
            binding.root.visibility = View.GONE
        }
    }

    private fun loadUserData() {
        binding.tvProfileName.text = preferences.configuredDisplayName ?: getString(R.string.settings_local_profile)
        binding.tvProfileSubtitle.setText(R.string.settings_local_profile_detail)

        // Owner Voice Profile Status
        val hasVoiceProfile = preferences.hasOwnerVoiceProfile()
        if (hasVoiceProfile) {
            binding.tvOwnerVoiceBadge.text = "ACTIVE"
            binding.tvOwnerVoiceBadge.setTextColor(Color.parseColor("#10B981"))
            binding.tvOwnerVoiceBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge_green)
            binding.tvOwnerVoiceSubtitle.setText(R.string.settings_profile_enrolled)

            binding.tvProfileVoiceStatus.text = "VOICE ENROLLED"
            binding.tvProfileVoiceStatus.setTextColor(Color.parseColor("#10B981"))
            binding.chipProfileVoiceStatus.setBackgroundResource(R.drawable.bg_jarvis_status_badge_green)
            binding.ivProfileVoiceBadgeIcon.setImageResource(R.drawable.ic_verified_badge)
            binding.ivProfileVoiceBadgeIcon.imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#10B981"))
        } else {
            binding.tvOwnerVoiceBadge.text = "SETUP"
            binding.tvOwnerVoiceBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_sapphire))
            binding.tvOwnerVoiceBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge)
            binding.tvOwnerVoiceSubtitle.text = "Not enrolled • Tap to record voice profile"

            binding.tvProfileVoiceStatus.text = "ENROLL VOICE"
            binding.tvProfileVoiceStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_sapphire))
            binding.chipProfileVoiceStatus.setBackgroundResource(R.drawable.bg_jarvis_status_badge)
            binding.ivProfileVoiceBadgeIcon.setImageResource(R.drawable.ic_settings_owner_voice)
            binding.ivProfileVoiceBadgeIcon.imageTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(requireContext(), R.color.accent_sapphire)
            )
        }

        // Language
        binding.tvCurrentLanguage.text = preferences.language

        // Persona & Voice
        val currentPersona = preferences.personality
        val currentVoice = preferences.voice
        binding.tvCurrentPersona.text = "$currentPersona • Voice: $currentVoice"
        binding.tvProfilePersonaChip.text = currentPersona.uppercase()

        // Silent Execution Mode
        binding.switchSilentMode.isChecked = preferences.isSilentExecutionMode

        // Model
        val modelDisplay = preferences.aiModel.removePrefix("models/")
        binding.tvCurrentModel.text = "$modelDisplay • Live WebSocket"

        // Theme
        binding.tvCurrentTheme.text = when (preferences.appTheme) {
            "system" -> getString(R.string.phase2_theme_system)
            "dark" -> getString(R.string.phase2_theme_dark)
            "amoled" -> getString(R.string.phase2_theme_amoled)
            "red" -> "Red Theme"
            "sunset" -> "Sunset Theme"
            "custom" -> getString(R.string.phase2_theme_custom_format, preferences.customThemeColor)
            else -> getString(R.string.phase2_theme_light)
        }

        // Assistant avatar
        binding.tvCurrentAvatar.text = avatarLabel(preferences.assistantAvatar)
    }

    private fun avatarLabel(key: String) = when (key) {
        "orb" -> "Orb (Classic)"
        "ghost" -> "Ghost (Legacy)"
        else -> "Orb (Classic)"
    }

    private fun showAvatarPicker() {
        val keys = arrayOf("orb", "ghost")
        val labels = keys.map { avatarLabel(it) }.toTypedArray()
        val checked = keys.indexOf(preferences.assistantAvatar).coerceAtLeast(0)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Assistant Avatar")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                preferences.assistantAvatar = keys[which]
                binding.tvCurrentAvatar.text = labels[which]
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setupClickListeners() {
        childFragmentManager.setFragmentResultListener(
            SetupGuideBottomSheet.RESULT_KEY, viewLifecycleOwner
        ) { _, result ->
            when (result.getString(SetupGuideBottomSheet.DESTINATION)) {
                SetupGuideBottomSheet.APPEARANCE -> binding.rowAppTheme.performClick()
                SetupGuideBottomSheet.LANGUAGE -> binding.rowLanguage.performClick()
                SetupGuideBottomSheet.VOICE -> binding.rowOwnerVoice.performClick()
                SetupGuideBottomSheet.PROVIDER -> binding.rowApiConnection.performClick()
                SetupGuideBottomSheet.PRIVACY -> binding.rowPrivacyPolicy.performClick()
                SetupGuideBottomSheet.PERMISSIONS -> binding.rowPermissions.performClick()
            }
        }
        binding.btnSetupGuide.setOnClickListener {
            if (!childFragmentManager.isStateSaved &&
                childFragmentManager.findFragmentByTag(SetupGuideBottomSheet.TAG) == null
            ) {
                SetupGuideBottomSheet().showNow(childFragmentManager, SetupGuideBottomSheet.TAG)
            }
        }

        // Profile Card -> Change Name
        binding.cardProfile.setOnClickListener {
            showEditNameDialog()
        }

        // Voice Status Chip on Profile Card -> Opens Voice Enrollment
        binding.chipProfileVoiceStatus.setOnClickListener {
            startActivity(Intent(requireContext(), VoiceEnrollmentActivity::class.java))
        }

        // Section 1: AI & Voice Intelligence
        binding.rowOwnerVoice.setOnClickListener {
            startActivity(Intent(requireContext(), VoiceEnrollmentActivity::class.java))
        }

        binding.rowLanguage.setOnClickListener {
            showLanguageDialog()
        }

        binding.rowPersonaVoice.setOnClickListener {
            startActivity(Intent(requireContext(), PersonaActivity::class.java))
        }

        binding.switchSilentMode.setOnCheckedChangeListener { _, isChecked ->
            preferences.isSilentExecutionMode = isChecked
            val msg = if (isChecked) "Silent Execution Mode Enabled" else "Silent Execution Mode Disabled"
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }

        // Section 2: System & Intelligence Data
        binding.rowApiConnection.setOnClickListener {
            startActivity(Intent(requireContext(), ApiConnectionActivity::class.java))
        }

        binding.rowMemory.setOnClickListener {
            startActivity(Intent(requireContext(), MemoryActivity::class.java))
        }

        binding.rowPermissions.setOnClickListener {
            startActivity(Intent(requireContext(), PermissionActivity::class.java))
        }

        binding.rowOverlayAvatars.setOnClickListener {
            startActivity(Intent(requireContext(), OverlayAvatarActivity::class.java))
        }

        binding.rowApplications.setOnClickListener {
            startActivity(Intent(requireContext(), HandsFreeActivity::class.java))
        }

        // Section 3: Appearance & Security
        binding.rowAppTheme.setOnClickListener {
            ThemeSelectionBottomSheet.newInstance().show(childFragmentManager, ThemeSelectionBottomSheet.TAG)
        }

        binding.rowAssistantAvatar.setOnClickListener { showAvatarPicker() }

        binding.rowPrivacyPolicy.setOnClickListener {
            startActivity(Intent(requireContext(), PrivacyShieldActivity::class.java))
        }

        binding.rowSecurityPin.setOnClickListener { showSecurityPinDialog() }

        binding.rowAppIdentity.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("JARVIS App Identity")
                .setMessage(com.jarvis.assistant.security.AppIdentityVerifier.report(requireContext()))
                .setPositiveButton("Close", null)
                .setNeutralButton("Audio Diagnostics") { _, _ ->
                    showVoiceDiagnosticsDialog()
                }
                .show()
        }

        binding.rowAppIdentity.setOnLongClickListener {
            showVoiceDiagnosticsDialog()
            true
        }

        // Social Media Community Buttons
        binding.btnSocialTelegram.setOnClickListener {
            openUrl("https://t.me/+sYana61LvHdmZmE1")
        }

        binding.btnSocialInstagram.setOnClickListener {
            openUrl("https://www.instagram.com/techgptx.ai")
        }

        binding.btnSocialYoutube.setOnClickListener {
            openUrl("https://youtube.com/@TechGptX")
        }

        binding.tvFooterCredit.setOnClickListener {
            openUrl("https://t.me/+sYana61LvHdmZmE1")
        }

        binding.tvFooterCredit.setOnLongClickListener {
            showVoiceDiagnosticsDialog()
            true
        }
    }

    private fun showSecurityPinDialog() {
        val context = requireContext()
        val isChanging = SecurityGuardManager.hasConfiguredSecurityPin(context)
        fun pinField(hintText: String) = EditText(context).apply {
            hint = hintText
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(android.text.InputFilter.LengthFilter(12))
        }
        val currentInput = if (isChanging) pinField("Current PIN") else null
        val pinInput = pinField("New 6–12 digit PIN")
        val confirmInput = pinField("Confirm new PIN")
        val fields = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            val side = (24 * resources.displayMetrics.density).toInt()
            setPadding(side, 0, side, 0)
            currentInput?.let { addView(it) }
            addView(pinInput)
            addView(confirmInput)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(if (isChanging) "Change Security PIN" else "Set Security PIN")
            .setMessage("Choose a private numeric PIN with 6–12 digits. Your current PIN is required to change it.")
            .setView(fields)
            .setPositiveButton("Save PIN") { _, _ ->
                val currentValid = !isChanging || SecurityGuardManager.verifySecurityPinForSettings(
                    currentInput?.text?.toString().orEmpty(), context
                )
                val pin = pinInput.text.toString()
                val confirmation = confirmInput.text.toString()
                when {
                    !currentValid -> Toast.makeText(context, "Current PIN is incorrect", Toast.LENGTH_LONG).show()
                    !pin.matches(Regex("\\d{6,12}")) -> Toast.makeText(context, "PIN must contain 6–12 digits", Toast.LENGTH_LONG).show()
                    pin != confirmation -> Toast.makeText(context, "PINs do not match", Toast.LENGTH_LONG).show()
                    SecurityGuardManager.configureSecurityPin(context, pin) -> Toast.makeText(context, "Security PIN saved securely", Toast.LENGTH_SHORT).show()
                    else -> Toast.makeText(context, "Could not save PIN securely. Try again.", Toast.LENGTH_LONG).show()
                }
                currentInput?.text?.clear()
                pinInput.text?.clear()
                confirmInput.text?.clear()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showVoiceDiagnosticsDialog() {
        val summary = com.jarvis.assistant.audio.VoiceFlightRecorder.getDiagnosticSummary(requireContext())
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Voice Engine Diagnostics")
            .setMessage(summary)
            .setPositiveButton("Close", null)
            .setNeutralButton("Clear Logs") { _, _ ->
                com.jarvis.assistant.audio.VoiceFlightRecorder.clearHistory()
                Toast.makeText(requireContext(), "Flight Recorder cleared", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun showLanguageDialog() {
        val languages = GeminiConstants.SUPPORTED_LANGUAGES.toTypedArray()
        val currentIndex = languages.indexOfFirst { it.equals(preferences.language, ignoreCase = true) }.let { if (it >= 0) it else 0 }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Select Conversation Language")
            .setSingleChoiceItems(languages, currentIndex) { dialog, which ->
                val chosen = languages[which]
                preferences.language = chosen
                binding.tvCurrentLanguage.text = chosen
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showWakeWordDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Wake Words & Sensitivity")
            .setMessage("• Wake Words: 'Jarvis', 'Hey Jarvis'\n• Acoustic Trigger: Double Clap detection\n• Standby Mode: Low-power local Vosk offline engine\n\nWhen standby listening is active, Jarvis awakens instantly upon hearing your voice.")
            .setPositiveButton("Got It", null)
            .show()
    }

    private fun showAppAutomationDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Autonomous App Automation")
            .setMessage("Jarvis is integrated with your device capabilities:\n\n• WhatsApp: Hands-free messaging & calls\n• YouTube: Search and playback automation\n• Phone Controls: Flashlight, Volume, Brightness, Bluetooth\n• Apps & Tools: Launch, search, and manage apps via voice")
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showEditNameDialog() {
        val input = EditText(requireContext()).apply {
            setText(preferences.configuredDisplayName.orEmpty())
            setHint(R.string.settings_profile_name)
            setSelection(text.length)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Operator Name")
            .setMessage("Enter the name Jarvis should use to address you:")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotBlank()) {
                    preferences.userName = newName
                    loadUserData()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(requireContext(), "Unable to open link", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
