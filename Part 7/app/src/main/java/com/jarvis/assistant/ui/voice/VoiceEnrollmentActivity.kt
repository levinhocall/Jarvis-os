package com.jarvis.assistant.ui.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.audio.OwnerVoiceManager
import com.jarvis.assistant.audio.VoskModelManager
import com.jarvis.assistant.databinding.ActivityVoiceEnrollmentBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.util.Locale

class VoiceEnrollmentActivity : AppCompatActivity() {

    private lateinit var binding: ActivityVoiceEnrollmentBinding
    private val preferences by lazy { JarvisApp.instance.preferences }

    private val samplePrompts = listOf(
        R.string.voice_enrollment_prompt_wake,
        R.string.voice_enrollment_prompt_light,
        R.string.voice_enrollment_prompt_weather
    )

    private val recordedVectors = mutableListOf<FloatArray>()
    private var currentSampleIndex = 0

    private var isRecording = false
    private var isTesting = false
    @Volatile private var recordingJob: Job? = null
    @Volatile private var audioRecord: AudioRecord? = null
    private val captureMutex = Mutex()
    private val recordingBuffer = ByteArrayOutputStream()

    private val requestAudioLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        updateEnrollmentStepUI()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        com.jarvis.assistant.util.ThemeManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityVoiceEnrollmentBinding.inflate(layoutInflater)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)
        listOf(binding.tvHeaderTitle, binding.tvStepIndicator, binding.voiceEnrollmentTestHeading,
            binding.voiceEnrollmentSensitivityHeading).forEach { ViewCompat.setAccessibilityHeading(it, true) }

        binding.btnBack.setOnClickListener { finish() }

        // Trigger Vosk initialization in background if not already started
        VoskModelManager.init(applicationContext, lifecycleScope)

        setupUI()
        setupListeners()
    }

    private fun hasMicrophonePermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun checkPermissions() {
        if (!hasMicrophonePermission()) {
            requestAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun setupUI() {
        val hasProfile = preferences.hasOwnerVoiceProfile()
        val isEnabled = preferences.isOwnerVoiceEnabled && hasProfile

        binding.switchOwnerOnly.isChecked = isEnabled
        binding.switchOwnerOnly.isEnabled = hasProfile

        binding.btnTestVoice.isEnabled = hasProfile
        binding.tvTestRequirement.visibility = if (hasProfile) View.GONE else View.VISIBLE
        binding.tvEnrollmentStatus.setText(when {
            !hasProfile -> R.string.voice_enrollment_no_profile
            isEnabled -> R.string.voice_enrollment_active
            else -> R.string.voice_enrollment_paused
        })
        binding.tvStatusDescription.setText(
            if (hasProfile) R.string.voice_enrollment_profile_saved else R.string.voice_enrollment_profile_intro
        )

        // Sensitivity
        val threshold = preferences.ownerVoiceThreshold
        when {
            threshold <= OwnerVoiceManager.STRICT_THRESHOLD + 0.02f -> binding.rbStrict.isChecked = true
            threshold >= OwnerVoiceManager.RELAXED_THRESHOLD - 0.02f -> binding.rbRelaxed.isChecked = true
            else -> binding.rbBalanced.isChecked = true
        }

        updateEnrollmentStepUI()
    }

    private fun updateEnrollmentStepUI() {
        val needsMicrophone = !hasMicrophonePermission()
        val hasMoreSamples = currentSampleIndex < samplePrompts.size
        binding.tvPromptInstruction.visibility = if (hasMoreSamples) View.VISIBLE else View.GONE
        if (hasMoreSamples) {
            binding.tvStepIndicator.text =
                getString(R.string.voice_enrollment_step, currentSampleIndex + 1, samplePrompts.size)
            binding.tvPromptPhrase.setText(samplePrompts[currentSampleIndex])
            binding.btnRecordSample.setText(
                if (needsMicrophone) R.string.voice_enrollment_record_access else R.string.voice_enrollment_record_sample
            )
            binding.tvRecordFeedback.setText(
                if (needsMicrophone) R.string.voice_enrollment_microphone_off else R.string.voice_enrollment_record_ready
            )
        } else {
            binding.tvStepIndicator.setText(R.string.voice_enrollment_complete)
            binding.tvPromptPhrase.setText(R.string.voice_enrollment_samples_ready)
            binding.btnRecordSample.setText(R.string.voice_enrollment_rerecord)
            binding.tvRecordFeedback.setText(R.string.voice_enrollment_saved_feedback)
        }
    }

    private fun setupListeners() {
        binding.switchOwnerOnly.setOnCheckedChangeListener { _, isChecked ->
            preferences.isOwnerVoiceEnabled = isChecked
            setupUI()
        }

        binding.btnRecordSample.setOnClickListener {
            if (isRecording) {
                stopRecordingSample()
            } else {
                if (currentSampleIndex >= samplePrompts.size) {
                    // Reset to start over
                    recordedVectors.clear()
                    currentSampleIndex = 0
                    updateEnrollmentStepUI()
                }
                startRecordingSample()
            }
        }

        binding.btnTestVoice.setOnClickListener {
            if (isTesting) {
                stopTestingVoice()
            } else {
                startTestingVoice()
            }
        }

        binding.rgSensitivity.setOnCheckedChangeListener { _, checkedId ->
            when (checkedId) {
                R.id.rbStrict -> preferences.ownerVoiceThreshold = OwnerVoiceManager.STRICT_THRESHOLD
                R.id.rbBalanced -> preferences.ownerVoiceThreshold = OwnerVoiceManager.DEFAULT_THRESHOLD
                R.id.rbRelaxed -> preferences.ownerVoiceThreshold = OwnerVoiceManager.RELAXED_THRESHOLD
            }
            Toast.makeText(this, "Sensitivity updated", Toast.LENGTH_SHORT).show()
        }

        binding.btnClearProfile.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Reset Voice Profile?")
                .setMessage("This removes your enrolled voice profile and turns off voice matching.")
                .setPositiveButton("RESET") { _, _ ->
                    preferences.clearOwnerVoiceProfile()
                    recordedVectors.clear()
                    currentSampleIndex = 0
                    setupUI()
                    Toast.makeText(this, "Voice profile cleared", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("CANCEL", null)
                .show()
        }
    }

    @SuppressLint("MissingPermission")
    private fun startRecordingSample() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            checkPermissions()
            return
        }

        isRecording = true
        binding.btnRecordSample.setText(R.string.voice_enrollment_stop_record)
        binding.tvRecordFeedback.text = "Listening... Speak the phrase above now!"

        startAudioCapture { pcmChunk ->
            recordingBuffer.write(pcmChunk)
        }
    }

    private fun stopRecordingSample() {
        isRecording = false
        stopAudioCapture()

        val pcmAudio = recordingBuffer.toByteArray()
        recordingBuffer.reset()

        if (pcmAudio.size < 16000 * 2 * 0.4) {
            binding.btnRecordSample.isEnabled = true
            binding.tvRecordFeedback.text = "Recording was too short. Please speak the full phrase and tap Stop."
            binding.btnRecordSample.text = "RETRY SAMPLE ${currentSampleIndex + 1}"
            return
        }

        binding.btnRecordSample.isEnabled = false
        binding.tvRecordFeedback.text = "Analyzing vocal acoustic signature..."

        lifecycleScope.launch(Dispatchers.Default) {
            val vector = OwnerVoiceManager.extractSpeakerVector(pcmAudio)

            withContext(Dispatchers.Main) {
                binding.btnRecordSample.isEnabled = true

                if (vector != null && vector.isNotEmpty()) {
                    recordedVectors.add(vector)
                    currentSampleIndex++

                    if (currentSampleIndex >= samplePrompts.size) {
                        // Average vectors and save both centroid and individual samples
                        val masterProfile = OwnerVoiceManager.averageVectors(recordedVectors)
                        if (masterProfile != null) {
                            preferences.saveOwnerVoiceProfile(masterProfile, recordedVectors)
                            preferences.isOwnerVoiceEnabled = true
                            Toast.makeText(this@VoiceEnrollmentActivity, "Voice profile trained successfully!", Toast.LENGTH_LONG).show()
                            setupUI()
                        } else {
                            recordedVectors.removeAt(recordedVectors.lastIndex)
                            currentSampleIndex = recordedVectors.size
                            updateEnrollmentStepUI()
                            binding.tvRecordFeedback.text = "Could not save the profile. Please record the last sample again."
                        }
                    } else {
                        Toast.makeText(this@VoiceEnrollmentActivity, "Sample ${currentSampleIndex} saved! Say next phrase.", Toast.LENGTH_SHORT).show()
                        updateEnrollmentStepUI()
                    }
                } else {
                    binding.tvRecordFeedback.text = "Could not detect clear speech. Please speak louder and retry."
                    binding.btnRecordSample.text = "RETRY SAMPLE ${currentSampleIndex + 1}"
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startTestingVoice() {
        if (!preferences.hasOwnerVoiceProfile()) {
            Toast.makeText(this, "Please enroll your voice samples first!", Toast.LENGTH_SHORT).show()
            return
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            checkPermissions()
            return
        }

        isTesting = true
        binding.btnTestVoice.setText(R.string.voice_enrollment_stop_test)
        binding.layoutTestResult.visibility = View.GONE

        startAudioCapture { pcmChunk ->
            recordingBuffer.write(pcmChunk)
        }
    }

    private fun stopTestingVoice() {
        isTesting = false
        stopAudioCapture()

        val pcmAudio = recordingBuffer.toByteArray()
        recordingBuffer.reset()

        binding.btnTestVoice.setText(R.string.voice_enrollment_test_match)

        if (pcmAudio.size < 16000 * 2 * 0.4) {
            binding.layoutTestResult.visibility = View.VISIBLE
            binding.tvTestVerdict.text = "RECORDING TOO SHORT"
            binding.tvTestDetails.text = "Please speak a full sentence (at least 1-2 seconds) to verify voice match."
            return
        }

        binding.btnTestVoice.isEnabled = false

        lifecycleScope.launch(Dispatchers.Default) {
            val result = OwnerVoiceManager.verifySpeakerAudio(pcmAudio, preferences)

            withContext(Dispatchers.Main) {
                binding.btnTestVoice.isEnabled = true
                binding.layoutTestResult.visibility = View.VISIBLE

                if (result.isMatch) {
                    binding.tvTestVerdict.text = "VERIFIED: OWNER (${result.similarityPercent}% MATCH)"
                    binding.tvTestDetails.text = "This sample matched your saved profile. (Distance: ${String.format(Locale.ROOT, "%.2f", result.distance)}, Threshold: ${result.threshold})"
                } else {
                    binding.tvTestVerdict.text = "REJECTED: UNKNOWN VOICE (${result.similarityPercent}% MATCH)"
                    binding.tvTestDetails.text = "This sample did not match your saved profile. (Distance: ${String.format(Locale.ROOT, "%.2f", result.distance)}, Threshold: ${result.threshold})"
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAudioCapture(onChunk: (ByteArray) -> Unit) {
        stopAudioCapture()
        recordingBuffer.reset()

        recordingJob = lifecycleScope.launch(Dispatchers.IO) {
            captureMutex.withLock {
                val captureJob = currentCoroutineContext()[Job]
                val lease = com.jarvis.assistant.audio.MicrophoneOwnership.acquire(
                    com.jarvis.assistant.audio.MicrophoneOwner.VOICE_ENROLLMENT
                )
                if (lease == null) {
                    showCaptureError(captureJob, "Microphone is busy. Stop Voice Mode and wake listening, then retry enrollment.")
                    return@withLock
                }
                var record: AudioRecord? = null
                try {
                    val sampleRate = 16000
                    val channelConfig = AudioFormat.CHANNEL_IN_MONO
                    val audioFormat = AudioFormat.ENCODING_PCM_16BIT
                    val minBufSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
                    check(minBufSize > 0) { "Microphone format unavailable" }
                    val bufferSize = maxOf(minBufSize * 2, 32000)

                    val captured = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                        sampleRate, channelConfig, audioFormat, bufferSize)
                    record = captured
                    check(captured.state == AudioRecord.STATE_INITIALIZED) { "Microphone could not initialize" }
                    currentCoroutineContext().ensureActive()
                    captured.startRecording()
                    audioRecord = captured

                    val chunk = ByteArray(640) // 20ms chunk at 16kHz 16-bit
                    while (isActive) {
                        val read = captured.read(chunk, 0, chunk.size)
                        currentCoroutineContext().ensureActive()
                        if (read > 0) onChunk(chunk.copyOf(read))
                        check(read >= 0) { "Microphone read failed" }
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    showCaptureError(captureJob, "Microphone unavailable. Check microphone permission and the system privacy switch, then retry.")
                } finally {
                    runCatching { record?.stop() }
                    runCatching { record?.release() }
                    if (audioRecord === record) audioRecord = null
                    lease.close()
                }
            }
        }
    }

    private suspend fun showCaptureError(captureJob: Job?, message: String) = withContext(Dispatchers.Main.immediate) {
        if (recordingJob !== captureJob || isFinishing || isDestroyed) return@withContext
        isRecording = false
        isTesting = false
        binding.btnRecordSample.text = "RETRY SAMPLE ${currentSampleIndex + 1}"
        binding.btnTestVoice.setText(R.string.voice_enrollment_test_match)
        binding.tvRecordFeedback.text = message
        Toast.makeText(this@VoiceEnrollmentActivity, message, Toast.LENGTH_LONG).show()
    }

    private fun stopAudioCapture() {
        recordingJob?.cancel()
        recordingJob = null
        // The 20 ms read loop observes cancellation and frees its own recorder on IO.
        // A replacement waits on captureMutex, so old teardown cannot release new hardware.
    }

    override fun onDestroy() {
        stopAudioCapture()
        super.onDestroy()
    }
}
