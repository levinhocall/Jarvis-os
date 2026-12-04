package com.jarvis.assistant.ui.controls

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.StatFs
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.audio.MicrophoneOwnership
import com.jarvis.assistant.automation.accessibility.AccessibilityHealthModel
import com.jarvis.assistant.automation.accessibility.JarvisAccessibilityService
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.databinding.FragmentControlsBinding
import com.jarvis.assistant.ui.home.MainActivity
import com.jarvis.assistant.ui.permission.PermissionActivity
import com.jarvis.assistant.util.VisualMotionSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine

class ControlsFragment : Fragment() {
    private var binding: FragmentControlsBinding? = null
    private val app get() = requireActivity().application as JarvisApp
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) toggleTorch() else context?.let { notice(it.getString(R.string.controls_camera_permission)) }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View =
        FragmentControlsBinding.inflate(inflater, container, false).also { binding = it }.root

    override fun onViewCreated(view: View, state: Bundle?) {
        val b = binding ?: return
        listOf(
            b.tvControlsTitle, b.tvControlsStatusTitle, b.tvControlsDeviceTitle,
            b.tvControlsAssistantTitle, b.tvControlsWorkspacesTitle, b.tvControlsAppearanceTitle
        ).forEach { ViewCompat.setAccessibilityHeading(it, true) }
        val checking = getString(R.string.controls_checking)
        b.tvControlVoice.text = getString(R.string.controls_status_voice, checking)
        b.tvControlMic.text = getString(R.string.controls_status_mic, checking)
        b.tvControlAccessibility.text = getString(R.string.controls_status_accessibility, checking)
        b.btnControlsBack.setOnClickListener { (activity as? MainActivity)?.selectTab(MainActivity.TAB_HOME) }
        b.btnRefreshControls.setOnClickListener { refreshSystemStatus() }
        b.btnControlTorch.setOnClickListener {
            if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) toggleTorch()
            else cameraPermission.launch(Manifest.permission.CAMERA)
        }
        b.btnControlNetwork.setOnClickListener { openSettings(if(Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS) }
        b.btnControlBluetooth.setOnClickListener { openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) }
        b.btnControlSound.setOnClickListener { openSettings(Settings.ACTION_SOUND_SETTINGS) }
        b.btnControlDisplay.setOnClickListener { openSettings(Settings.ACTION_DISPLAY_SETTINGS) }
        b.btnControlWake.setOnClickListener { startActivity(Intent(requireContext(), com.jarvis.assistant.ui.directives.WakeWordActivity::class.java)) }
        b.btnControlAccess.setOnClickListener { openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        b.btnControlPermissions.setOnClickListener { startActivity(Intent(requireContext(), PermissionActivity::class.java)) }
        b.btnControlScreen.setOnClickListener { (activity as? MainActivity)?.toggleScreenShare() }
        b.btnControlCoding.setOnClickListener { (activity as? MainActivity)?.selectTab(MainActivity.TAB_CODING) }
        b.btnControlAllTools.setOnClickListener { startActivity(Intent(requireContext(), com.jarvis.assistant.ui.home.FeatureHubActivity::class.java)) }
        b.switchReducedMotion.isChecked = VisualMotionSettings.preference(requireContext())
        b.switchReducedMotion.setOnCheckedChangeListener { _, enabled -> VisualMotionSettings.setPreference(requireContext(), enabled) }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(
                        JarvisConversationService.isSessionOn,
                        JarvisConversationService.connectionStatus
                    ) { running, status ->
                        when {
                            !running -> getString(R.string.controls_voice_idle)
                            status.equals("ready", ignoreCase = true) ->
                                getString(R.string.controls_voice_connecting)
                            else -> status.lowercase().replace('_', ' ')
                        }
                    }.collect { label ->
                        binding?.tvControlVoice?.text = getString(R.string.controls_status_voice, label)
                    }
                }
                launch {
                    MicrophoneOwnership.owner.collect { owner ->
                        val state = owner?.name?.lowercase()?.replace('_', ' ') ?: getString(R.string.controls_mic_idle)
                        binding?.tvControlMic?.text = getString(R.string.controls_status_mic, state)
                    }
                }
                launch { AccessibilityHealthModel.state.collect { renderAccessibility() } }
                launch { app.memoryRepository.getAllMemoriesFlow().catch { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    com.jarvis.assistant.core.diagnostics.StorageHealth.record(error)
                    binding?.tvControlMemory?.setText(R.string.controls_memory_read_error)
                }.collect { memories ->
                    binding?.tvControlMemory?.text = getString(
                        R.string.controls_status_memory,
                        resources.getQuantityString(R.plurals.controls_memory_count, memories.size, memories.size))
                } }
            }
        }
    }

    override fun onResume() { super.onResume(); refreshSystemStatus() }
    override fun onHiddenChanged(hidden: Boolean) { super.onHiddenChanged(hidden); if(!hidden && binding != null) refreshSystemStatus() }

    private fun refreshSystemStatus() {
        val context = context ?: return
        AccessibilityHealthModel.refreshFromSystem(context)
        renderAccessibility()
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val battery = context.getSystemService(BatteryManager::class.java)
            val level = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
            val free = runCatching { StatFs(context.filesDir.path).availableBytes }.getOrNull()
            val batteryText = level?.let { context.getString(R.string.controls_battery_percent, it) }
                ?: context.getString(R.string.controls_battery_unknown)
            val storageText = free?.let {
                context.getString(R.string.controls_storage_free, android.text.format.Formatter.formatFileSize(context, it))
            } ?: context.getString(R.string.controls_storage_unknown)
            val status = context.getString(R.string.controls_status_device, batteryText, storageText)
            withContext(Dispatchers.Main) { binding?.tvControlDevice?.text = status }
        }
    }

    private fun renderAccessibility() {
        val context = context ?: return
        val connected = JarvisAccessibilityService.isRunning() && AccessibilityHealthModel.isOperational()
        val state = when {
            connected -> R.string.controls_access_connected
            AccessibilityHealthModel.isServiceEnabledInSettings(context) -> R.string.controls_access_waiting
            else -> R.string.controls_access_off
        }
        binding?.tvControlAccessibility?.text = context.getString(R.string.controls_status_accessibility, context.getString(state))
    }

    private fun toggleTorch() {
        val manager = app.phoneControlManager
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { manager.setFlashlight(!manager.isTorchOn) }
            notice(result)
        }
    }
    private fun openSettings(action: String) {
        try { startActivity(Intent(action)) } catch (_: Exception) { context?.let { notice(it.getString(R.string.controls_settings_unavailable)) } }
    }
    private fun notice(message: String) { context?.let { Toast.makeText(it, message, Toast.LENGTH_LONG).show() } }
    override fun onDestroyView() { binding = null; super.onDestroyView() }
}
