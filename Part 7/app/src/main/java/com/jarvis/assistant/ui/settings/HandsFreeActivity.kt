package com.jarvis.assistant.ui.settings

import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.jarvis.assistant.R
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.automation.accessibility.AccessibilityHealthModel
import com.jarvis.assistant.automation.accessibility.AccessibilityState
import com.jarvis.assistant.databinding.ActivityHandsFreeBinding
import com.jarvis.assistant.ui.permission.PermissionActivity
import com.jarvis.assistant.util.PermissionHelper
import com.jarvis.assistant.util.ThemeManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class HandsFreeActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHandsFreeBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityHandsFreeBinding.inflate(layoutInflater)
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
        listOf(binding.handsFreeTitle, binding.handsFreeProviderHeading, binding.handsFreeHeadsetHeading,
            binding.handsFreeAccessibilityHeading, binding.handsFreeCommunityHeading).forEach {
            ViewCompat.setAccessibilityHeading(it, true)
        }
        updateServiceStatus(AccessibilityHealthModel.state.value)

        setupListeners()
        observeAccessibilityHealth()
    }

    override fun onResume() {
        super.onResume()
        AccessibilityHealthModel.refreshFromSystem(this)
        pollAccessibilityState()
    }

    private fun observeAccessibilityHealth() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                AccessibilityHealthModel.state.collect { state ->
                    updateServiceStatus(state)
                }
            }
        }
    }

    /**
     * Rapid polling to reconcile 50-250ms Binder latency after user returns from Settings.
     */
    private var accessibilityPollJob: kotlinx.coroutines.Job? = null

    override fun onStop() {
        accessibilityPollJob?.cancel()
        accessibilityPollJob = null
        super.onStop()
    }

    private fun pollAccessibilityState() {
        accessibilityPollJob?.cancel()
        accessibilityPollJob = lifecycleScope.launch {
            val intervals = listOf(150L, 350L, 600L, 1000L, 1500L, 2000L)
            for (interval in intervals) {
                delay(interval)
                AccessibilityHealthModel.refreshFromSystem(this@HandsFreeActivity)
                if (AccessibilityHealthModel.isOperational()) break
            }
        }
    }

    private fun updateServiceStatus(state: AccessibilityState) {
        val (label, color) = when (state) {
            AccessibilityState.CONNECTED -> R.string.hands_free_accessibility_connected to R.color.status_green
            AccessibilityState.READY -> R.string.hands_free_accessibility_ready to R.color.status_green
            AccessibilityState.BUSY -> R.string.hands_free_accessibility_busy to R.color.status_green
            AccessibilityState.ENABLED_NOT_CONNECTED ->
                R.string.hands_free_accessibility_enabled_disconnected to R.color.status_amber
            AccessibilityState.CONNECTING -> R.string.hands_free_accessibility_connecting to R.color.status_amber
            AccessibilityState.DEGRADED -> R.string.hands_free_accessibility_degraded to R.color.status_amber
            AccessibilityState.DISCONNECTED -> R.string.hands_free_accessibility_disconnected to R.color.status_red
            AccessibilityState.ERROR -> R.string.hands_free_accessibility_error to R.color.status_red
            AccessibilityState.DISABLED -> R.string.hands_free_accessibility_disabled to R.color.status_red
        }
        val message = getString(R.string.accessibility_operational_status, getString(label))
        if (binding.tvAccessibilityStatus.text.toString() != message) {
            binding.tvAccessibilityStatus.text = message
            binding.dotAccessibilityStatus.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, color))
        }
    }

    private fun setupListeners() {
        val appPreferences = (application as? JarvisApp)?.preferences
        binding.switchHeadsetWhisper.isChecked = appPreferences?.headsetWhisperEnabled == true
        binding.switchHeadsetWhisper.setOnCheckedChangeListener { _, enabled ->
            appPreferences?.headsetWhisperEnabled = enabled
            Toast.makeText(
                this,
                if (enabled) R.string.hands_free_headset_enabled else R.string.hands_free_headset_disabled,
                Toast.LENGTH_SHORT
            ).show()
        }

        binding.btnBack.setOnClickListener {
            finish()
        }

        binding.btnToggleAccessibility.setOnClickListener {
            PermissionHelper.requestAccessibilityWithRestrictedGuidance(this)
        }

        binding.btnOpenAllPermissions.setOnClickListener {
            startActivity(Intent(this, PermissionActivity::class.java))
        }

        binding.btnConfigureApi.setOnClickListener {
            startActivity(Intent(this, ApiConnectionActivity::class.java))
        }

        binding.btnHandsFreeOfficialTelegram.setOnClickListener {
            openUrl("https://t.me/+sYana61LvHdmZmE1")
        }

        binding.btnHandsFreeDiscussion.setOnClickListener {
            openUrl("https://t.me/+DmyO7NFUia01YTVl")
        }

        binding.btnHandsFreeInstagram.setOnClickListener {
            openUrl("https://www.instagram.com/techgptx.ai")
        }
    }

    private fun openUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, R.string.hands_free_link_error, Toast.LENGTH_SHORT).show()
        }
    }
}
