package com.jarvis.assistant.ui.settings

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.util.ThemeManager
import com.jarvis.assistant.databinding.BottomSheetThemeSelectionBinding
import com.jarvis.assistant.ui.home.HomeFragment
import com.jarvis.assistant.ui.home.MainActivity

class ThemeSelectionBottomSheet : BottomSheetDialogFragment() {

    private var _binding: BottomSheetThemeSelectionBinding? = null
    private val binding get() = _binding!!
    private val preferences by lazy { JarvisApp.instance.preferences }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetThemeSelectionBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val currentTheme = preferences.appTheme
        updateCheckmarks(currentTheme)

        val customHex = preferences.customThemeColor
        binding.etCustomHex.setText(customHex)
        try {
            binding.viewCustomPreview.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(customHex))
        } catch (_: Exception) {}

        binding.cardThemeSystem.setOnClickListener { selectTheme("system", getString(R.string.phase2_theme_system)) }
        binding.cardThemeLight.setOnClickListener { selectTheme("light", getString(R.string.phase2_theme_light)) }
        binding.cardThemeDark.setOnClickListener { selectTheme("dark", getString(R.string.phase2_theme_dark)) }
        binding.cardThemeAmoled.setOnClickListener { selectTheme("amoled", getString(R.string.phase2_theme_amoled)) }
        binding.cardThemeRed.setOnClickListener { selectTheme("red", "Red") }
        binding.cardThemeSunset.setOnClickListener { selectTheme("sunset", "Sunset") }

        binding.btnApplyCustom.setOnClickListener {
            val hex = binding.etCustomHex.text.toString().trim()
            applyCustomColor(hex)
        }

        // Quick Swatches
        binding.swatch1.setOnClickListener { applyCustomColor("#000000") }
        binding.swatch2.setOnClickListener { applyCustomColor("#1E1B4B") }
        binding.swatch3.setOnClickListener { applyCustomColor("#042F2E") }
        binding.swatch4.setOnClickListener { applyCustomColor("#451A03") }
        binding.swatch5.setOnClickListener { applyCustomColor("#F0FDF4") }
        binding.swatch6.setOnClickListener { applyCustomColor("#FAF5FF") }
    }

    private fun applyCustomColor(hexInput: String) {
        val hex = if (hexInput.startsWith("#")) hexInput else "#$hexInput"
        try {
            Color.parseColor(hex)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Invalid HEX color format (e.g. #1E1B4B)", Toast.LENGTH_SHORT).show()
            return
        }

        preferences.customThemeColor = hex
        preferences.appTheme = "custom"
        updateCheckmarks("custom")

        Toast.makeText(requireContext(), "Custom theme set to $hex", Toast.LENGTH_SHORT).show()

        // Sync with Orb on HomeFragment
        val mainActivity = activity as? MainActivity
        val homeFrag = mainActivity?.supportFragmentManager?.fragments
            ?.filterIsInstance<HomeFragment>()
            ?.firstOrNull()
        homeFrag?.setOrbTheme("custom", hex)

        applyAppearance("custom")
    }

    private fun selectTheme(themeKey: String, themeName: String) {
        preferences.appTheme = themeKey
        updateCheckmarks(themeKey)
        Toast.makeText(requireContext(), "Theme set to $themeName", Toast.LENGTH_SHORT).show()

        // Sync with Orb on HomeFragment
        val mainActivity = activity as? MainActivity
        val homeFrag = mainActivity?.supportFragmentManager?.fragments
            ?.filterIsInstance<HomeFragment>()
            ?.firstOrNull()
        homeFrag?.setOrbTheme(themeKey, null)

        applyAppearance(themeKey)
    }

    private fun applyAppearance(themeKey: String) {
        val host = activity
        val mask = android.content.res.Configuration.UI_MODE_NIGHT_MASK
        val oldEffectiveMode = host?.resources?.configuration?.uiMode?.and(mask)
        val newEffectiveMode = when (themeKey) {
            "dark", "amoled" -> android.content.res.Configuration.UI_MODE_NIGHT_YES
            "light" -> android.content.res.Configuration.UI_MODE_NIGHT_NO
            else -> android.content.res.Resources.getSystem().configuration.uiMode and mask
        }
        dismiss()
        ThemeManager.applyNightPreference(themeKey)
        // AppCompat recreates on an effective UI mode change. If only the palette
        // changes (Dark to AMOLED, for example), explicitly rebind the existing UI.
        if (host != null && oldEffectiveMode == newEffectiveMode && !host.isFinishing && !host.isDestroyed) {
            host.recreate()
        }
    }

    private fun updateCheckmarks(activeTheme: String) {
        listOf(
            Triple("system", binding.cardThemeSystem, binding.ivCheckSystem),
            Triple("light", binding.cardThemeLight, binding.ivCheckLight),
            Triple("dark", binding.cardThemeDark, binding.ivCheckDark),
            Triple("amoled", binding.cardThemeAmoled, binding.ivCheckAmoled),
            Triple("red", binding.cardThemeRed, binding.ivCheckRed),
            Triple("sunset", binding.cardThemeSunset, binding.ivCheckSunset),
            Triple("custom", binding.cardThemeCustom, binding.ivCheckCustom),
        ).forEach { (key, row, check) ->
            if (key != "custom") androidx.core.view.ViewCompat.setScreenReaderFocusable(row, true)
            row.isSelected = activeTheme == key
            check.visibility = if (row.isSelected) View.VISIBLE else View.GONE
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "ThemeSelectionBottomSheet"
        fun newInstance() = ThemeSelectionBottomSheet()
    }
}
