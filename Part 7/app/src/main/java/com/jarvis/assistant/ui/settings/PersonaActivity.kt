package com.jarvis.assistant.ui.settings

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.jarvis.assistant.R
import android.text.Editable
import android.text.TextWatcher
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.data.model.GeminiConstants
import com.jarvis.assistant.databinding.ActivityPersonaBinding
import com.jarvis.assistant.util.ThemeManager

class PersonaActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPersonaBinding
    private val preferences by lazy { JarvisApp.instance.preferences }

    private var currentSelectedPersona = GeminiConstants.PERSONALITY_ASSISTANT

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityPersonaBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard.bottom))
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(binding.root)
        setupUI()
        loadInitialState(savedInstanceState)
        setupListeners()
    }

    private fun setupUI() {
        listOf(binding.personaTitle, binding.personaPreviewTitle, binding.personaPresetsTitle,
            binding.personaNameTitle, binding.personaVoiceTitle).forEach { ViewCompat.setAccessibilityHeading(it, true) }
        listOf(
            Triple(binding.cardPersonaJarvis, R.string.phase2_persona_assistant, R.string.phase2_persona_assistant_detail),
            Triple(binding.cardPersonaGirlfriend, R.string.phase2_persona_pari, R.string.phase2_persona_pari_detail),
            Triple(binding.cardPersonaBoyfriend, R.string.phase2_persona_kabir, R.string.phase2_persona_kabir_detail),
            Triple(binding.cardPersonaTechGpt, R.string.phase2_persona_tech, R.string.phase2_persona_tech_detail)
        ).forEach { (row, label, detail) ->
            row.contentDescription = getString(R.string.phase2_persona_row, getString(label), getString(detail))
        }
        binding.btnBack.setOnClickListener {
            finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("phase2-persona-draft", currentSelectedPersona)
    }

    private fun loadInitialState(state: Bundle?) {
        val current = state?.getString("phase2-persona-draft") ?: preferences.personality
        val initialPersona = when (current) {
            GeminiConstants.PERSONALITY_GIRLFRIEND -> GeminiConstants.PERSONALITY_GIRLFRIEND
            GeminiConstants.PERSONALITY_BOYFRIEND -> GeminiConstants.PERSONALITY_BOYFRIEND
            GeminiConstants.PERSONALITY_TECHGPT_X -> GeminiConstants.PERSONALITY_TECHGPT_X
            else -> current.takeIf { it in GeminiConstants.SUPPORTED_PERSONALITIES } ?: GeminiConstants.PERSONALITY_ASSISTANT
        }
        selectPersona(initialPersona, updateVoiceDefault = false)

        binding.etUserName.setText(preferences.configuredDisplayName.orEmpty())

        selectVoice(preferences.voice)
        updatePersonaPreview()
        if (state == null) binding.scrollPersona.post { binding.scrollPersona.scrollTo(0, 0) }
    }

    private fun setupListeners() {
        binding.btnAllPersonalities.setOnClickListener {
            val choices = com.jarvis.assistant.data.personalization.AssistantPersonality.entries
            val selected = choices.indexOf(com.jarvis.assistant.data.personalization.AssistantPersonality.resolve(currentSelectedPersona))
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.phase2_persona_presets)
                .setSingleChoiceItems(choices.map { it.displayName }.toTypedArray(), selected) { dialog, index ->
                    selectPersona(choices[index].name, updateVoiceDefault = false)
                    dialog.dismiss()
                }.setNegativeButton(android.R.string.cancel, null).show()
        }
        binding.etUserName.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = updatePersonaPreview()
            override fun afterTextChanged(s: Editable?) = Unit
        })
        binding.cardPersonaJarvis.setOnClickListener {
            selectPersona(GeminiConstants.PERSONALITY_ASSISTANT, updateVoiceDefault = true)
        }

        binding.cardPersonaGirlfriend.setOnClickListener {
            selectPersona(GeminiConstants.PERSONALITY_GIRLFRIEND, updateVoiceDefault = true)
        }

        binding.cardPersonaBoyfriend.setOnClickListener {
            selectPersona(GeminiConstants.PERSONALITY_BOYFRIEND, updateVoiceDefault = true)
        }

        binding.cardPersonaTechGpt.setOnClickListener {
            selectPersona(GeminiConstants.PERSONALITY_TECHGPT_X, updateVoiceDefault = true)
        }

        binding.rgVoiceGroup.setOnCheckedChangeListener { _, _ -> updatePersonaPreview() }

        binding.btnActivatePersona.setOnClickListener {
            saveAndActivate()
        }
    }

    private fun selectPersona(personaKey: String, updateVoiceDefault: Boolean) {
        currentSelectedPersona = personaKey

        binding.rbSelectJarvis.isChecked = (personaKey == GeminiConstants.PERSONALITY_ASSISTANT)
        binding.rbSelectGirlfriend.isChecked = (personaKey == GeminiConstants.PERSONALITY_GIRLFRIEND)
        binding.rbSelectBoyfriend.isChecked = (personaKey == GeminiConstants.PERSONALITY_BOYFRIEND)
        binding.rbSelectTechGpt.isChecked = (personaKey == GeminiConstants.PERSONALITY_TECHGPT_X)
        listOf(
            binding.cardPersonaJarvis to binding.rbSelectJarvis.isChecked,
            binding.cardPersonaGirlfriend to binding.rbSelectGirlfriend.isChecked,
            binding.cardPersonaBoyfriend to binding.rbSelectBoyfriend.isChecked,
            binding.cardPersonaTechGpt to binding.rbSelectTechGpt.isChecked
        ).forEach { (row, selected) ->
            ViewCompat.setStateDescription(row, getString(
                if (selected) R.string.phase2_persona_selected else R.string.phase2_persona_not_selected))
        }

        if (updateVoiceDefault) {
            when (personaKey) {
                GeminiConstants.PERSONALITY_GIRLFRIEND -> selectVoice("Aoede")
                GeminiConstants.PERSONALITY_BOYFRIEND -> selectVoice("Fenrir")
                GeminiConstants.PERSONALITY_TECHGPT_X -> selectVoice("Puck")
                else -> selectVoice("Charon")
            }
        }
        if (::binding.isInitialized) updatePersonaPreview()
    }

    private fun updatePersonaPreview() {
        if (!::binding.isInitialized) return
        val persona = when (currentSelectedPersona) {
            GeminiConstants.PERSONALITY_ASSISTANT -> getString(R.string.phase2_persona_assistant)
            GeminiConstants.PERSONALITY_GIRLFRIEND -> "Pari"
            GeminiConstants.PERSONALITY_BOYFRIEND -> "Kabir"
            GeminiConstants.PERSONALITY_TECHGPT_X -> getString(R.string.phase2_persona_tech)
            else -> com.jarvis.assistant.data.personalization.AssistantPersonality.resolve(currentSelectedPersona).displayName
        }
        val operator = binding.etUserName.text?.toString()?.trim().orEmpty()
        binding.tvPersonaPreview.text = getString(R.string.phase2_persona_preview, persona, getSelectedVoice())
        binding.tvPersonaGreeting.text = if (operator.isBlank()) getString(R.string.phase2_persona_greeting_generic)
            else getString(R.string.phase2_persona_greeting, operator)
    }

    private fun selectVoice(voiceName: String) {
        when (voiceName.lowercase()) {
            "aoede" -> binding.rbVoiceAoede.isChecked = true
            "kore" -> binding.rbVoiceKore.isChecked = true
            "fenrir" -> binding.rbVoiceFenrir.isChecked = true
            "puck" -> binding.rbVoicePuck.isChecked = true
            "charon" -> binding.rbVoiceCharon.isChecked = true
            else -> binding.rbVoicePuck.isChecked = true
        }
    }

    private fun getSelectedVoice(): String {
        return when {
            binding.rbVoiceAoede.isChecked -> "Aoede"
            binding.rbVoiceKore.isChecked -> "Kore"
            binding.rbVoiceFenrir.isChecked -> "Fenrir"
            binding.rbVoiceCharon.isChecked -> "Charon"
            else -> "Puck"
        }
    }

    private fun saveAndActivate() {
        val userName = binding.etUserName.text?.toString()?.trim()
        if (!userName.isNullOrBlank()) {
            preferences.userName = userName
        } else {
            preferences.userName = ""
        }

        val voice = getSelectedVoice()
        preferences.voice = voice
        preferences.personality = currentSelectedPersona

        val personaDisplayName = when (currentSelectedPersona) {
            GeminiConstants.PERSONALITY_GIRLFRIEND -> "Pari (Girlfriend Mode)"
            GeminiConstants.PERSONALITY_BOYFRIEND -> "Kabir (Boyfriend Mode)"
            GeminiConstants.PERSONALITY_TECHGPT_X -> "NAZIB Neural Core"
            else -> com.jarvis.assistant.data.personalization.AssistantPersonality.resolve(currentSelectedPersona).displayName
        }

        Toast.makeText(
            this,
            getString(R.string.phase2_persona_saved, personaDisplayName, voice),
            Toast.LENGTH_LONG
        ).show()

        finish()
    }
}
