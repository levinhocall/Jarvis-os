package com.jarvis.assistant.ui.directives

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.EditText
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.automation.macro.CompiledMacro
import com.jarvis.assistant.automation.macro.MacroCompiler
import com.jarvis.assistant.automation.macro.VerifiedNavigationDraft
import com.jarvis.assistant.automation.macro.SavedWorkflow
import com.jarvis.assistant.automation.mission.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MissionDeskActivity : DirectiveActivity() {
    private val workflows get() = (application as JarvisApp).preferences.savedWorkflows

    private fun handleWorkflowShortcut(intent: Intent) {
        val id = intent.getStringExtra(EXTRA_REVIEW_WORKFLOW)
        val libraryRequested = intent.getBooleanExtra(EXTRA_SHOW_LIBRARY, false)
        intent.removeExtra(EXTRA_REVIEW_WORKFLOW)
        intent.removeExtra(EXTRA_SHOW_LIBRARY)
        if (id != null) lifecycleScope.launch(failures) {
            val saved = withContext(Dispatchers.IO) { workflows.list().singleOrNull { it.id == id } }
            if (saved != null) reviewWorkflow(saved.json, saved)
            else notice(getString(R.string.workflow_missing))
        } else if (libraryRequested) showSavedWorkflows()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWorkflowShortcut(intent)
    }

    companion object {
        private const val EXTRA_REVIEW_WORKFLOW = "review_workflow"
        private const val EXTRA_SHOW_LIBRARY = "show_workflow_library"

        internal fun reviewIntent(context: Context, id: String) = Intent(context, MissionDeskActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_REVIEW_WORKFLOW, id)

        internal fun libraryIntent(context: Context) = Intent(context, MissionDeskActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_SHOW_LIBRARY, true)
    }

    private fun showWorkflowEditor(saved: SavedWorkflow? = null) {
        val editor = EditText(this).apply {
            minLines = 6; maxLines = 12; isSaveEnabled = false
            hint = getString(R.string.workflow_input_hint)
            contentDescription = getString(R.string.workflow_editor)
            filters = arrayOf(android.text.InputFilter.LengthFilter(32_768))
            setText(saved?.json ?: getString(R.string.macro_example_json))
        }
        MaterialAlertDialogBuilder(this).setTitle(R.string.workflow_editor)
            .setView(editor).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.workflow_review) { _, _ -> reviewWorkflow(editor.text.toString(), saved) }
            .show()
    }

    private fun reviewWorkflow(json: String, saved: SavedWorkflow?, saveOnly: Boolean = false) = lifecycleScope.launch(failures) {
        val plan = withContext(Dispatchers.Default) { runCatching { MacroCompiler.compile(json) }.getOrNull() }
        if (plan == null) {
            notice(getString(R.string.workflow_invalid))
            return@launch
        }
        val preview = plan.steps.joinToString("\n\n") { step ->
            step.title + "\n" + step.parameters.entries.joinToString("\n") { "${it.key}: ${it.value}" }
        }
        val review = MaterialAlertDialogBuilder(this@MissionDeskActivity).setTitle(plan.name)
            .setMessage(getString(R.string.workflow_review_steps, preview))
            .setNegativeButton(android.R.string.cancel, null)
        if (saveOnly) {
            review.setPositiveButton(R.string.workflow_save) { _, _ -> saveWorkflow(json, saved) }
        } else {
            review.setPositiveButton(R.string.workflow_start) { _, _ -> startWorkflow(plan) }
            if (saved?.json != json) review.setNeutralButton(R.string.workflow_save) { _, _ -> saveWorkflow(json, saved) }
        }
        review.show()
    }

    private fun reviewVerifiedNavigation() {
        val mission = MissionEngine.activeMission.value
        val packages = mission?.let { VerifiedNavigationDraft.packages(it, packageName) }
        if (packages == null) {
            notice(getString(R.string.workflow_capture_unavailable))
            return
        }
        val name = EditText(this).apply {
            isSaveEnabled = false
            isSingleLine = true
            hint = getString(R.string.workflow_name)
            filters = arrayOf(android.text.InputFilter.LengthFilter(160))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.workflow_capture)
            .setMessage(R.string.workflow_capture_explanation)
            .setView(name)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.workflow_review) { _, _ ->
                val title = name.text.toString().trim()
                if (title.isBlank()) notice(getString(R.string.workflow_name_and_steps))
                else reviewWorkflow(VerifiedNavigationDraft.json(title, packages), null, saveOnly = true)
            }.show()
    }

    private fun startWorkflow(plan: CompiledMacro) = lifecycleScope.launch(failures) {
        val mission = MissionEngine.startPreparedMission(applicationContext, plan.name, steps = plan.steps,
            userConstraints = listOf("Execute the reviewed JSON steps only; never invent missing steps."))
        if (mission.status == MissionOverallStatus.FAILED) {
            notice(mission.outcomeSummary ?: getString(R.string.mission_start_failed))
        }
    }

    private fun saveWorkflow(json: String, saved: SavedWorkflow?) = lifecycleScope.launch(failures) {
        val result = withContext(Dispatchers.IO) { runCatching { workflows.save(json, saved) } }
        val message = when (val error = result.exceptionOrNull()) {
            null -> getString(R.string.workflow_saved)
            is IllegalArgumentException -> error.message ?: getString(R.string.workflow_library_unavailable)
            else -> getString(R.string.workflow_library_unavailable)
        }
        notice(message)
    }

    private fun showSavedWorkflows() = lifecycleScope.launch(failures) {
        val items = withContext(Dispatchers.IO) { runCatching { workflows.list() }.getOrNull() }
        if (items.isNullOrEmpty()) {
            notice(getString(if (items == null) R.string.workflow_library_unavailable else R.string.workflow_library_empty))
            return@launch
        }
        MaterialAlertDialogBuilder(this@MissionDeskActivity).setTitle(R.string.workflow_library)
            .setItems(items.map { it.name }.toTypedArray()) { _, index ->
                val saved = items[index]
                MaterialAlertDialogBuilder(this@MissionDeskActivity).setTitle(saved.name)
                    .setItems(arrayOf(getString(R.string.workflow_review), getString(R.string.workflow_edit), getString(R.string.workflow_delete))) { _, action ->
                        when (action) {
                            0 -> reviewWorkflow(saved.json, saved)
                            1 -> showWorkflowEditor(saved)
                            2 -> confirmDeleteWorkflow(saved)
                        }
                    }.setNegativeButton(android.R.string.cancel, null).show()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun confirmDeleteWorkflow(saved: SavedWorkflow) {
        MaterialAlertDialogBuilder(this).setTitle(R.string.workflow_delete).setMessage(saved.name)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.workflow_delete) { _, _ ->
                lifecycleScope.launch(failures) {
                    val removed = withContext(Dispatchers.IO) { runCatching { workflows.delete(saved) }.isSuccess }
                    notice(getString(if (removed) R.string.workflow_deleted else R.string.workflow_library_unavailable))
                }
            }.show()
    }
    private val failures = kotlinx.coroutines.CoroutineExceptionHandler { _, _ ->
        if (::state.isInitialized) state.text = getString(com.jarvis.assistant.R.string.mission_operation_retry)
    }
    private var route = MissionExecutionRoute.UI_AGENT
    private lateinit var goal: EditText
    private lateinit var state: TextView
    private lateinit var history: TextView
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        heading("Mission Mode")
        label("Choose how this mission runs. Both routes keep approvals, verification and durable recovery. Nothing runs until you submit.")
        options(listOf(MissionExecutionRoute.UI_AGENT, MissionExecutionRoute.CORE_LLM), route,
            label = { if (it == MissionExecutionRoute.UI_AGENT) "UI-control Agent" else "Core LLM tools (no UI control)" }) { route = it }
        label("UI Agent uses user-enabled Accessibility and may send visible non-sensitive control labels to Gemini. Jarvis private screens and password windows are excluded.", 12f)
        goal = input("Describe a multi-step goal, including time, destination and constraints…").apply { isSaveEnabled = false }
        action("Run selected route") { button ->
            val command = goal.text.toString().trim()
            if (command.isBlank() || command.length > 6000) { notice("Enter a goal between 1 and 6,000 characters."); return@action }
            if (route == MissionExecutionRoute.UI_AGENT && !com.jarvis.assistant.automation.accessibility.JarvisAccessibilityService.isRunning()) {
                MaterialAlertDialogBuilder(this).setTitle("Accessibility is needed for UI control")
                    .setNegativeButton("Cancel", null).setPositiveButton("Open permissions") { _, _ ->
                        startActivity(android.content.Intent(this, com.jarvis.assistant.ui.permission.PermissionActivity::class.java))
                    }.show()
                return@action
            }
            val chosen = route
            button.isEnabled = false
            lifecycleScope.launch(failures) {
                try {
                    val started = MissionEngine.startMission(applicationContext, command, executionRoute = chosen)
                    if (started.status == MissionOverallStatus.FAILED) state.text = started.outcomeSummary ?: "Mission could not start."
                }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { state.text = getString(com.jarvis.assistant.R.string.mission_start_failed) }
                finally { button.isEnabled = true }
            }
        }
        action(getString(R.string.workflow_build)) { showWorkflowBuilder { reviewWorkflow(it, null) } }
        action(getString(R.string.workflow_new)) { showWorkflowEditor() }
        action(getString(R.string.workflow_library)) { showSavedWorkflows() }
        action(getString(R.string.workflow_capture)) { reviewVerifiedNavigation() }
        state = label("No active mission.")
        action("Approve pending action") {
            val mission = MissionEngine.activeMission.value
            if (mission?.status != MissionOverallStatus.WAITING_FOR_APPROVAL) { notice("No action is waiting for approval."); return@action }
            MaterialAlertDialogBuilder(this).setTitle("Approve this exact mission action?")
                .setMessage(mission.approvalPrompt ?: mission.outcomeSummary ?: mission.goal)
                .setNegativeButton("Reject") { _, _ -> lifecycleScope.launch(failures) { MissionEngine.resolveApproval(mission.missionId, false, applicationContext) } }
                .setPositiveButton("Approve once") { _, _ -> lifecycleScope.launch(failures) { MissionEngine.resolveApproval(mission.missionId, true, applicationContext) } }.show()
        }
        action("Pause / resume") {
            val m = MissionEngine.activeMission.value ?: return@action
            lifecycleScope.launch(failures) {
                val result = if (m.status == MissionOverallStatus.PAUSED) MissionEngine.resumeMission(applicationContext, m.missionId) else MissionEngine.pauseMission(m.missionId)
                if (!result) notice("Mission cannot change state safely right now.")
            }
        }
        action("Revise a clarification request") {
            val mission = MissionEngine.activeMission.value ?: return@action
            if (mission.status != MissionOverallStatus.CLARIFICATION_REQUIRED) { notice("No clarification is pending."); return@action }
            MaterialAlertDialogBuilder(this).setTitle("Revise the mission safely?")
                .setMessage("This cancels the paused request and restores its goal for editing. Check any already completed steps before submitting again; nothing is replayed automatically.")
                .setNegativeButton("Keep paused", null).setPositiveButton("Edit goal") { _, _ -> lifecycleScope.launch(failures) {
                    MissionEngine.cancelMission(mission.missionId, "User chose to clarify and revise the goal")
                    goal.setText(mission.goal)
                    goal.requestFocus()
                    state.text = getString(com.jarvis.assistant.R.string.mission_add_details)
                } }.show()
        }
        action("Cancel mission") { MissionEngine.activeMission.value?.let { m -> lifecycleScope.launch(failures) { MissionEngine.cancelMission(m.missionId) } } }
        action("Acknowledge unknown outcome") {
            val m = MissionEngine.activeMission.value ?: return@action
            if (m.status != MissionOverallStatus.UNVERIFIED) { notice("There is no unknown outcome to acknowledge."); return@action }
            MaterialAlertDialogBuilder(this).setTitle("Acknowledge without replay?")
                .setMessage("Check the real app first. This clears the unknown-outcome lock; it does not execute the action again.")
                .setNegativeButton("Keep locked", null).setPositiveButton("Acknowledge") { _, _ -> lifecycleScope.launch(failures) { MissionEngine.acknowledgeUnverifiedMission(m.missionId) } }.show()
        }
        label("Future bookings need a supported app/provider and confirmation. A reminder is not a completed booking.", 12f)
        heading("Mission history")
        history = label("Loading encrypted history…")
        action("Refresh history") { refreshHistory() }
        refreshHistory()
        handleWorkflowShortcut(intent)
        lifecycleScope.launch(failures) { repeatOnLifecycle(Lifecycle.State.STARTED) {
            MissionEngine.activeMission.collect { m ->
                state.text = m?.let {
                    "${MissionRoutePolicy.route(it.userConstraints).name.replace('_', ' ')} • ${it.status.name.replace('_', ' ')}\n${it.goal}\n${it.steps.count { s -> s.status == MissionStepStatus.COMPLETED }}/${it.steps.size} steps completed\n${it.clarificationRequest?.question ?: it.outcomeSummary.orEmpty()}"
                } ?: "No active mission."
                if (m?.isFinished == true) refreshHistory()
            }
        } }
    }
    private fun refreshHistory() { lifecycleScope.launch(failures) {
        try {
            val rows = withContext(Dispatchers.IO) { (application as JarvisApp).memoryDatabase.missionDao().getAllMissions() }
            history.text = rows.take(20).joinToString("\n\n") { "${it.status.replace('_', ' ')}\n${it.goal.take(160)}\n${it.outcomeSummary.orEmpty().take(240)}" }.ifBlank { "No saved missions yet." }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { history.text = getString(com.jarvis.assistant.R.string.mission_history_unavailable) }
    } }
}
