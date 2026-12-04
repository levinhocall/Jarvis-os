package com.jarvis.assistant.ui.chat

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.jarvis.assistant.data.chat.ConversationTurnMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.databinding.SheetChatHistoryBinding

class ChatHistoryBottomSheet : BottomSheetDialogFragment() {

    private var _binding: SheetChatHistoryBinding? = null
    private val binding get() = _binding!!
    private val adapter = ChatAdapter()
    private val search = MutableStateFlow("")
    private var lastRenderedQuery: String? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = SheetChatHistoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.rvChatHistory.layoutManager = LinearLayoutManager(requireContext()).apply {
            stackFromEnd = true
        }
        binding.rvChatHistory.adapter = adapter
        lastRenderedQuery = null
        ViewCompat.setAccessibilityHeading(binding.chatHistoryTitle, true)
        binding.chatHistorySearch.doAfterTextChanged { search.value = it.toString().trim() }

        val conversationRepository = JarvisApp.instance.conversationRepository
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                val recent = conversationRepository.getRecentMessagesFlow()
                combine(recent, search) { messages, query ->
                    val turns = ConversationTurnMapper.toTurns(messages.reversed())
                    Triple(query, turns.isEmpty(), ChatHistoryFilter.matching(turns, query))
                }.flowOn(Dispatchers.Default).collect { (query, emptyHistory, turns) ->
                    updateList(query, emptyHistory, turns)
                }
            }
        }

        binding.btnClearHistory.setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle(R.string.phase2_chat_clear_title)
                .setMessage(R.string.phase2_chat_clear_explainer)
                .setPositiveButton(R.string.clear_history) { _, _ ->
                    viewLifecycleOwner.lifecycleScope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                conversationRepository.clearAllConversationData {
                                    JarvisApp.instance.chatRepository.clearHistory()
                                }
                            }
                        }.onFailure { error ->
                            android.util.Log.e(TAG, "Could not clear Room conversation history", error)
                            android.widget.Toast.makeText(
                                requireContext(),
                                R.string.phase2_chat_clear_error,
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun updateList(
        query: String,
        emptyHistory: Boolean,
        turns: List<com.jarvis.assistant.data.model.ChatTurn>
    ) {
        val openedOrQueryChanged = query != lastRenderedQuery
        lastRenderedQuery = query
        val wasAtLatest = !binding.rvChatHistory.canScrollVertically(1)
        binding.tvEmptyHistory.setText(
            if (emptyHistory) R.string.no_history else R.string.phase2_chat_history_no_matches
        )
        binding.btnClearHistory.visibility = if (emptyHistory) View.GONE else View.VISIBLE
        binding.tvEmptyHistory.visibility = if (turns.isEmpty()) View.VISIBLE else View.GONE
        binding.rvChatHistory.visibility = if (turns.isEmpty()) View.GONE else View.VISIBLE
        adapter.submitList(turns) {
            if (turns.isNotEmpty() && (openedOrQueryChanged || wasAtLatest)) {
                _binding?.rvChatHistory?.scrollToPosition(turns.lastIndex)
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "ChatHistoryBottomSheet"
        fun newInstance() = ChatHistoryBottomSheet()
    }
}
