package com.jarvis.assistant.ui.directives

import android.Manifest
import android.content.Intent
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.automation.mission.MissionEngine
import com.jarvis.assistant.automation.mission.MissionOverallStatus
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.data.model.VoiceConnection
import com.jarvis.assistant.data.model.VoicePresentationSnapshot
import com.jarvis.assistant.databinding.ActivityVoiceModeBinding
import com.jarvis.assistant.ui.orb.OrbPresentationLabels
import com.jarvis.assistant.ui.orb.OrbPresentationMapper
import com.jarvis.assistant.ui.orb.PlasmaVisualState
import com.jarvis.assistant.util.DirectivePowerPolicy
import com.jarvis.assistant.util.ThemeManager
import kotlinx.coroutines.launch

/** Presentation only: the existing service owns capture and session lifetime. */
class VoiceModeActivity : AppCompatActivity() {
    private lateinit var binding: ActivityVoiceModeBinding
    private val prefs get() = (application as JarvisApp).preferences
    private val localVisualPrefs get() = getSharedPreferences("jarvis_visual_settings", MODE_PRIVATE)
    private var existingOrb: VortexOrbView? = null
    private var transcriptExpanded = false
    private var localExplanation = 0
    private var starting = false
    private var lastKeepAwake: Boolean? = null
    private var lastStageAccent: VoiceStageAccent? = null
    private val powerManager by lazy { getSystemService(PowerManager::class.java) }

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (missingPermissions().isEmpty()) startVoice() else explain(R.string.plasma_permission)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        transcriptExpanded = savedInstanceState?.getBoolean("transcript") ?: false
        localExplanation = savedInstanceState?.getInt("explanation") ?: 0
        binding = ActivityVoiceModeBinding.inflate(layoutInflater)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bands = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bands.left, bands.top, bands.right, bands.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)
        ViewCompat.setAccessibilityHeading(binding.voiceStatus, true)
        binding.voiceOrb.enableRealtimeVoiceSurface()
        binding.voiceScroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val density = resources.displayMetrics.density
            val height = minOf(
                binding.voiceScroll.width * .84f,
                340f * density,
                binding.voiceScroll.height * .64f
            ).toInt()
            if (height > 0 && binding.voiceOrbFrame.layoutParams.height != height) {
                binding.voiceOrbFrame.layoutParams = binding.voiceOrbFrame.layoutParams.apply {
                    this.height = height
                }
            }
        }

        binding.backVoice.setOnClickListener { finish() }
        binding.voiceSettings.setOnClickListener { openVoiceOptions() }
        binding.voiceOrbFrame.setOnClickListener { view ->
            if (prefs.hapticFeedbackEnabled) view.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
            if (JarvisConversationService.isSessionOn.value) {
                JarvisConversationService.interruptPlayback()
            } else {
                startVoice()
            }
        }
        binding.voiceOrbFrame.setOnLongClickListener { view ->
            if (prefs.hapticFeedbackEnabled) view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            openVoiceOptions()
            true
        }
        binding.permissionSettings.setOnClickListener {
            startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                "package:$packageName".toUri()))
        }
        binding.startVoice.setOnClickListener { startVoice() }
        binding.muteVoice.setOnClickListener {
            prefs.isMicMuted = !prefs.isMicMuted
            JarvisConversationService.setMicMuted(prefs.isMicMuted)
            renderMuteLabel()
        }
        binding.interruptVoice.setOnClickListener { JarvisConversationService.interruptPlayback() }
        binding.endVoice.setOnClickListener {
            if (JarvisConversationService.isSessionOn.value) send(JarvisConversationService.ACTION_STOP_ALL)
        }
        binding.keyboardVoice.setOnClickListener { openKeyboard() }
        binding.toggleTranscript.setOnClickListener {
            transcriptExpanded = !transcriptExpanded
            renderTranscriptVisibility()
        }
        renderTranscriptVisibility()
        useExistingOrb(localVisualPrefs.getBoolean(EXISTING_ORB, false))

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { JarvisConversationService.voicePresentation.collect { renderVoice(it) } }
                launch {
                    MissionEngine.activeMission.collect { mission ->
                        val executing = mission?.status == MissionOverallStatus.EXECUTING
                        binding.missionStatus.isVisible = executing
                        binding.voiceOrb.setExecuting(executing)
                    }
                }
                launch {
                    JarvisConversationService.liveUserTranscript.collect {
                        binding.userTranscript.text = it.ifBlank { getString(R.string.plasma_transcript_empty) }
                    }
                }
                launch {
                    JarvisConversationService.liveAssistantResponse.collect { binding.assistantTranscript.text = it }
                }
                launch {
                    JarvisConversationService.liveError.collect {
                        renderVoice(JarvisConversationService.voicePresentation.value)
                    }
                }
            }
        }
    }

    private fun openVoiceOptions() {
        val hasExisting = existingOrb != null
        val entries = arrayOf(
            getString(R.string.phase2_voice_provider),
            getString(R.string.orb_realtime_settings_title),
            getString(R.string.plasma_style),
            getString(if (hasExisting) R.string.phase2_voice_native_orb else R.string.phase2_voice_existing_orb)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.plasma_settings)
            .setItems(entries) { _, index ->
                when (index) {
                    0 -> startActivity(Intent(this, com.jarvis.assistant.ui.settings.ApiConnectionActivity::class.java))
                    1 -> com.jarvis.assistant.ui.orb.OrbAppearanceDialog.show(this) { binding.voiceOrb.reloadRealtimeAppearance() }
                    2 -> startActivity(Intent(this, com.jarvis.assistant.ui.settings.AuraControlActivity::class.java))
                    3 -> {
                        localVisualPrefs.edit { putBoolean(EXISTING_ORB, !hasExisting) }
                        useExistingOrb(!hasExisting)
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun useExistingOrb(enabled: Boolean) {
        if (enabled) {
            if (existingOrb != null) return
            binding.voiceOrb.isVisible = false
            existingOrb = VortexOrbView(this).also { view ->
                view.setOnClickListener { binding.voiceOrbFrame.performClick() }
                view.setOnLongClickListener { binding.voiceOrbFrame.performLongClick() }
                binding.voiceOrbFrame.addView(view, FrameLayout.LayoutParams(-1, -1))
                lifecycle.addObserver(view)
                view.submit(JarvisConversationService.voicePresentation.value)
            }
        } else {
            removeExistingOrb()
            binding.voiceOrb.isVisible = true
            binding.voiceOrb.submit(JarvisConversationService.voicePresentation.value)
        }
    }

    private fun removeExistingOrb() {
        existingOrb?.let { view ->
            lifecycle.removeObserver(view)
            view.onDestroy(this)
            binding.voiceOrbFrame.removeView(view)
        }
        existingOrb = null
    }

    private fun openKeyboard() {
        val input = android.widget.EditText(this).apply {
            hint = getString(R.string.neural_keyboard)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 5
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.neural_keyboard).setView(input)
            .setPositiveButton(R.string.neural_send) { _, _ ->
                val text = input.text.toString().trim()
                if (text.isNotEmpty() && JarvisConversationService.voicePresentation.value.connection == VoiceConnection.LIVE) {
                    JarvisConversationService.sendTextMessage(text)
                }
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun explain(resource: Int) {
        starting = false
        localExplanation = resource
        renderVoice(JarvisConversationService.voicePresentation.value)
    }

    private fun renderVoice(facts: VoicePresentationSnapshot) {
        val presentation = OrbPresentationMapper.map(facts, SystemClock.elapsedRealtime())
        if (facts.active) {
            starting = false
            localExplanation = 0
        }
        val stopped = !facts.active && presentation.state == PlasmaVisualState.IDLE &&
            localExplanation == 0 && JarvisConversationService.liveError.value == null
        val label = when {
            starting -> getString(R.string.phase2_voice_starting)
            stopped -> getString(R.string.plasma_idle)
            !facts.active && localExplanation != 0 -> getString(R.string.plasma_error)
            else -> OrbPresentationLabels.status(this, facts)
        }
        val reason = when {
            starting -> ""
            localExplanation != 0 -> getString(localExplanation)
            stopped -> getString(R.string.phase2_voice_idle_hint)
            else -> JarvisConversationService.liveError.value?.message ?: presentation.reason.orEmpty()
        }
        val orbFacts = if (!starting && (localExplanation != 0 || JarvisConversationService.liveError.value != null))
            facts.copy(errorReason = reason.ifBlank { label }) else facts
        renderStageAccent(voiceStageAccent(
            if (orbFacts.errorReason != null) PlasmaVisualState.ERROR else presentation.state,
            starting
        ))
        binding.voiceOrb.submit(orbFacts)
        existingOrb?.submit(orbFacts)
        if (binding.voiceStatus.text.toString() != label) binding.voiceStatus.text = label
        if (binding.voiceReason.text.toString() != reason) binding.voiceReason.text = reason
        binding.voiceReason.isVisible = reason.isNotBlank()
        binding.permissionSettings.isVisible = localExplanation == R.string.plasma_permission
        binding.startVoice.isVisible = !facts.active
        binding.startVoice.isEnabled = !starting
        binding.voiceControls.isVisible = facts.active
        binding.keyboardVoice.isEnabled = facts.active && facts.connection == VoiceConnection.LIVE
        binding.interruptVoice.isEnabled = facts.active
        renderMuteLabel()
        val keepAwake = facts.active && DirectivePowerPolicy.backgroundAllowed(
            prefs.powerProfile, powerManager.isPowerSaveMode
        )
        if (lastKeepAwake != keepAwake) {
            lastKeepAwake = keepAwake
            if (keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun renderStageAccent(accent: VoiceStageAccent) {
        if (lastStageAccent == accent) return
        lastStageAccent = accent
        val colorAttribute = when (accent) {
            VoiceStageAccent.OFF -> 0
            VoiceStageAccent.MICROPHONE -> R.attr.themeAccent
            VoiceStageAccent.ASSISTANT -> R.attr.themeTextPrimary
            VoiceStageAccent.WORKING -> R.attr.themeTextSecondary
            VoiceStageAccent.PROBLEM -> com.google.android.material.R.attr.colorError
        }
        val indicator = binding.voiceStageAccent
        indicator.visibility = if (colorAttribute != 0) View.VISIBLE else View.INVISIBLE
        if (colorAttribute != 0) {
            indicator.backgroundTintList = ColorStateList.valueOf(MaterialColors.getColor(indicator, colorAttribute))
        }
    }

    private fun renderMuteLabel() {
        val label = getString(if (prefs.isMicMuted) R.string.plasma_unmute else R.string.plasma_mute)
        if (binding.muteVoice.text.toString() != label) binding.muteVoice.text = label
    }

    private fun renderTranscriptVisibility() {
        binding.transcriptPanel.isVisible = transcriptExpanded
        binding.toggleTranscript.setText(
            if (transcriptExpanded) R.string.plasma_hide_transcript else R.string.plasma_show_transcript
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("explanation", localExplanation)
        outState.putBoolean("transcript", transcriptExpanded)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        removeExistingOrb()
        super.onDestroy()
    }

    private fun missingPermissions() = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }

    private fun startVoice() {
        if (starting || JarvisConversationService.isSessionOn.value) return
        // Opening or rotating this activity never reaches this method; only explicit actions do.
        if ((prefs.getNextActiveKey("gemini") ?: prefs.apiKey).isBlank()) {
            explain(R.string.plasma_key_required)
            return
        }
        val missing = missingPermissions()
        if (missing.isNotEmpty()) {
            permissions.launch(missing.toTypedArray())
            return
        }
        starting = true
        localExplanation = 0
        renderVoice(JarvisConversationService.voicePresentation.value)
        try {
            send(JarvisConversationService.ACTION_START_CONVERSATION)
            lifecycleScope.launch {
                kotlinx.coroutines.delay(8_000)
                if (starting) explain(R.string.plasma_start_failed)
            }
        } catch (_: Exception) {
            explain(R.string.plasma_start_failed)
        }
    }

    private fun send(action: String) {
        ContextCompat.startForegroundService(this, Intent(this, JarvisConversationService::class.java).setAction(action))
    }

    private companion object {
        const val EXISTING_ORB = "voice_use_existing_orb"
    }
}
