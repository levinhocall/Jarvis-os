package com.jarvis.assistant.ui.notification

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.automation.notification.JarvisNotificationListenerService
import com.jarvis.assistant.automation.notification.NotificationPrivacyFilter
import com.jarvis.assistant.core.diagnostics.StorageHealth
import com.jarvis.assistant.data.memory.MemoryDatabase
import com.jarvis.assistant.data.notification.NotificationHistoryEntity
import com.jarvis.assistant.databinding.ActivityNotificationHistoryBinding
import com.jarvis.assistant.databinding.HeaderNotificationHistoryBinding
import com.jarvis.assistant.databinding.ItemNotificationHistoryBinding
import com.jarvis.assistant.util.ThemeManager
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** User-controlled, encrypted notification history. Persistence is opt-in and disabled by default. */
class NotificationHistoryActivity : AppCompatActivity() {
    private lateinit var header: HeaderNotificationHistoryBinding
    private val storageErrors = CoroutineExceptionHandler { _, error ->
        val message = StorageHealth.record(error)
        runOnUiThread { if (::header.isInitialized) header.notificationHistoryStatus.text = message }
    }
    private val notificationAdapter = NotificationAdapter()
    private val query = MutableStateFlow("")
    private val unreadOnly = MutableStateFlow(false)
    private var historyJob: Job? = null
    private var accessAllowed = false
    private var updatingSwitch = false
    private var clearingAfterDisable = false
    private val pendingCredentialCleanup = mutableSetOf<String>()
    private val preferences get() = JarvisApp.instance.preferences

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val binding = ActivityNotificationHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        val list = binding.notificationHistoryList
        header = HeaderNotificationHistoryBinding.inflate(layoutInflater, list, false)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = ConcatAdapter(HeaderAdapter(), notificationAdapter)

        ViewCompat.setAccessibilityHeading(binding.notificationHistoryTitle, true)
        binding.notificationHistoryBack.setOnClickListener { finish() }
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.updatePadding(left = safe.left, top = safe.top, right = safe.right, bottom = maxOf(safe.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(binding.root)

        updateSaveSwitch(preferences.notificationHistoryEnabled)
        header.notificationHistorySaveSwitch.setOnCheckedChangeListener { _, enabled ->
            if (!updatingSwitch) {
                if (enabled) {
                    preferences.notificationHistoryEnabled = true
                    observeHistory()
                } else {
                    // Keep the control consistent with persisted opt-in until deletion is confirmed.
                    updateSaveSwitch(true)
                    confirmDisable()
                }
            }
        }
        header.notificationHistoryAccessSettings.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        header.notificationHistorySearch.doAfterTextChanged { query.value = it?.toString().orEmpty().trim() }
        header.notificationHistoryFilter.setOnCheckedChangeListener { _, id ->
            unreadOnly.value = id == R.id.notificationHistoryUnread
        }
        header.notificationHistoryMarkAll.setOnClickListener {
            lifecycleScope.launch(Dispatchers.IO + storageErrors) {
                MemoryDatabase.getReadyInstance(applicationContext).notificationHistoryDao().markAllRead()
            }
        }
        header.notificationHistoryClear.setOnClickListener { confirmClear() }
        refreshAccess()
        observeHistory()
    }

    override fun onResume() {
        super.onResume()
        if (refreshAccess()) observeHistory()
    }

    private fun refreshAccess(): Boolean {
        val component = ComponentName(this, JarvisNotificationListenerService::class.java)
        val allowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(component) == true
        } else {
            Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
                .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == component }
        }
        val changed = allowed != accessAllowed
        accessAllowed = allowed
        header.notificationHistoryAccessStatus.setText(
            if (allowed) R.string.notification_history_access_on else R.string.notification_history_access_off
        )
        header.notificationHistoryAccessExplanation.isVisible = !allowed
        return changed
    }

    private fun updateSaveSwitch(checked: Boolean) {
        updatingSwitch = true
        header.notificationHistorySaveSwitch.isChecked = checked
        updatingSwitch = false
    }

    private fun confirmDisable() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.notification_history_disable_title)
            .setMessage(R.string.notification_history_disable_body)
            .setNegativeButton(R.string.notification_history_keep, null)
            .setPositiveButton(R.string.notification_history_disable) { _, _ ->
                preferences.notificationHistoryEnabled = false
                updateSaveSwitch(false)
                clearingAfterDisable = true
                header.notificationHistorySaveSwitch.isEnabled = false
                observeHistory()
                lifecycleScope.launch(storageErrors) {
                    var cleared = false
                    try {
                        withContext(Dispatchers.IO) {
                            MemoryDatabase.getReadyInstance(applicationContext).notificationHistoryDao().clearAll()
                        }
                        cleared = true
                    } finally {
                        clearingAfterDisable = false
                        header.notificationHistorySaveSwitch.isEnabled = true
                        if (cleared) observeHistory()
                    }
                }
            }.show()
    }

    private fun confirmClear() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.notification_history_clear_title)
            .setMessage(R.string.notification_history_clear_body)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.notification_history_clear) { _, _ ->
                lifecycleScope.launch(Dispatchers.IO + storageErrors) {
                    MemoryDatabase.getReadyInstance(applicationContext).notificationHistoryDao().clearAll()
                }
            }.show()
    }

    private fun observeHistory() {
        historyJob?.cancel()
        val enabled = preferences.notificationHistoryEnabled
        header.notificationHistoryControls.isVisible = enabled
        if (!enabled) {
            notificationAdapter.submitList(emptyList())
            header.notificationHistoryStatus.setText(
                if (clearingAfterDisable) R.string.notification_history_clearing else R.string.notification_history_off
            )
            return
        }
        header.notificationHistoryStatus.setText(R.string.notification_history_waiting)
        historyJob = lifecycleScope.launch(storageErrors) {
            val dao = withContext(Dispatchers.IO) {
                MemoryDatabase.getReadyInstance(applicationContext).notificationHistoryDao()
            }
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(dao.observeRecent(), dao.observeUnread(), query, unreadOnly) { recent, unread, search, onlyUnread ->
                    HistoryFrame(recent, unread, search, onlyUnread)
                }.collectLatest { frame -> render(frame) }
            }
        }
    }

    private data class HistoryFrame(
        val recent: List<NotificationHistoryEntity>,
        val unread: List<NotificationHistoryEntity>,
        val search: String,
        val unreadOnly: Boolean
    )

    private suspend fun render(frame: HistoryFrame) {
        val (visible, unsafe, hasStored, hasUnread) = withContext(Dispatchers.Default) {
            val (safe, unsafe) = (frame.recent + frame.unread).distinct().partition {
                !NotificationPrivacyFilter.sanitize(it.sender, it.message).containsCredential
            }
            val safeRows = safe.toHashSet()
            val candidates = if (frame.unreadOnly) frame.unread else frame.recent
            val visible = candidates.filter {
                it in safeRows && (frame.search.isBlank() ||
                    "${it.packageName} ${it.sender} ${it.message}".contains(frame.search, ignoreCase = true))
            }
            HistoryResult(visible, unsafe, safe.isNotEmpty(), frame.unread.any { it in safeRows })
        }
        notificationAdapter.submitList(visible)
        header.notificationHistoryMarkAll.isEnabled = hasUnread
        header.notificationHistoryClear.isEnabled = hasStored
        for (item in unsafe) {
            if (pendingCredentialCleanup.add(item.id)) lifecycleScope.launch(Dispatchers.IO + storageErrors) {
                try { MemoryDatabase.getReadyInstance(applicationContext).notificationHistoryDao().delete(item.id) }
                finally { withContext(Dispatchers.Main) { pendingCredentialCleanup.remove(item.id) } }
            }
        }
        header.notificationHistoryStatus.text = when {
            visible.isNotEmpty() -> resources.getQuantityString(
                if (frame.unreadOnly) R.plurals.notification_history_unread_count else R.plurals.notification_history_saved_count,
                visible.size, visible.size
            )
            !hasStored && !accessAllowed -> getString(R.string.notification_history_none_access)
            !hasStored -> getString(R.string.notification_history_none)
            frame.search.isNotBlank() -> getString(R.string.notification_history_no_match)
            else -> getString(R.string.notification_history_no_unread)
        }
    }

    private data class HistoryResult(
        val visible: List<NotificationHistoryEntity>,
        val unsafe: List<NotificationHistoryEntity>,
        val hasStored: Boolean,
        val hasUnread: Boolean
    )

    private inner class HeaderAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
            object : RecyclerView.ViewHolder(header.root) {}
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
    }

    private inner class NotificationAdapter :
        ListAdapter<NotificationHistoryEntity, NotificationHolder>(
            object : DiffUtil.ItemCallback<NotificationHistoryEntity>() {
                override fun areItemsTheSame(a: NotificationHistoryEntity, b: NotificationHistoryEntity) = a.id == b.id
                override fun areContentsTheSame(a: NotificationHistoryEntity, b: NotificationHistoryEntity) = a == b
            }
        ) {
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): NotificationHolder =
            NotificationHolder(ItemNotificationHistoryBinding.inflate(layoutInflater, parent, false))
        override fun onBindViewHolder(holder: NotificationHolder, position: Int) = holder.bind(getItem(position))
    }

    private inner class NotificationHolder(private val row: ItemNotificationHistoryBinding) : RecyclerView.ViewHolder(row.root) {
        fun bind(item: NotificationHistoryEntity) {
            val time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(item.timestamp))
            row.notificationRowSender.text = item.sender.ifBlank { item.packageName }
            row.notificationRowBody.text = item.message
            row.notificationRowBody.isVisible = item.message.isNotBlank()
            row.notificationRowDetails.text = getString(R.string.notification_history_row_details, time, item.packageName)
            row.notificationRowReadStatus.setText(if (item.isRead) R.string.notification_history_read else R.string.notification_history_unread)
            row.root.setOnClickListener(if (item.isRead) null else android.view.View.OnClickListener {
                lifecycleScope.launch(Dispatchers.IO + storageErrors) {
                    MemoryDatabase.getReadyInstance(applicationContext).notificationHistoryDao().markRead(item.id)
                }
            })
            row.root.isClickable = !item.isRead
            row.root.isFocusable = !item.isRead
            ViewCompat.setScreenReaderFocusable(row.root, true)
        }
    }
}
