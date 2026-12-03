package com.jarvis.assistant.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.jarvis.assistant.R
import com.jarvis.assistant.data.model.ChatTurn
import com.jarvis.assistant.databinding.ItemNairaChatMessageBinding

class JarvisChatAdapter(
    private val onEditUserMessage: ((String) -> Unit)? = null
) : ListAdapter<ChatTurn, JarvisChatAdapter.MessageViewHolder>(DiffCallback) {

    companion object DiffCallback : DiffUtil.ItemCallback<ChatTurn>() {
        override fun areItemsTheSame(oldItem: ChatTurn, newItem: ChatTurn): Boolean = oldItem.id == newItem.id
        override fun areContentsTheSame(oldItem: ChatTurn, newItem: ChatTurn): Boolean = oldItem == newItem
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MessageViewHolder {
        val binding = ItemNairaChatMessageBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return MessageViewHolder(binding)
    }

    override fun onBindViewHolder(holder: MessageViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class MessageViewHolder(
        private val binding: ItemNairaChatMessageBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(turn: ChatTurn) {
            val context = binding.root.context

            // User Bubble
            if (turn.userTranscript.isNotBlank()) {
                binding.layoutUserContainer.visibility = View.VISIBLE
                binding.tvUserMessage.text = turn.userTranscript

                binding.btnUserCopy.setOnClickListener {
                    copyToClipboard(context, "User message", turn.userTranscript)
                }

                binding.btnUserEdit.setOnClickListener {
                    onEditUserMessage?.invoke(turn.userTranscript)
                }
            } else {
                binding.layoutUserContainer.visibility = View.GONE
            }

            // Assistant Bubble
            if (turn.jarvisResponse.isNotBlank()) {
                binding.layoutAssistantContainer.visibility = View.VISIBLE
                binding.tvAssistantMessage.text = formatAssistantMessage(context, turn.jarvisResponse)

                binding.btnAssistantCopy.setOnClickListener {
                    copyToClipboard(context, "Jarvis response", turn.jarvisResponse)
                }
            } else {
                binding.layoutAssistantContainer.visibility = View.GONE
            }
        }

        private fun formatAssistantMessage(context: Context, source: String): CharSequence {
            val parsed = ChatMarkdown.render(source)
            if (parsed.spans.isEmpty()) return parsed.text
            val output = SpannableString(parsed.text)
            val codeSurface = MaterialColors.getColor(context, R.attr.themeCardBg, android.graphics.Color.TRANSPARENT)
            for (tag in parsed.spans) {
                fun applySpan(span: Any) = output.setSpan(span, tag.start, tag.end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                when (tag.kind) {
                    ChatMarkdown.Kind.HEADING -> {
                        applySpan(StyleSpan(Typeface.BOLD))
                        applySpan(RelativeSizeSpan(if (tag.level <= 2) 1.18f else 1.06f))
                    }
                    ChatMarkdown.Kind.INLINE_CODE, ChatMarkdown.Kind.FENCED_CODE -> {
                        applySpan(TypefaceSpan("monospace"))
                        applySpan(BackgroundColorSpan(codeSurface))
                    }
                }
            }
            return output
        }

        private fun copyToClipboard(context: Context, label: String, text: String) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText(label, text)
            clipboard.setPrimaryClip(clip)
            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
        }
    }
}
