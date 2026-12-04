package com.jarvis.assistant.ui.directives

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.jarvis.assistant.R
import com.jarvis.assistant.util.ArtifactChecksum
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ArtifactChecksumActivity : DirectiveActivity() {
    private lateinit var expected: EditText
    private lateinit var status: TextView
    private lateinit var choose: MaterialButton
    private lateinit var copy: MaterialButton
    private var hash: String? = null

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val wanted = expected.text?.toString()?.trim().orEmpty()
        if (wanted.isNotEmpty() && !HEX.matches(wanted)) {
            status.setText(R.string.artifact_hash_invalid_expected)
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            hash = null
            choose.isEnabled = false
            copy.isEnabled = false
            status.setText(R.string.artifact_hash_working)
            try {
                val result = withContext(Dispatchers.IO) {
                    val job = currentCoroutineContext()
                    checkNotNull(contentResolver.openInputStream(uri)).use { input ->
                        ArtifactChecksum.measure(input) { job.ensureActive() }
                    }
                }
                hash = result.sha256
                val comparison = when {
                    wanted.isEmpty() -> R.string.artifact_hash_no_expected
                    wanted.equals(result.sha256, ignoreCase = true) -> R.string.artifact_hash_match
                    else -> R.string.artifact_hash_mismatch
                }
                status.text = getString(R.string.artifact_hash_result, result.sha256, result.bytes, getString(comparison))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IllegalArgumentException) {
                status.setText(R.string.artifact_hash_too_large)
            } catch (_: Exception) {
                status.setText(R.string.artifact_hash_failed)
            } finally {
                choose.isEnabled = true
                copy.isEnabled = hash != null
            }
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        heading(getString(R.string.artifact_hash_title))
        label(getString(R.string.artifact_hash_detail))
        expected = input(getString(R.string.artifact_hash_expected), 1).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        status = label(getString(R.string.artifact_hash_ready)).apply {
            setTextIsSelectable(true)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        choose = action(getString(R.string.artifact_hash_choose)) { picker.launch(arrayOf("*/*")) }
        copy = action(getString(R.string.artifact_hash_copy)) {
            hash?.let { value ->
                getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SHA-256", value))
            }
        }.apply { isEnabled = false }
    }

    private companion object {
        val HEX = Regex("[0-9a-fA-F]{64}")
    }
}
