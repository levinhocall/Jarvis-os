package com.jarvis.assistant.ui.documents

import android.Manifest
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.databinding.ActivityDocumentStudioBinding
import com.jarvis.assistant.ui.directives.LocalDictation
import com.jarvis.assistant.util.ThemeManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DocumentStudioActivity : AppCompatActivity() {
    class DraftState : ViewModel() {
        var title = ""
        var body = ""
        var pendingPdf: ByteArray? = null
    }

    private lateinit var binding: ActivityDocumentStudioBinding
    private lateinit var draft: DraftState
    private lateinit var dictation: LocalDictation
    private var exportBusy = false
    private var importBusy = false
    private var dictationStatus: String? = null

    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) dictation.start()
        else if (!granted) showStatus(getString(R.string.studio_microphone_denied))
    }

    private val openText = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        importBusy = true
        showStatus(getString(R.string.studio_import_reading))
        updateActions()
        lifecycleScope.launch {
            try {
                val incoming = withContext(Dispatchers.IO) {
                    checkNotNull(contentResolver.openInputStream(uri)).use(LocalDocumentText::read)
                }
                val current = binding.documentBodyInput.text?.toString().orEmpty()
                val merged = LocalDocumentText.append(current, incoming)
                binding.documentBodyInput.setText(merged)
                showStatus(getString(R.string.studio_import_done))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                showStatus(getString(R.string.studio_import_failed))
            } finally {
                importBusy = false
                updateActions()
            }
        }
    }

    private val createPdf = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val bytes = draft.pendingPdf
        draft.pendingPdf = null
        if (uri == null || bytes == null) {
            showStatus(getString(if (uri == null) R.string.studio_export_cancelled else R.string.studio_export_failed))
            updateActions()
            return@registerForActivityResult
        }
        exportBusy = true
        showStatus(getString(R.string.studio_export_writing))
        updateActions()
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    checkNotNull(contentResolver.openOutputStream(uri)).use { it.write(bytes) }
                }
                showStatus(getString(R.string.studio_export_saved))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                showStatus(getString(R.string.studio_export_failed))
            } finally {
                exportBusy = false
                updateActions()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityDocumentStudioBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val system = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(
                maxOf(system.left, ime.left),
                maxOf(system.top, ime.top),
                maxOf(system.right, ime.right),
                maxOf(system.bottom, ime.bottom)
            )
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(binding.root)

        draft = ViewModelProvider(this)[DraftState::class.java]
        ViewCompat.setAccessibilityHeading(binding.documentStudioTitle, true)
        ViewCompat.setAccessibilityHeading(binding.documentDraftHeading, true)
        binding.documentTitleInput.setText(draft.title)
        binding.documentBodyInput.setText(draft.body)
        if (savedInstanceState == null) binding.root.requestFocus()
        binding.documentTitleInput.doAfterTextChanged {
            draft.title = it?.toString().orEmpty()
            if (!importBusy && !exportBusy && draft.pendingPdf == null) showDraftStatus()
            updateActions()
        }
        binding.documentBodyInput.doAfterTextChanged {
            draft.body = it?.toString().orEmpty()
            if (!importBusy && !exportBusy && draft.pendingPdf == null) showDraftStatus()
            updateActions()
        }
        dictation = LocalDictation(this, { transcript ->
            binding.documentBodyInput.apply { append(if (text.isNullOrEmpty()) transcript else "\n$transcript") }
        }) { status ->
            dictationStatus = status
            if (!importBusy && !exportBusy && draft.pendingPdf == null) showStatus(status)
        }

        binding.documentBack.setOnClickListener { finish() }
        binding.documentDictate.setOnClickListener {
            performFeedback(it)
            microphone.launch(Manifest.permission.RECORD_AUDIO)
        }
        binding.documentImport.setOnClickListener {
            performFeedback(it)
            openText.launch(arrayOf("text/plain"))
        }
        binding.documentExport.setOnClickListener {
            performFeedback(it)
            prepareExport()
        }
        if (draft.pendingPdf == null) showDraftStatus()
        else showStatus(getString(R.string.studio_export_preparing))
        updateActions()
    }

    private fun prepareExport() {
        val title = draft.title.trim()
        val body = draft.body.trim()
        if (title.isEmpty() || body.isEmpty() || exportBusy || draft.pendingPdf != null) return
        exportBusy = true
        showStatus(getString(R.string.studio_export_preparing))
        updateActions()
        lifecycleScope.launch {
            try {
                draft.pendingPdf = withContext(Dispatchers.Default) { LocalPdfDocument.render(title, body) }
                val fileName = title.replace(Regex("[^\\p{L}\\p{N} _.-]"), "_").trim('.').take(90)
                createPdf.launch(fileName.ifBlank { "Jarvis document" } + ".pdf")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                draft.pendingPdf = null
                showStatus(getString(R.string.studio_export_failed))
            } finally {
                exportBusy = false
                updateActions()
            }
        }
    }

    private fun hasDraft() = draft.title.isNotBlank() && draft.body.isNotBlank()

    private fun showDraftStatus() = showStatus(
        getString(if (hasDraft()) R.string.studio_ready else R.string.studio_empty)
    )

    private fun showStatus(status: String) {
        if (binding.documentStatus.text.toString() != status) binding.documentStatus.text = status
    }

    private fun updateActions() {
        val idle = !importBusy && !exportBusy && draft.pendingPdf == null
        binding.documentImport.isEnabled = idle
        binding.documentExport.isEnabled = idle && hasDraft()
        binding.documentDictate.isEnabled = idle
    }

    private fun performFeedback(view: View) {
        if (JarvisApp.instance.preferences.hapticFeedbackEnabled) {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        }
    }

    override fun onStop() {
        if (::dictation.isInitialized) {
            dictation.close()
            if (dictationStatus == binding.documentStatus.text.toString()) showDraftStatus()
            dictationStatus = null
        }
        super.onStop()
    }
}
