package com.jarvis.assistant.ui.directives

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.jarvis.assistant.R
import com.jarvis.assistant.data.tasks.PrivateStorageReadiness
import com.jarvis.assistant.data.tasks.PrivateTask
import com.jarvis.assistant.data.tasks.PrivateTaskClient
import com.jarvis.assistant.data.tasks.PrivateTaskClientException
import java.io.IOException
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

/** Opt-in private-server diagnostic only. No network call on entry, and the token is never saved. */
class PrivateTasksActivity : DirectiveActivity() {
    private lateinit var origin: EditText
    private lateinit var token: EditText
    private lateinit var taskId: EditText
    private lateinit var status: TextView
    private val buttons = mutableListOf<MaterialButton>()
    private val defaultState by lazy { getSharedPreferences("private_task_diagnostic", Context.MODE_PRIVATE) }
    internal var fixtureState: android.content.SharedPreferences? = null
    internal var clientFactory: (String) -> PrivateTaskClient = { PrivateTaskClient(it) }
    private val state get() = fixtureState ?: defaultState

    override fun onCreate(stateBundle: Bundle?) {
        super.onCreate(stateBundle)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        heading(getString(R.string.private_tasks_title))
        label(getString(R.string.private_tasks_scope))
        origin = input(getString(R.string.private_tasks_origin), 1).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(state.getString("pending_origin", null)
                .takeIf { state.contains("pending_key") }
                ?: state.getString("origin", null).orEmpty())
        }
        token = input(getString(R.string.private_tasks_token), 1).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        taskId = input(getString(R.string.private_tasks_id), 1).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(state.getString("task_id", null).orEmpty())
        }
        status = label(getString(
            if (state.contains("pending_key")) R.string.private_tasks_recovery_pending else R.string.private_tasks_ready,
        )).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        buttons += action(getString(R.string.private_storage_check)) {
            execute { client, bearer, _, _ ->
                val message = when (client.checkStorageReadiness(bearer)) {
                    PrivateStorageReadiness.READABLE -> R.string.private_storage_readable
                    PrivateStorageReadiness.NOT_READY -> R.string.private_storage_not_ready
                }
                status.setText(message)
            }
        }
        buttons += action(getString(R.string.private_tasks_submit)) {
            execute { client, bearer, host, _ ->
                val existing = state.getString("pending_key", null)
                if (existing != null && !PrivateTaskClient.sameOrigin(state.getString("pending_origin", null), host)) {
                    status.setText(R.string.private_tasks_recovery_other_origin)
                    return@execute
                }
                val key = existing ?: UUID.randomUUID().toString()
                // An uncertain HTTP result must not create another job on the same button retry.
                val saved = savePendingRequest(host, key)
                if (!saved) {
                    status.text = getString(R.string.private_tasks_save_failed)
                    return@execute
                }
                val task = client.submitHealthCheck(bearer, key)
                taskId.setText(task.id)
                if (saveAcknowledgedTask(host, task.id)) render(task)
                else status.setText(R.string.private_tasks_ack_write_failed)
            }
        }
        buttons += action(getString(R.string.private_tasks_check)) {
            execute { client, bearer, host, id ->
                if (!canUseTaskOrigin(host, id)) return@execute
                val task = client.getTask(bearer, id)
                remember(host, task)
                render(task)
            }
        }
        buttons += action(getString(R.string.private_tasks_cancel)) {
            execute { client, bearer, host, id ->
                if (!canUseTaskOrigin(host, id)) return@execute
                val result = client.cancelTask(bearer, id)
                remember(host, result.task)
                status.text = getString(
                    if (result.cancelled) R.string.private_tasks_cancelled else R.string.private_tasks_cancel_not_applied,
                    result.task.status.name.lowercase(Locale.ROOT),
                )
            }
        }
        buttons += action(getString(R.string.private_tasks_discard_key)) {
            if (!state.contains("pending_key")) {
                status.setText(R.string.private_tasks_no_pending)
                return@action
            }
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.private_tasks_discard_key)
                .setMessage(R.string.private_tasks_discard_warning)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.private_tasks_discard_confirm) { _, _ -> discardRecoveryKey() }
                .show()
        }
    }

    private fun execute(operation: suspend (PrivateTaskClient, String, String, String) -> Unit) {
        val host = origin.text?.toString()?.trim().orEmpty()
        val bearer = token.text?.toString()?.trim().orEmpty()
        val id = taskId.text?.toString()?.trim().orEmpty()
        lifecycleScope.launch {
            buttons.forEach { it.isEnabled = false }
            status.text = getString(R.string.private_tasks_contacting)
            try {
                val client = clientFactory(host)
                operation(client, bearer, client.serverOrigin, id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IllegalArgumentException) {
                status.text = getString(R.string.private_tasks_input_invalid)
            } catch (error: PrivateTaskClientException) {
                status.text = if (error.ownerTokenRejected) {
                    getString(R.string.private_tasks_owner_token_rejected)
                } else {
                    error.message ?: getString(R.string.private_tasks_contact_failed)
                }
            } catch (_: IOException) {
                status.text = getString(R.string.private_tasks_contact_failed)
            } finally {
                buttons.forEach { it.isEnabled = true }
            }
        }
    }

    // A successful disk write is required before sending; KTX edit returns Unit.
    @SuppressLint("UseKtx")
    private suspend fun savePendingRequest(host: String, key: String): Boolean =
        withContext(Dispatchers.IO) {
            state.edit().putString("pending_origin", host).putString("pending_key", key).commit()
        }

    // Record the acknowledged task ID and clear recovery in one durable transition.
    @SuppressLint("UseKtx")
    private suspend fun saveAcknowledgedTask(host: String, id: String): Boolean =
        withContext(Dispatchers.IO) {
            state.edit().putString("origin", host).putString("task_id", id)
                .remove("pending_origin").remove("pending_key").commit()
        }

    @SuppressLint("UseKtx") // Report discard only if SharedPreferences confirms the disk write.
    private fun discardRecoveryKey() {
        lifecycleScope.launch {
            buttons.forEach { it.isEnabled = false }
            try {
                val discarded = withContext(Dispatchers.IO) {
                    state.edit().remove("pending_key").remove("pending_origin").commit()
                }
                status.setText(if (discarded) R.string.private_tasks_discarded else R.string.private_tasks_discard_failed)
            } finally {
                buttons.forEach { it.isEnabled = true }
            }
        }
    }

    private fun canUseTaskOrigin(host: String, id: String): Boolean {
        if (id == state.getString("task_id", null) &&
            !PrivateTaskClient.sameOrigin(state.getString("origin", null), host)
        ) {
            status.setText(R.string.private_tasks_saved_task_other_origin)
            return false
        }
        return true
    }

    private fun remember(host: String, task: PrivateTask) {
        state.edit { putString("origin", host); putString("task_id", task.id) }
        taskId.setText(task.id)
    }

    private fun render(task: PrivateTask) {
        status.text = if (task.databaseReadable) {
            getString(R.string.private_tasks_database_readable)
        } else {
            getString(R.string.private_tasks_status_value, task.status.name.lowercase(Locale.ROOT))
        }
    }

    override fun onStop() {
        if (::token.isInitialized) token.text?.clear()
        super.onStop()
    }
}
