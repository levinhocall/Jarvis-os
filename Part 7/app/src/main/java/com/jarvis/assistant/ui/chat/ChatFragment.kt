package com.jarvis.assistant.ui.chat

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.getSystemService
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.data.files.FileIntelligenceEngine
import com.jarvis.assistant.data.files.ProcessedAttachment
import com.jarvis.assistant.databinding.FragmentChatBinding
import com.jarvis.assistant.network.StandaloneTextChatClient
import com.jarvis.assistant.network.StandaloneTextChatProtocol
import com.jarvis.assistant.ui.directives.VoiceModeActivity
import com.jarvis.assistant.ui.home.MainActivity
import com.jarvis.assistant.ui.home.MainViewModel
import com.jarvis.assistant.ui.settings.ApiConnectionActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** In-memory draft survives configuration changes without persisting private text to disk. */
class ChatComposerState : ViewModel() {
    var draft: String = ""

    // In-process override for disposable UI fixtures; normal app launches use the real provider.
    internal var standaloneTextReplyOverride: (suspend (String) -> String)? = null
}

class ChatFragment : Fragment() {
    private var _binding: FragmentChatBinding? = null
    private val viewModel: MainViewModel get() = (requireActivity() as MainActivity).viewModel
    private var pendingAttachment: ProcessedAttachment? = null
    private var attachmentJob: Job? = null
    private var readyToSend = false
    private var textProviderConfigured = false
    private fun canSendStandaloneText() =
        textProviderConfigured || composerState.standaloneTextReplyOverride != null
    private var sendingText = false
    private val composerState by lazy { ViewModelProvider(requireActivity())[ChatComposerState::class.java] }

    /** Shared with the Home text entry. Only opens the keyboard, never the microphone. */
    fun focusComposer() {
        val input = _binding?.etMessageInput ?: return
        input.post {
            if (_binding?.etMessageInput !== input || !input.isShown) return@post
            input.requestFocus()
            input.context.getSystemService<InputMethodManager>()?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private val filePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null || _binding == null) return@registerForActivityResult
        attachmentJob?.cancel()
        attachmentJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                pendingAttachment = FileIntelligenceEngine.processFile(requireContext(), uri)
                renderAttachment()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("ChatFragment", "Unable to process selected attachment", error)
                Toast.makeText(requireContext(), R.string.phase2_chat_attach_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    private val chatAdapter = JarvisChatAdapter(
        onEditUserMessage = { text ->
            _binding?.etMessageInput?.let { input ->
                input.setText(text)
                input.setSelection(text.length)
                input.requestFocus()
                input.context.getSystemService<InputMethodManager>()?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    )

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return FragmentChatBinding.inflate(inflater, container, false).also { _binding = it }.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val b = _binding ?: return
        ViewCompat.setAccessibilityHeading(b.tvChatTitle, true)
        val layout = LinearLayoutManager(requireContext()).apply { stackFromEnd = true }
        b.rvChatMessages.layoutManager = layout
        b.rvChatMessages.adapter = chatAdapter
        b.rvChatMessages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = renderJump()
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) = renderJump()
        })
        b.chatLatest.setOnClickListener {
            if (chatAdapter.itemCount > 0) b.rvChatMessages.smoothScrollToPosition(chatAdapter.itemCount - 1)
        }
        b.etMessageInput.setText(composerState.draft)
        b.etMessageInput.setSelection(b.etMessageInput.length())
        b.etMessageInput.doAfterTextChanged { text ->
            composerState.draft = text?.toString().orEmpty()
            refreshComposer()
        }
        b.btnSendMessage.setOnClickListener { sendMessage() }
        b.btnChatNew.setOnClickListener { confirmNewChat() }
        b.btnChatMenu.setOnClickListener {
            if (!parentFragmentManager.isStateSaved &&
                parentFragmentManager.findFragmentByTag(ChatHistoryBottomSheet.TAG) == null
            ) ChatHistoryBottomSheet.newInstance().show(parentFragmentManager, ChatHistoryBottomSheet.TAG)
        }
        b.btnChatProviderSetup.setOnClickListener {
            startActivity(Intent(requireContext(), ApiConnectionActivity::class.java))
        }
        b.btnChatVoice.setOnClickListener { openVoiceMode() }
        b.btnChatConnect.setOnClickListener { openVoiceMode() }
        b.btnAttach.setOnClickListener {
            try {
                filePicker.launch("*/*")
            } catch (_: android.content.ActivityNotFoundException) {
                Toast.makeText(requireContext(), R.string.phase2_chat_attach_error, Toast.LENGTH_SHORT).show()
            }
        }
        b.chatRemoveAttachment.setOnClickListener {
            attachmentJob?.cancel()
            pendingAttachment = null
            renderAttachment()
        }

        renderAttachment()
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(JarvisConversationService.isSessionOn, JarvisConversationService.connectionStatus) { active, status ->
                        active && status == "LIVE"
                    }.collect {
                        readyToSend = it
                        refreshComposer()
                    }
                }
                launch {
                    viewModel.chatTurns.collect { turns ->
                        // Only follow live messages if the user was already following the bottom.
                        val follow = chatAdapter.itemCount == 0 ||
                            (!b.rvChatMessages.canScrollVertically(1) &&
                                b.rvChatMessages.scrollState != RecyclerView.SCROLL_STATE_DRAGGING)
                        b.chatEmpty.isVisible = turns.isEmpty()
                        b.rvChatMessages.isVisible = turns.isNotEmpty()
                        b.tvChatTitle.setText(if (turns.isEmpty()) R.string.phase2_chat_new else R.string.phase2_chat_title)
                        chatAdapter.submitList(turns) {
                            if (_binding !== b) return@submitList
                            if (follow && turns.isNotEmpty() &&
                                b.rvChatMessages.scrollState != RecyclerView.SCROLL_STATE_DRAGGING
                            ) layout.scrollToPosition(turns.lastIndex)
                            b.rvChatMessages.post { renderJump() }
                        }
                    }
                }
            }
        }
    }

    private fun renderAttachment() {
        val b = _binding ?: return
        val attachment = pendingAttachment
        b.chatAttachmentRow.isVisible = attachment != null
        if (attachment != null) {
            val label = if (attachment.hasPromptInjection) R.string.phase2_chat_attachment_cleaned
            else R.string.phase2_chat_attachment_name
            b.chatAttachment.text = getString(label, attachment.fileName)
        }
        refreshComposer()
    }

    private fun refreshComposer() {
        val b = _binding ?: return
        val hasContent = !b.etMessageInput.text.isNullOrBlank() || pendingAttachment != null
        val hasTextProvider = canSendStandaloneText()
        val standaloneAvailable = hasTextProvider && pendingAttachment == null
        b.btnChatProviderSetup.isVisible = !hasTextProvider && !readyToSend && !sendingText
        val showConnect = hasContent && !readyToSend && !standaloneAvailable && !sendingText
        b.tvChatSubtitle.isVisible = !readyToSend || sendingText
        b.tvChatSubtitle.setText(when {
            sendingText -> R.string.phase2_chat_text_sending
            standaloneAvailable -> R.string.phase2_chat_text_ready
            pendingAttachment != null -> R.string.phase2_chat_attachment_live
            else -> R.string.phase2_chat_offline
        })
        b.btnChatVoice.isVisible = !showConnect
        b.btnChatConnect.isVisible = showConnect
        b.btnChatVoice.isEnabled = !sendingText
        b.btnChatNew.isEnabled = !sendingText
        b.btnChatMenu.isEnabled = !sendingText
        b.btnAttach.isEnabled = !sendingText
        b.btnSendMessage.isEnabled = hasContent && !sendingText && (readyToSend || standaloneAvailable)
        b.btnSendMessage.alpha = if (b.btnSendMessage.isEnabled) 1f else 0.50f
    }

    override fun onResume() {
        super.onResume()
        val preferences = JarvisApp.instance.preferences
        textProviderConfigured = preferences.apiKey.isNotBlank() ||
            preferences.getApiKeyPool("gemini").any { it.key.isNotBlank() }
        refreshComposer()
    }

    private fun openVoiceMode() {
        // Navigation alone never starts voice capture or sends the retained draft.
        startActivity(Intent(requireContext(), VoiceModeActivity::class.java))
    }

    private fun sendMessage() {
        val b = _binding ?: return
        val text = b.etMessageInput.text?.toString()?.trim().orEmpty()
        val attachment = pendingAttachment
        if (sendingText || (text.isBlank() && attachment == null)) return
        // Opening Chat or composing text must never start the microphone.
        if (!JarvisConversationService.isServiceRunning() ||
            JarvisConversationService.connectionStatus.value != "LIVE"
        ) {
            readyToSend = false
            if (attachment == null && canSendStandaloneText()) sendStandaloneText(text)
            else refreshComposer()
            return
        }
        val payload = attachment?.let { "[FILE: ${it.fileName}]\n${it.summary}\n\n$text".trim() } ?: text
        val label = text.ifEmpty { getString(R.string.phase2_chat_attachment_name, checkNotNull(attachment).fileName) }
        if (!JarvisConversationService.sendTextMessage(payload, label)) {
            Toast.makeText(requireContext(), R.string.phase2_chat_send_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        pendingAttachment = null
        b.etMessageInput.text?.clear()
        renderAttachment()
    }

    private fun sendStandaloneText(text: String) {
        if (text.length > StandaloneTextChatProtocol.MAX_INPUT_CHARS) {
            Toast.makeText(requireContext(), R.string.phase2_chat_text_too_long, Toast.LENGTH_SHORT).show()
            return
        }
        val b = _binding ?: return
        val app = JarvisApp.instance
        // Leave the current draft in place until both the network reply and local history write succeed.
        val draft = composerState.draft
        val fixtureReply = composerState.standaloneTextReplyOverride
        sendingText = true
        refreshComposer()
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    val repository = app.conversationRepository
                    val sessionId = repository.prepareTextChatSession()
                    val reply = if (fixtureReply == null) StandaloneTextChatClient(app.preferences).reply(text)
                    else fixtureReply(text)
                    repository.appendTextChatTurn(sessionId, text, reply)
                }
                if (_binding !== b) return@launch
                if (saved) {
                    if (composerState.draft == draft) b.etMessageInput.text?.clear()
                } else {
                    Toast.makeText(requireContext(), R.string.phase2_chat_text_session_changed, Toast.LENGTH_LONG).show()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (_binding === b) {
                    Toast.makeText(requireContext(), R.string.phase2_chat_text_failed, Toast.LENGTH_LONG).show()
                }
            } finally {
                if (_binding === b) {
                    sendingText = false
                    refreshComposer()
                }
            }
        }
    }

    private fun renderJump() {
        val b = _binding ?: return
        b.chatLatest.isVisible = b.rvChatMessages.isVisible && b.rvChatMessages.canScrollVertically(1)
    }

    private fun confirmNewChat() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.phase2_chat_new)
            .setMessage(R.string.phase2_chat_confirm_new)
            .setPositiveButton(R.string.phase2_chat_new) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) { JarvisApp.instance.conversationRepository.startNewSession("New Chat") }
                        attachmentJob?.cancel()
                        pendingAttachment = null
                        _binding?.etMessageInput?.text?.clear()
                        renderAttachment()
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Toast.makeText(requireContext(), R.string.phase2_chat_new_error, Toast.LENGTH_LONG).show()
                        Log.e("ChatFragment", "Could not start a fresh structured conversation", error)
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onDestroyView() {
        _binding?.rvChatMessages?.adapter = null
        _binding = null
        sendingText = false
        super.onDestroyView()
    }
}
