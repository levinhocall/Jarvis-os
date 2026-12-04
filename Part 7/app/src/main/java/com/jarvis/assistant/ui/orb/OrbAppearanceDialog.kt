package com.jarvis.assistant.ui.orb

import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.util.VisualMotionSettings
import java.util.Locale
import kotlin.math.roundToInt

/** Edits are a local draft until Apply; Cancel never changes preferences. */
internal object OrbAppearanceDialog {
    fun show(activity: AppCompatActivity, onApplied: () -> Unit) {
        val preferences = JarvisApp.instance.preferences
        val scale = activity.resources.displayMetrics.density
        fun dp(value: Int) = (value * scale).roundToInt()

        val scroll = ScrollView(activity).apply { isFillViewport = true }
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(dp(24), dp(8), dp(24), dp(16))
            isFocusableInTouchMode = true
        }
        scroll.addView(column, android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        column.requestFocus()
        fun add(view: View, gap: Int = 8) {
            column.addView(view, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(gap) })
        }
        fun body(string: Int) = TextView(activity).apply {
            setText(string)
            textSize = 14f
        }
        fun range(string: Int, from: Float, to: Float): Slider {
            val slider = Slider(activity).apply {
                id = View.generateViewId()
                valueFrom = from
                valueTo = to
                value = from
                minimumHeight = dp(48)
            }
            val label = TextView(activity).apply {
                setText(string)
                labelFor = slider.id
            }
            add(label)
            add(slider, 0)
            return slider
        }

        var config = RealtimeOrbPreferences.read()
        val presetNames = activity.resources.getStringArray(R.array.orb_realtime_presets)
        val qualityNames = activity.resources.getStringArray(R.array.orb_realtime_quality_levels)
        val presetButton = MaterialButton(activity).apply { minimumHeight = dp(48) }
        val qualityButton = MaterialButton(activity).apply { minimumHeight = dp(48) }
        add(body(R.string.orb_realtime_settings_summary), 0)
        add(presetButton)
        add(qualityButton)
        add(body(R.string.orb_realtime_quality_summary), 0)

        val colorInput = TextInputLayout(activity).apply {
            hint = activity.getString(R.string.orb_realtime_custom_hex)
        }
        val colorEdit = TextInputEditText(colorInput.context).apply {
            id = View.generateViewId()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.LengthFilter(7))
            maxLines = 1
            minimumHeight = dp(48)
            setText(String.format(Locale.ROOT, "#%06X", config.customColor and 0xFFFFFF))
        }
        colorInput.addView(colorEdit)
        add(colorInput)

        val density = range(R.string.orb_realtime_density, 0f, 1f)
        val size = range(R.string.orb_realtime_size, .7f, 1.15f)
        val speed = range(R.string.orb_realtime_speed, .4f, 1.6f)
        val intensity = range(R.string.orb_realtime_intensity, 0f, 1f)
        val glow = range(R.string.orb_realtime_glow, 0f, 1f)
        val response = range(R.string.orb_realtime_response, 0f, 1f)
        val reduced = MaterialSwitch(activity).apply {
            setText(R.string.orb_realtime_reduced_motion)
            isChecked = VisualMotionSettings.preference(activity)
            minimumHeight = dp(48)
        }
        val haptics = MaterialSwitch(activity).apply {
            setText(R.string.orb_realtime_haptics)
            isChecked = preferences.hapticFeedbackEnabled
            minimumHeight = dp(48)
        }
        add(reduced)
        add(haptics)

        fun showValues() {
            presetButton.text = activity.getString(
                R.string.orb_realtime_choice, activity.getString(R.string.orb_realtime_preset_title),
                presetNames[config.preset.ordinal]
            )
            qualityButton.text = activity.getString(
                R.string.orb_realtime_choice, activity.getString(R.string.orb_realtime_quality_title),
                qualityNames[config.quality.ordinal]
            )
            colorInput.isVisible = config.preset == RealtimeOrbPreset.CUSTOM
            colorInput.error = null
            density.value = config.density
            size.value = config.size
            speed.value = config.motionSpeed
            intensity.value = config.motionIntensity
            glow.value = config.glow
            response.value = config.responsiveness
        }
        fun readSliders() = config.copy(
            density = density.value, size = size.value, motionSpeed = speed.value,
            motionIntensity = intensity.value, glow = glow.value, responsiveness = response.value
        )
        showValues()

        presetButton.setOnClickListener {
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.orb_realtime_preset_title)
                .setSingleChoiceItems(presetNames, config.preset.ordinal) { dialog, choice ->
                    config = readSliders().withPreset(RealtimeOrbPreset.entries[choice])
                    showValues()
                    dialog.dismiss()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        qualityButton.setOnClickListener {
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.orb_realtime_quality_title)
                .setSingleChoiceItems(qualityNames, config.quality.ordinal) { dialog, choice ->
                    config = readSliders().copy(quality = RealtimeOrbQuality.entries[choice])
                    showValues()
                    dialog.dismiss()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.orb_realtime_settings_title)
            .setView(scroll)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.orb_realtime_apply, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val selected = readSliders()
                val newColor = if (selected.preset == RealtimeOrbPreset.CUSTOM) {
                    val raw = colorEdit.text?.toString()?.trim()?.removePrefix("#").orEmpty()
                    if (raw.length != 6 || raw.any { it !in '0'..'9' && it.lowercaseChar() !in 'a'..'f' }) {
                        colorInput.error = activity.getString(R.string.orb_realtime_custom_error)
                        colorEdit.requestFocus()
                        return@setOnClickListener
                    }
                    0xFF000000.toInt() or raw.toInt(16)
                } else selected.customColor
                RealtimeOrbPreferences.save(selected.copy(customColor = newColor))
                VisualMotionSettings.setPreference(activity, reduced.isChecked)
                preferences.hapticFeedbackEnabled = haptics.isChecked
                dialog.dismiss()
                onApplied()
            }
        }
        dialog.show()
    }
}
