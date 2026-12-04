package com.jarvis.assistant.ui.permission

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.LinearLayout
import android.widget.Toast
import android.view.Gravity
import android.view.ViewGroup
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.jarvis.assistant.R
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.jarvis.assistant.automation.accessibility.AccessibilityHealthModel
import com.jarvis.assistant.automation.accessibility.AccessibilityState
import com.jarvis.assistant.databinding.ActivityPermissionBinding
import com.jarvis.assistant.util.PermissionHelper
import com.jarvis.assistant.util.ThemeManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class PermissionActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPermissionBinding

    private val micLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { updatePermissionStates() }

    private val locationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { updatePermissionStates() }

    private val notificationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { updatePermissionStates() }

    private val contactsLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { updatePermissionStates() }
    private val callLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { updatePermissionStates() }
    private val cameraLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { updatePermissionStates() }
    private val bluetoothLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { updatePermissionStates() }
    private val extraStatus = mutableMapOf<String, TextView>()
    private val extraButtons = mutableMapOf<String, Button>()
    private val extraTitles = mutableMapOf<String, String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityPermissionBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemeManager.applyDynamicBackground(binding.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            windowInsets
        }
        ViewCompat.requestApplyInsets(binding.root)
        ViewCompat.setAccessibilityHeading(binding.permissionHeading, true)

        binding.btnBack.setOnClickListener {
            finish()
        }
        addExtraPermissionCards()

        binding.btnGrantMic.setOnClickListener {
            if (!PermissionHelper.hasRecordAudioPermission(this)) {
                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
            } else PermissionHelper.openAppSettings(this)
        }

        binding.btnGrantLocation.setOnClickListener {
            if (!PermissionHelper.hasLocationPermission(this)) {
                locationLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            } else PermissionHelper.openAppSettings(this)
        }

        binding.btnGrantNotification.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (!PermissionHelper.hasNotificationPermission(this)) {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else PermissionHelper.openAppSettings(this)
            } else {
                updatePermissionStates()
            }
        }

        binding.btnGrantOverlay.setOnClickListener {
            PermissionHelper.requestOverlayPermission(this)
        }

        binding.btnGrantAccessibility.setOnClickListener {
            if (AccessibilityHealthModel.isOperational()) {
                showAccessibilityDiagnosticDialog()
            } else {
                PermissionHelper.requestAccessibilityWithRestrictedGuidance(this)
            }
        }

        binding.cardAccessibilityPermission.setOnLongClickListener {
            showAccessibilityDiagnosticDialog()
            true
        }

        binding.btnGrantAll.setOnClickListener {
            showPermissionChoices()
        }

        binding.btnOpenSettings.setOnClickListener {
            PermissionHelper.openAppSettings(this)
        }

        observeAccessibilityHealth()
    }

    override fun onResume() {
        super.onResume()
        AccessibilityHealthModel.refreshFromSystem(this)
        updatePermissionStates()
        pollAccessibilityState()
    }

    private fun observeAccessibilityHealth() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                AccessibilityHealthModel.state.collect {
                    updatePermissionStates()
                }
            }
        }
    }

    private var accessibilityPollJob: kotlinx.coroutines.Job? = null

    override fun onStop() {
        accessibilityPollJob?.cancel()
        accessibilityPollJob = null
        super.onStop()
    }

    private fun pollAccessibilityState() {
        accessibilityPollJob?.cancel()
        accessibilityPollJob = lifecycleScope.launch {
            val intervals = listOf(150L, 350L, 800L, 1500L)
            for (interval in intervals) {
                delay(interval)
                AccessibilityHealthModel.refreshFromSystem(this@PermissionActivity)
                updatePermissionStates()
                if (AccessibilityHealthModel.isOperational()) break
            }
        }
    }

    private fun updatePermissionStates() {
        val hasMic = PermissionHelper.hasRecordAudioPermission(this)
        val hasLoc = PermissionHelper.hasLocationPermission(this)
        val hasNotif = PermissionHelper.hasNotificationPermission(this)
        val hasOverlay = PermissionHelper.hasOverlayPermission(this)
        val a11yState = AccessibilityHealthModel.state.value

        updateCardState(hasMic, binding.tvStatusMic, binding.btnGrantMic, R.string.phase2_permission_microphone_title)
        updateCardState(hasLoc, binding.tvStatusLocation, binding.btnGrantLocation, R.string.phase2_permission_location_title)
        updateCardState(hasNotif, binding.tvStatusNotification, binding.btnGrantNotification, R.string.phase2_permission_notifications_title)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            setStatus(binding.tvStatusNotification, R.string.phase2_permission_runtime_not_required)
            binding.btnGrantNotification.visibility = View.GONE
        }
        updateCardState(hasOverlay, binding.tvStatusOverlay, binding.btnGrantOverlay, R.string.phase2_permission_overlay_title)
        updateAccessibilityCardState(a11yState, binding.tvStatusAccessibility, binding.btnGrantAccessibility)
        updateExtraPermission("contacts", PermissionHelper.hasContactsPermission(this))
        updateExtraPermission("phone", hasPermission(Manifest.permission.CALL_PHONE))
        updateExtraPermission("camera", hasPermission(Manifest.permission.CAMERA))
        updateExtraPermission("bluetooth", Build.VERSION.SDK_INT < Build.VERSION_CODES.S || hasPermission(Manifest.permission.BLUETOOTH_CONNECT))
        updateExtraPermission("battery", PermissionHelper.hasBatteryOptimizationPermission(this))
        updateExtraPermission("brightness", PermissionHelper.hasWriteSettingsPermission(this))
        updateExtraPermission("assistant", android.service.voice.VoiceInteractionService.isActiveService(this,
            android.content.ComponentName(this, com.jarvis.assistant.assistant.JarvisVoiceInteractionService::class.java)))

        val isA11ySatisfied = a11yState == AccessibilityState.READY || a11yState == AccessibilityState.BUSY || a11yState == AccessibilityState.CONNECTED ||
                              a11yState == AccessibilityState.DEGRADED ||
                              a11yState == AccessibilityState.ENABLED_NOT_CONNECTED

        if (hasMic && hasLoc && hasNotif && isA11ySatisfied && AccessibilityHealthModel.isConnecting()) {
            binding.btnGrantAll.setText(R.string.phase2_permission_recheck_service)
            binding.btnGrantAll.setOnClickListener {
                AccessibilityHealthModel.refreshFromSystem(this@PermissionActivity)
                if (AccessibilityHealthModel.isOperational()) {
                    finish()
                } else {
                    pollAccessibilityState()
                    PermissionHelper.openAccessibilitySettings(this@PermissionActivity)
                }
            }
        } else {
            binding.btnGrantAll.setText(R.string.phase2_permission_feature_permissions)
            binding.btnGrantAll.setOnClickListener { showPermissionChoices() }
        }
    }

    private fun updateAccessibilityCardState(state: AccessibilityState, statusTv: TextView, button: Button) {
        val (stateText, actionText) = when (state) {
            AccessibilityState.READY -> R.string.phase2_permission_ready to R.string.phase2_permission_manage
            AccessibilityState.BUSY -> R.string.phase2_permission_busy to R.string.phase2_permission_manage
            AccessibilityState.CONNECTED -> R.string.phase2_permission_connected to R.string.phase2_permission_manage
            AccessibilityState.ENABLED_NOT_CONNECTED, AccessibilityState.CONNECTING ->
                R.string.phase2_permission_connecting to R.string.phase2_permission_recheck
            AccessibilityState.DEGRADED -> R.string.phase2_permission_degraded to R.string.phase2_permission_manage
            AccessibilityState.DISCONNECTED -> R.string.phase2_permission_disconnected to R.string.phase2_permission_manage
            AccessibilityState.ERROR -> R.string.phase2_permission_error to R.string.phase2_permission_manage
            AccessibilityState.DISABLED -> R.string.phase2_permission_disabled to R.string.phase2_permission_allow
        }
        setStatus(statusTv, stateText)
        setButtonAction(button, getString(R.string.phase2_permission_accessibility_title), actionText)
    }

    private fun updateCardState(granted: Boolean, statusTv: TextView, button: Button, title: Int) {
        setStatus(statusTv, if (granted) R.string.phase2_permission_granted else R.string.phase2_permission_denied)
        setButtonAction(button, getString(title), if (granted) R.string.phase2_permission_manage else R.string.phase2_permission_allow)
    }

    private fun setStatus(status: TextView, message: Int) {
        val label = getText(message)
        if (status.text != label) status.text = label
    }

    private fun setButtonAction(button: Button, title: String, action: Int) {
        val label = getString(action)
        if (button.text != label) {
            button.text = label
        }
        val fullLabel = getString(R.string.phase2_permission_action_label, title, label)
        if (button.contentDescription != fullLabel) {
            button.contentDescription = fullLabel
        }
    }

    private fun showPermissionChoices() {
        val choices = mutableListOf<Pair<String, () -> Unit>>()
        if (!PermissionHelper.hasRecordAudioPermission(this)) {
            choices += "Microphone — live voice conversations" to { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
        }
        if (!PermissionHelper.hasLocationPermission(this)) {
            choices += "Location — maps and route origin" to {
                locationLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !PermissionHelper.hasNotificationPermission(this)) {
            choices += "Notifications — reminders and service status" to { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
        if (!PermissionHelper.hasContactsPermission(this)) {
            choices += "Contacts — resolve saved contact names" to { contactsLauncher.launch(Manifest.permission.READ_CONTACTS) }
        }
        if (!hasPermission(Manifest.permission.CALL_PHONE)) {
            choices += "Phone calls — place calls when requested" to { callLauncher.launch(Manifest.permission.CALL_PHONE) }
        }
        if (!hasPermission(Manifest.permission.CAMERA)) {
            choices += "Camera — Neural Lens capture" to { cameraLauncher.launch(Manifest.permission.CAMERA) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) {
            choices += "Bluetooth — headset routing" to { bluetoothLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) }
        }
        if (!PermissionHelper.isAccessibilityServiceEnabled(this)) {
            choices += "Accessibility — screen reading and UI actions" to {
                PermissionHelper.requestAccessibilityWithRestrictedGuidance(this)
            }
        }
        if (!PermissionHelper.hasOverlayPermission(this)) {
            choices += "Display over other apps — floating avatar" to { PermissionHelper.requestOverlayPermission(this) }
        }
        if (!PermissionHelper.hasWriteSettingsPermission(this)) {
            choices += "Modify system settings — brightness and supported controls" to { PermissionHelper.requestWriteSettings(this) }
        }

        if (choices.isEmpty()) {
            Toast.makeText(this, R.string.phase2_permission_none_to_review, Toast.LENGTH_SHORT).show()
            return
        }

        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.phase2_permission_choose)
            .setItems(choices.map { it.first }.toTypedArray()) { _, index ->
                choices.getOrNull(index)?.second?.invoke()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun hasPermission(permission: String) = ContextCompat.checkSelfPermission(this, permission) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun addExtraPermissionCards() {
        val section = binding.permissionExtras
        val sectionHeading = TextView(this).apply {
            setText(R.string.phase2_permission_extra_title)
            setTextColor(resolveThemeColor(R.attr.themeTextPrimary))
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(12))
            ViewCompat.setAccessibilityHeading(this, true)
        }
        section.addView(sectionHeading)
        fun card(key: String, title: String, details: String, iconId: Int, action: () -> Unit) {
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(this@PermissionActivity, R.drawable.bg_jarvis_card)
                setPadding(dp(16), dp(16), dp(16), dp(16))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(12)
                }
            }
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL }
            val icon = ImageView(this).apply {
                setImageResource(iconId)
                imageTintList = android.content.res.ColorStateList.valueOf(resolveThemeColor(R.attr.themeAccent))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            row.addView(icon, LinearLayout.LayoutParams(dp(24), dp(24)))
            val heading = TextView(this).apply {
                text = title
                setTextColor(resolveThemeColor(R.attr.themeTextPrimary))
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
            }
            row.addView(heading, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12)
            })
            val description = TextView(this).apply {
                text = details
                setTextColor(resolveThemeColor(R.attr.themeTextMuted))
                textSize = 14f
                setPadding(0, dp(8), 0, 0)
            }
            val status = TextView(this).apply {
                setText(R.string.phase2_permission_checking)
                setTextColor(resolveThemeColor(R.attr.themeTextPrimary))
                textSize = 14f
                setPadding(0, dp(8), 0, 0)
            }
            val button = MaterialButton(this).apply {
                setText(R.string.phase2_permission_allow)
                setAllCaps(false)
                minHeight = dp(48)
                minWidth = dp(48)
                setTextColor(resolveThemeColor(R.attr.themeTextPrimary))
                backgroundTintList = android.content.res.ColorStateList.valueOf(resolveThemeColor(R.attr.themeSurface))
                strokeColor = android.content.res.ColorStateList.valueOf(resolveThemeColor(R.attr.themeCardBorder))
                strokeWidth = dp(1)
                setOnClickListener { action() }
            }
            body.addView(row)
            body.addView(description)
            body.addView(status)
            body.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4)
            })
            section.addView(body)
            extraStatus[key] = status
            extraButtons[key] = button
            extraTitles[key] = title
        }
        card("contacts", "Contacts", "Lets WhatsApp and calling features resolve saved contact names.", R.drawable.ic_nav_chat) {
            if (!PermissionHelper.hasContactsPermission(this)) contactsLauncher.launch(Manifest.permission.READ_CONTACTS) else PermissionHelper.openAppSettings(this)
        }
        card("phone", "Phone calls", "Needed only when you ask JARVIS to place a normal phone call.", R.drawable.ic_settings_voice) {
            if (!hasPermission(Manifest.permission.CALL_PHONE)) callLauncher.launch(Manifest.permission.CALL_PHONE) else PermissionHelper.openAppSettings(this)
        }
        card("camera", "Camera and flashlight", "Enables the embedded Neural Lens camera preview and capture; camera hardware may also support flashlight control.", R.drawable.ic_settings_orb) {
            if (!hasPermission(Manifest.permission.CAMERA)) cameraLauncher.launch(Manifest.permission.CAMERA) else PermissionHelper.openAppSettings(this)
        }
        card("bluetooth", "Nearby Bluetooth devices", "Optional: allows JARVIS to detect and route audio to a connected headset.", R.drawable.ic_settings_plug) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) bluetoothLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) else PermissionHelper.openAppSettings(this)
        }
        card("battery", "Background battery access", "Recommended on Vivo devices so voice service and overlay can stay active in the background.", R.drawable.ic_settings_silent) {
            PermissionHelper.requestBatteryOptimization(this)
        }
        card("brightness", "Modify system settings", "Optional: lets JARVIS adjust screen brightness when you ask.", R.drawable.ic_settings_palette) {
            PermissionHelper.requestWriteSettings(this)
        }
        card("assistant", "Default digital assistant", "Optional: use Android’s assistant gesture to open the existing JARVIS Voice Mode. Unlock and microphone consent are still required.", R.drawable.ic_settings_voice) {
            val roles = if (Build.VERSION.SDK_INT >= 29) getSystemService(android.app.role.RoleManager::class.java) else null
            if (Build.VERSION.SDK_INT >= 29 && roles?.isRoleAvailable(android.app.role.RoleManager.ROLE_ASSISTANT) == true) {
                startActivity(roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_ASSISTANT))
            } else startActivity(android.content.Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS))
        }
        val note = TextView(this).apply {
            setText(R.string.phase2_permission_screen_capture)
            setTextColor(resolveThemeColor(R.attr.themeTextMuted))
            textSize = 14f
            setPadding(0, dp(4), 0, dp(16))
        }
        section.addView(note)
    }

    private fun updateExtraPermission(key: String, granted: Boolean) {
        val status = extraStatus[key] ?: return
        val button = extraButtons[key] ?: return
        val title = extraTitles[key] ?: return
        if (key == "bluetooth" && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            setStatus(status, R.string.phase2_permission_runtime_not_required)
            setButtonAction(button, title, R.string.phase2_permission_manage)
        } else {
            setStatus(status, if (granted) R.string.phase2_permission_granted else R.string.phase2_permission_denied)
            setButtonAction(button, title, if (granted) R.string.phase2_permission_manage else R.string.phase2_permission_allow)
        }
    }

    private fun showAccessibilityDiagnosticDialog() {
        val report = AccessibilityHealthModel.getDiagnosticReport(this)
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Accessibility System Diagnostics")
            .setMessage(report.diagnosticSummary + "\n\nCancel task & probe clears pending local work; it cannot undo an already dispatched action.")
            .setPositiveButton("Cancel task & probe") { _, _ ->
                lifecycleScope.launch {
                    val service = com.jarvis.assistant.automation.accessibility.JarvisAccessibilityService.instance
                    if (service != null) service.recoverAccessibility()
                    AccessibilityHealthModel.refreshFromSystem(this@PermissionActivity)
                    updatePermissionStates()
                }
            }
            .setNeutralButton("Settings") { _, _ ->
                PermissionHelper.openAccessibilitySettings(this)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun resolveThemeColor(attribute: Int): Int {
        val value = android.util.TypedValue()
        theme.resolveAttribute(attribute, value, true)
        return value.data
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
