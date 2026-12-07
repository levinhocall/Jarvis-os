package com.jarvis.assistant.automation.mission

import android.content.Context
import android.content.Intent
import android.util.Log
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.core.reliability.DiagnosticEvent
import com.jarvis.assistant.core.reliability.ErrorCategory
import com.jarvis.assistant.core.reliability.ReliabilityCoordinator
import com.jarvis.assistant.core.reliability.SystemHealthState
import com.jarvis.assistant.automation.command.JarvisCommand
import com.jarvis.assistant.automation.accessibility.JarvisAccessibilityService
import com.jarvis.assistant.automation.agent.SelfHealingAgentLoop
import com.jarvis.assistant.automation.grounding.ActionOutcomeResult
import com.jarvis.assistant.automation.grounding.ScreenContext
import com.jarvis.assistant.automation.grounding.ScreenGroundingEngine
import com.jarvis.assistant.automation.notification.JarvisNotificationListenerService
import com.jarvis.assistant.automation.dev.TermuxBridge
import com.jarvis.assistant.automation.dev.DevToolResult
import com.jarvis.assistant.automation.dev.DevProjectWorkspaceRegistry
import com.jarvis.assistant.security.sandbox.CapabilitySandbox
import com.jarvis.assistant.security.sandbox.RiskPolicy
import com.jarvis.assistant.security.sandbox.SandboxCheckResult
import com.jarvis.assistant.util.AppLauncher
import com.jarvis.assistant.vision.VisualTaskOrchestrator
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/**
 * Central mission orchestration layer for JARVIS OS.
 * Standardizes the reasoning-to-action pipeline:
 * User Request -> Intent Understanding -> Clarification Check -> Plan -> Preconditions ->
 * Authorization -> Execution -> Evidence Verification -> Truthful Reporting.
 */
object MissionEngine {
    private const val TAG = "MissionEngine"
    private val mutex = Mutex()
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _activeMission = MutableStateFlow<MissionDefinition?>(null)
    val activeMission: StateFlow<MissionDefinition?> = _activeMission.asStateFlow()

    // Deduplication tracker to prevent duplicate consequential actions within a 1-minute window
    private val recentConsequentialActions = ConcurrentHashMap<String, Long>()

    // Set of successfully completed non-idempotent step IDs
    private val completedNonIdempotentSteps = ConcurrentHashMap.newKeySet<String>()
    private val pauseRequestedMissions = ConcurrentHashMap.newKeySet<String>()
    private val cancelRequestedMissions = ConcurrentHashMap.newKeySet<String>()

    // Registered tool execution hook (for custom runners or unit tests)
    var toolExecutor: (suspend (step: MissionStep, context: Context?) -> Pair<Boolean, MissionVerificationEvidence>)? = null

    // Pluggable LLM planner instance (used when network + healthy provider are available)
    var llmPlanner: com.jarvis.assistant.automation.agent.LlmPlanner? = null

    // Persistent Room DAO for survivable missions across process death and reboots
    var missionDao: com.jarvis.assistant.data.mission.MissionDao? = null
    private val gson = com.google.gson.Gson()
    private val sandbox = CapabilitySandbox()

    private fun isSensitiveWorkspacePath(path: String): Boolean {
        val normalized = path.replace('\\', '/').lowercase(Locale.ROOT)
        val fileName = normalized.substringAfterLast('/')
        return fileName in setOf(
            ".env", ".env.local", "local.properties", "gradle.properties",
            "keystore.properties", "credentials.json", "service-account.json"
        ) || normalized.contains("/secrets/") ||
            normalized.endsWith(".jks") || normalized.endsWith(".keystore")
    }

    private fun hasBlockingMission(): Boolean {
        val current = _activeMission.value ?: return false
        return current.status !in setOf(
            MissionOverallStatus.COMPLETED,
            MissionOverallStatus.PARTIALLY_COMPLETED,
            MissionOverallStatus.FAILED,
            MissionOverallStatus.CANCELLED
        )
    }

    private fun blockedMission(goal: String): MissionDefinition = MissionDefinition(
        goal = goal,
        status = MissionOverallStatus.FAILED,
        outcomeSummary = "A previous mission is still active or requires manual review. This request was not started."
    )

    suspend fun persistMission(mission: MissionDefinition, currentStepIdx: Int = 0): Boolean {
        val dao = missionDao ?: return false
        try {
            val entity = com.jarvis.assistant.data.mission.MissionEntity(
                id = mission.missionId,
                goal = mission.goal,
                status = mission.status.name,
                planJson = gson.toJson(mission.steps),
                currentStepIndex = currentStepIdx,
                approvalState = mission.approvalState.name,
                updatedAt = System.currentTimeMillis(),
                deduplicationKeysJson = gson.toJson(recentConsequentialActions.keys().toList()),
                outcomeSummary = mission.outcomeSummary
            )
            dao.insertOrUpdate(entity)
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to persist mission ${mission.missionId}: ${e.message}", e)
            return false
        }
    }

    suspend fun resumeNonTerminalMissions(
        context: Context? = null,
        preferredMissionId: String? = null
    ): List<MissionDefinition> = mutex.withLock {
        val dao = missionDao ?: return emptyList()
        val entities = dao.getNonTerminalMissions()
        val list = mutableListOf<MissionDefinition>()

        for (e in entities) {
            try {
                // Restore dedup keys
                if (e.deduplicationKeysJson.isNotBlank()) {
                    val keys = gson.fromJson(e.deduplicationKeysJson, Array<String>::class.java)
                    keys?.forEach { recentConsequentialActions[it] = e.updatedAt }
                }

                val type = object : com.google.gson.reflect.TypeToken<List<MissionStep>>() {}.type
                val steps: List<MissionStep> = gson.fromJson(e.planJson, type) ?: emptyList()

                val wasAwaitingApproval =
                    e.status == MissionOverallStatus.WAITING_FOR_APPROVAL.name &&
                        e.approvalState == MissionApprovalState.PENDING_APPROVAL.name
                val wasPaused = e.status == MissionOverallStatus.PAUSED.name
                val interruptedLlmPlanner = e.status in setOf(
                    MissionOverallStatus.EXECUTING.name, MissionOverallStatus.VERIFYING.name
                ) && e.outcomeSummary?.startsWith("LLM planner", ignoreCase = true) == true
                val interruptedExecution = e.status in setOf(
                    MissionOverallStatus.EXECUTING.name, MissionOverallStatus.VERIFYING.name
                ) && !interruptedLlmPlanner

                // A pending approval is not an interrupted action. Preserve it exactly.
                // An actually in-flight consequential/non-idempotent action becomes UNVERIFIED
                // and is never replayed automatically after process death.
                val sanitizedSteps = steps.mapIndexed { idx, original ->
                    val registeredTool = ToolRegistry.getTool(ToolRegistry.resolveToolName(original.toolName))
                    val st = original.copy(
                        isIdempotent = original.isIdempotent && registeredTool?.isIdempotent == true,
                        riskLevel = if (registeredTool != null && registeredTool.riskLevel.ordinal > original.riskLevel.ordinal) {
                            registeredTool.riskLevel
                        } else original.riskLevel
                    )
                    if (st.status == MissionStepStatus.COMPLETED && st.verificationEvidence?.isVerified != true) {
                        st.copy(
                            status = MissionStepStatus.UNVERIFIED,
                            failureReason = "Stored completion had no verified evidence; manual review is required."
                        )
                    } else if (!wasAwaitingApproval && !wasPaused && idx == e.currentStepIndex &&
                        (st.status == MissionStepStatus.RUNNING || st.status == MissionStepStatus.VERIFYING)
                    ) {
                        if (!st.isIdempotent || st.riskLevel == MissionRisk.HIGH_CONSEQUENTIAL) {
                            st.copy(
                                status = MissionStepStatus.UNVERIFIED,
                                failureReason = "Process died while this action was in flight. JARVIS will not replay it automatically."
                            )
                        } else if (st.status == MissionStepStatus.RUNNING) {
                            st.copy(
                                status = MissionStepStatus.PENDING,
                                failureReason = "Process restarted during an idempotent action. It may be retried only after explicit user resume."
                            )
                        } else {
                            st
                        }
                    } else {
                        st
                    }
                }

                val hasUnverified = sanitizedSteps.any { it.status == MissionStepStatus.UNVERIFIED }
                val overallStatus = when {
                    hasUnverified -> MissionOverallStatus.UNVERIFIED
                    wasAwaitingApproval -> MissionOverallStatus.WAITING_FOR_APPROVAL
                    wasPaused || interruptedExecution || interruptedLlmPlanner -> MissionOverallStatus.PAUSED
                    else -> try { MissionOverallStatus.valueOf(e.status) } catch (_: Exception) { MissionOverallStatus.EXECUTING }
                }
                val approvalState = if (wasAwaitingApproval) MissionApprovalState.PENDING_APPROVAL else
                    try { MissionApprovalState.valueOf(e.approvalState) } catch (_: Exception) { MissionApprovalState.NOT_REQUIRED }
                val pendingStep = sanitizedSteps.getOrNull(e.currentStepIndex)

                val mission = MissionDefinition(
                    missionId = e.id,
                    goal = e.goal,
                    steps = sanitizedSteps,
                    status = overallStatus,
                    approvalState = approvalState,
                    approvalPrompt = if (wasAwaitingApproval) {
                        "Approve the pending '${pendingStep?.toolName ?: "mission"}' action for this mission?"
                    } else null,
                    outcomeSummary = when {
                        interruptedLlmPlanner && hasUnverified -> "Process died while an LLM tool action was in flight. Its outcome is unknown; no automatic replay was performed."
                        interruptedLlmPlanner -> "Process stopped between verified LLM steps. The mission is paused and can resume from its verified checkpoint."
                        hasUnverified -> "Mission interrupted during an action whose real-world outcome could not be verified. No automatic retry was performed."
                        interruptedExecution -> "Mission interrupted by process restart. Safe pending steps are paused and require explicit resume."
                        else -> e.outcomeSummary
                    },
                    createdAt = e.updatedAt,
                    updatedAt = System.currentTimeMillis()
                )

                persistMission(mission, e.currentStepIndex)
                if (preferredMissionId == e.id || (_activeMission.value == null && preferredMissionId == null)) {
                    _activeMission.value = mission
                }
                if (context != null && mission.status == MissionOverallStatus.WAITING_FOR_APPROVAL) {
                    MissionApprovalNotifier.show(context, mission)
                }
                list.add(mission)
            } catch (err: Exception) {
                Log.e(TAG, "Error resuming mission: ${err.message}", err)
            }
        }
        return list
    }

    private fun buildPlannerGoal(goal: String, userConstraints: List<String>): String =
        if (userConstraints.isEmpty()) goal
        else "$goal\nUser constraints: ${userConstraints.joinToString("; ")}"

    private suspend fun checkpointLlmStepStarted(
        baseMission: MissionDefinition,
        toolName: String,
        args: Map<String, Any?>
    ) {
        val current = _activeMission.value?.takeIf { it.missionId == baseMission.missionId } ?: baseMission
        val definition = ToolRegistry.getTool(ToolRegistry.resolveToolName(toolName))
        val canonicalName = ToolRegistry.resolveToolName(toolName)
        val matchingPendingIndex = current.steps.indexOfLast {
            it.status == MissionStepStatus.PENDING &&
                ToolRegistry.resolveToolName(it.toolName) == canonicalName &&
                it.parameters == args
        }
        val step = if (matchingPendingIndex >= 0) {
            current.steps[matchingPendingIndex].copy(
                status = MissionStepStatus.RUNNING,
                startedAt = System.currentTimeMillis(),
                failureReason = null
            )
        } else {
            MissionStep(
                title = "LLM Step: $toolName",
                toolName = canonicalName,
                parameters = args,
                riskLevel = definition?.riskLevel ?: MissionRisk.LOW,
                isIdempotent = definition?.isIdempotent ?: false,
                status = MissionStepStatus.RUNNING,
                startedAt = System.currentTimeMillis()
            )
        }
        val updatedSteps = current.steps.toMutableList()
        val stepIndex = if (matchingPendingIndex >= 0) {
            updatedSteps[matchingPendingIndex] = step
            matchingPendingIndex
        } else {
            updatedSteps.add(step)
            updatedSteps.lastIndex
        }
        val updated = current.copy(
            steps = updatedSteps,
            currentStepIndex = stepIndex,
            status = MissionOverallStatus.EXECUTING,
            outcomeSummary = "LLM planner running",
            updatedAt = System.currentTimeMillis()
        )
        _activeMission.value = updated
        if (!persistMission(updated, stepIndex)) {
            throw IllegalStateException("Could not persist in-flight LLM action checkpoint; action must not execute.")
        }
    }

    private suspend fun checkpointLlmStepRecorded(
        baseMission: MissionDefinition,
        record: com.jarvis.assistant.automation.agent.LlmPlannerStepRecord
    ) {
        val current = _activeMission.value?.takeIf { it.missionId == baseMission.missionId } ?: baseMission
        val index = current.steps.indexOfLast {
            it.status == MissionStepStatus.RUNNING &&
                ToolRegistry.resolveToolName(it.toolName) == ToolRegistry.resolveToolName(record.toolName) &&
                it.parameters == record.arguments
        }
        if (index < 0) {
            throw IllegalStateException("The in-flight LLM checkpoint could not be matched to its returned result.")
        }
        val oldStep = current.steps[index]
        val recorded = oldStep.copy(
            status = if (record.isVerified) MissionStepStatus.COMPLETED else MissionStepStatus.UNVERIFIED,
            verificationEvidence = MissionVerificationEvidence(
                evidenceType = if (record.isVerified) EvidenceType.TOOL_RESULT_VERIFIED else EvidenceType.UNVERIFIED,
                isVerified = record.isVerified,
                details = record.observation
            ),
            completedAt = System.currentTimeMillis()
        )
        val updatedSteps = current.steps.toMutableList().also { it[index] = recorded }
        val updated = current.copy(
            steps = updatedSteps,
            currentStepIndex = updatedSteps.indexOfFirst { it.status != MissionStepStatus.COMPLETED }.let {
                if (it < 0) updatedSteps.size else it
            },
            status = MissionOverallStatus.EXECUTING,
            outcomeSummary = "LLM planner running",
            updatedAt = System.currentTimeMillis()
        )
        _activeMission.value = updated
        if (!persistMission(updated, updated.currentStepIndex)) {
            throw IllegalStateException("Could not persist completed LLM action checkpoint.")
        }
    }

    private fun isLlmPlannedMission(mission: MissionDefinition): Boolean =
        mission.outcomeSummary?.let { summary ->
            summary.contains("LLM planner", ignoreCase = true) ||
                summary.startsWith("Approval required before JARVIS can execute", ignoreCase = true)
        } == true || mission.steps.any { it.title.startsWith("LLM Step:", ignoreCase = true) }

    private suspend fun persistLlmPlannerOutcome(
        baseMission: MissionDefinition,
        result: com.jarvis.assistant.automation.agent.LlmMissionExecutionResult,
        context: Context?
    ) {
        if (_activeMission.value?.let { it.missionId == baseMission.missionId && it.status == MissionOverallStatus.CANCELLED } == true) {
            return
        }
        val cancellationRequested = _activeMission.value?.let {
            it.missionId == baseMission.missionId && it.outcomeSummary?.contains("cancellation requested", ignoreCase = true) == true
        } == true
        val hasUnverifiedHistory = result.history.any {
            !it.isVerified && !it.observation.startsWith("Awaiting explicit user approval", ignoreCase = true)
        }
        val awaitingApproval = result.abortReason == "APPROVAL_REQUIRED"
        val convertedSteps = result.history.map { record ->
            val isPendingApprovalStep = awaitingApproval &&
                record.toolName == result.pendingApprovalTool &&
                !record.isVerified
            val registeredRisk = ToolRegistry.getTool(record.toolName)?.riskLevel ?: MissionRisk.LOW
            MissionStep(
                title = "Step ${record.stepIndex}: ${record.toolName}",
                toolName = record.toolName,
                parameters = record.arguments,
                riskLevel = if (isPendingApprovalStep) MissionRisk.HIGH_CONSEQUENTIAL else registeredRisk,
                isIdempotent = ToolRegistry.getTool(record.toolName)?.isIdempotent ?: false,
                status = when {
                    record.isVerified -> MissionStepStatus.COMPLETED
                    isPendingApprovalStep -> MissionStepStatus.PENDING
                    else -> MissionStepStatus.UNVERIFIED
                },
                verificationEvidence = MissionVerificationEvidence(
                    evidenceType = if (record.isVerified) EvidenceType.TOOL_RESULT_VERIFIED else EvidenceType.UNVERIFIED,
                    isVerified = record.isVerified,
                    details = record.observation
                )
            )
        }

        val allStepsVerified = convertedSteps.isNotEmpty() &&
            convertedSteps.all {
                it.status == MissionStepStatus.COMPLETED &&
                    it.verificationEvidence?.isVerified == true
            }
        val finalStatus = when {
            result.abortReason == "CHECKPOINT_FAILED_AFTER_EXECUTION" -> MissionOverallStatus.UNVERIFIED
            (cancellationRequested || result.abortReason == "CANCELLED") && hasUnverifiedHistory -> MissionOverallStatus.UNVERIFIED
            cancellationRequested || result.abortReason == "CANCELLED" -> MissionOverallStatus.CANCELLED
            awaitingApproval -> MissionOverallStatus.WAITING_FOR_APPROVAL
            result.abortReason == "CLARIFICATION_REQUIRED" -> MissionOverallStatus.CLARIFICATION_REQUIRED
            result.abortReason == "PAUSED" && (result.history.isEmpty() || allStepsVerified) -> MissionOverallStatus.PAUSED
            result.isSuccess && allStepsVerified -> MissionOverallStatus.COMPLETED
            result.history.any { !it.isVerified } || result.isSuccess -> MissionOverallStatus.UNVERIFIED
            else -> MissionOverallStatus.FAILED
        }
        val updated = baseMission.copy(
            steps = convertedSteps,
            status = finalStatus,
            approvalState = if (awaitingApproval) MissionApprovalState.PENDING_APPROVAL else baseMission.approvalState,
            approvalPrompt = if (awaitingApproval) result.summary else null,
            outcomeSummary = when {
                result.abortReason == "CHECKPOINT_FAILED_AFTER_EXECUTION" -> "An LLM action returned, but its durable result checkpoint failed. Manual review is required; no further tool was executed."
                cancellationRequested && hasUnverifiedHistory -> "Cancellation reached a safe boundary, but an LLM action outcome is unverified. Manual review is required."
                cancellationRequested -> "Mission cancelled after the current LLM action returned; recorded evidence was preserved."
                result.abortReason == "CANCELLED" && hasUnverifiedHistory -> "Mission cancellation left an action outcome unverified. Manual review is required."
                finalStatus == MissionOverallStatus.PAUSED -> "LLM planner paused: ${result.summary}"
                else -> result.summary
            },
            updatedAt = System.currentTimeMillis()
        )
        _activeMission.value = updated
        val pendingIndex = convertedSteps.indexOfFirst { it.status == MissionStepStatus.PENDING }
        val nextIndex = if (pendingIndex >= 0) pendingIndex else
            convertedSteps.indexOfFirst { it.status != MissionStepStatus.COMPLETED }.coerceAtLeast(0)
        if (!persistMission(updated, nextIndex)) {
            val persistenceFailure = updated.copy(
                status = MissionOverallStatus.UNVERIFIED,
                outcomeSummary = "Mission result could not be saved to the encrypted database. The in-memory result is shown, but durable recovery is unavailable; manual review is required.",
                updatedAt = System.currentTimeMillis()
            )
            _activeMission.value = persistenceFailure
            persistMission(persistenceFailure, nextIndex)
            return
        }
        if (awaitingApproval && context != null) {
            MissionApprovalNotifier.show(context, updated)
        }
    }

    private suspend fun continueApprovedLlmMission(
        context: Context?,
        approvedMission: MissionDefinition
    ) {
        val planner = llmPlanner ?: run {
            val failed = approvedMission.copy(
                status = MissionOverallStatus.FAILED,
                outcomeSummary = "The LLM planner is unavailable; the approved action was not executed."
            )
            _activeMission.value = failed
            persistMission(failed)
            return
        }
        val pendingIndex = approvedMission.steps.indexOfFirst { it.status == MissionStepStatus.PENDING }
        if (pendingIndex < 0) {
            val failed = approvedMission.copy(
                status = MissionOverallStatus.FAILED,
                outcomeSummary = "No pending approved action was found; nothing was executed."
            )
            _activeMission.value = failed
            persistMission(failed)
            return
        }

        val pending = approvedMission.steps[pendingIndex]
        val canonicalToolName = ToolRegistry.resolveToolName(pending.toolName)
        val initialHistory = approvedMission.steps.take(pendingIndex).mapIndexed { index, step ->
            com.jarvis.assistant.automation.agent.LlmPlannerStepRecord(
                stepIndex = index + 1,
                toolName = ToolRegistry.resolveToolName(step.toolName),
                arguments = step.parameters,
                isVerified = step.status == MissionStepStatus.COMPLETED &&
                    step.verificationEvidence?.isVerified == true,
                observation = step.verificationEvidence?.details ?: "Previously verified mission step."
            )
        }
        planner.resetCancellation()
        var approvalConsumed = false
        val result = planner.planAndExecute(
            goal = buildPlannerGoal(approvedMission.goal, approvedMission.userConstraints),
            allowedToolNames = MissionRoutePolicy.allowedTools(approvedMission.userConstraints),
            context = context,
            initialHistory = initialHistory,
            approvedToolCall = com.jarvis.assistant.automation.agent.ApprovedLlmToolCall(
                toolName = canonicalToolName,
                arguments = pending.parameters
            ),
            onStepStarted = { toolName, args -> checkpointLlmStepStarted(approvedMission, toolName, args) },
            onStepRecorded = { record -> checkpointLlmStepRecorded(approvedMission, record) }
        ) { toolName, args ->
            val exactApproval = !approvalConsumed &&
                ToolRegistry.resolveToolName(toolName) == canonicalToolName &&
                args == pending.parameters
            if (exactApproval) approvalConsumed = true
            val step = MissionStep(
                title = "LLM Step: $toolName",
                toolName = toolName,
                parameters = args,
                riskLevel = ToolRegistry.getTool(toolName)?.riskLevel ?: MissionRisk.LOW
            )
            val (success, evidence) = executeSingleStep(
                step,
                context,
                isApprovedByUser = exactApproval
            )
            Pair(success && evidence.isVerified, evidence.details)
        }
        persistLlmPlannerOutcome(approvedMission, result, context)
    }

    /**
     * Initializes and launches a mission from a user goal.
     * Tries LLM planner when available; falls back to deterministic regex planner for offline fast-path.
     */
    suspend fun startMission(
        context: Context? = null,
        goal: String,
        userConstraints: List<String> = emptyList(),
        executionRoute: MissionExecutionRoute = MissionExecutionRoute.AUTO,
        explicitMessageAuthorization: ExplicitMessageAuthorization? = null
    ): MissionDefinition = mutex.withLock {
        val userConstraints = if (executionRoute == MissionExecutionRoute.AUTO) userConstraints else MissionRoutePolicy.constraints(userConstraints, executionRoute)
        if (hasBlockingMission()) {
            val existing=_activeMission.value
            val authorized=if(existing!=null && existing.userConstraints==userConstraints) explicitMessageAuthorization?.applyTo(existing) else null
            if(authorized!=null && authorized!==existing) {
                _activeMission.value=authorized
                persistMission(authorized)
                MissionApprovalNotifier.cancel(context,authorized.missionId)
                engineScope.launch {executeMission(context,authorized.missionId)}
                return@withLock authorized
            }
            return@withLock blockedMission(goal)
        }
        val planner = llmPlanner
        planner?.resetCancellation()
        val hasExactContactOrProfileConstraint = userConstraints.any {
            it.startsWith("contact_index=") || it.startsWith("app_number=")
        }
        val normalizedGoal = goal.trim().lowercase(Locale.ROOT)
        val isDirectConsequentialCommunication =
            (normalizedGoal.contains("whatsapp") &&
                listOf("send", "message", "call", "phone").any { normalizedGoal.contains(it) }) ||
                Regex("^(please\\s+)?(call|phone|dial)\\b").containsMatchIn(normalizedGoal)
        if (!hasExactContactOrProfileConstraint &&
            (!isDirectConsequentialCommunication || executionRoute != MissionExecutionRoute.AUTO) &&
            planner != null &&
            planner.isAvailable() &&
            planner.isProviderReady()
        ) {
            val missionId = java.util.UUID.randomUUID().toString()
            val initialMission = MissionDefinition(
                missionId = missionId,
                goal = goal,
                userConstraints = userConstraints,
                steps = emptyList(),
                status = MissionOverallStatus.EXECUTING,
                outcomeSummary = "LLM planner running",
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            _activeMission.value = initialMission
            persistMission(initialMission)
            engineScope.launch {
                val result = planner.planAndExecute(
                    goal = buildPlannerGoal(goal, userConstraints),
                    allowedToolNames = MissionRoutePolicy.allowedTools(userConstraints),
                    context = context,
                    onStepStarted = { toolName, args -> checkpointLlmStepStarted(initialMission, toolName, args) },
                    onStepRecorded = { record -> checkpointLlmStepRecorded(initialMission, record) }
                ) { toolName, args ->
                    val step = MissionStep(
                        title = "LLM Step: $toolName",
                        toolName = toolName,
                        parameters = args,
                        riskLevel = ToolRegistry.getTool(toolName)?.riskLevel ?: MissionRisk.LOW
                    )
                    val (success, evidence) = executeSingleStep(step, context)
                    Pair(success && evidence.isVerified, evidence.details)
                }
                persistLlmPlannerOutcome(initialMission, result, context)
            }
            // Return the running mission immediately. The background planner updates
            // activeMission and persistence when it reaches a verified terminal state.
            return@withLock initialMission
        }

        if (executionRoute != MissionExecutionRoute.AUTO) {
            val unavailable = MissionDefinition(goal = goal, userConstraints = userConstraints, steps = emptyList(),
                status = MissionOverallStatus.FAILED, outcomeSummary = "The selected AI route needs an available configured Gemini planner. No fallback action was run.")
            _activeMission.value = unavailable
            persistMission(unavailable)
            return@withLock unavailable
        }
        val planned = planMission(goal, userConstraints, context)
        val mission = explicitMessageAuthorization?.applyTo(planned) ?: planned
        _activeMission.value = mission
        persistMission(mission)
        Log.i(TAG, "Mission planned (id=${mission.missionId}, status=${mission.status}); goal omitted from logs")

        // 1. If clarification is needed, do not execute
        if (mission.status == MissionOverallStatus.CLARIFICATION_REQUIRED) {
            persistMission(mission)
            return@withLock mission
        }

        // 2. If the mission requires upfront user approval, wait for approval
        if (mission.approvalState == MissionApprovalState.PENDING_APPROVAL) {
            val awaitingApproval = mission.copy(
                status = MissionOverallStatus.WAITING_FOR_APPROVAL,
                updatedAt = System.currentTimeMillis()
            )
            _activeMission.value = awaitingApproval
            persistMission(awaitingApproval)
            if (context != null) MissionApprovalNotifier.show(context, awaitingApproval)
            return@withLock awaitingApproval
        }

        // 3. Otherwise start execution in background
        engineScope.launch {
            executeMission(context, mission.missionId)
        }
        return@withLock mission
    }

    private fun requiresWhatsAppProfileChoice(context: Context?, appNumber: Int?): Boolean {
        if (context == null) return false
        val matches = com.jarvis.assistant.util.AppLauncher.findMatchingApps(context, "WhatsApp")
        val isDual = matches.size >= 2 ||
            (matches.isNotEmpty() && com.jarvis.assistant.util.AppLauncher.isDualAppEnabled(context, matches[0].packageName))
        return (isDual && appNumber == null) || (!isDual && appNumber != null && appNumber != 1)
    }

    /**
     * Plans a structured mission from natural language intent using authorized tools only.
     * Detects ambiguities and generates explicit clarification requests when inputs are missing.
     */
    fun planMission(
        goal: String,
        userConstraints: List<String> = emptyList(),
        context: Context? = null
    ): MissionDefinition {
        val cleanGoal = goal.trim()
        val lower = cleanGoal.lowercase(Locale.ROOT)
        val youtubeSearch = if (listOf("youtube", "यूट्यूब", "यू ट्यूब").any { it in lower }) {
            com.jarvis.assistant.automation.command.CommandParser.parse(cleanGoal).command as? JarvisCommand.SearchYouTube
        } else null
        val steps = mutableListOf<MissionStep>()
        var requiresApproval = false
        var approvalPrompt: String? = null
        var clarification: ClarificationRequest? = null

        // 1. Ambiguity Detection: WhatsApp Messaging
        if (lower.startsWith("send whatsapp") || lower.contains("whatsapp message") || lower.contains("whatsapp pe message")) {
            val contactMatch = Regex("(?i)(?:to|ko)\\s+([a-zA-Z0-9_ ]+?)(?:\\s+(?:that|ki|saying|bolna)\\s+(.+))?$").find(cleanGoal)
            val contact = contactMatch?.groupValues?.getOrNull(1)?.trim()
            val msg = contactMatch?.groupValues?.getOrNull(2)?.trim()

            if (contact.isNullOrBlank()) {
                clarification = ClarificationRequest(
                    question = "Who would you like to send this WhatsApp message to, sir?",
                    missingField = "contact"
                )
            } else if (msg.isNullOrBlank()) {
                clarification = ClarificationRequest(
                    question = "What message would you like to send to $contact?",
                    missingField = "message"
                )
            } else {
                val appNumber = userConstraints.firstNotNullOfOrNull {
                    it.removePrefix("app_number=").toIntOrNull()
                }
                if (requiresWhatsAppProfileChoice(context, appNumber)) {
                    clarification = ClarificationRequest(
                        question = "Which WhatsApp profile should I use? Please specify WhatsApp 1 or WhatsApp 2.",
                        missingField = "app_number"
                    )
                } else {
                    requiresApproval = true
                    approvalPrompt = "Send WhatsApp message to '$contact' saying: '$msg'?"
                    steps.add(
                    MissionStep(
                        title = "Prepare WhatsApp message",
                        description = "Validate recipient and draft message content",
                        toolName = "whatsapp_prepare",
                        parameters = mapOf("contact" to contact, "message" to msg),
                        riskLevel = MissionRisk.MEDIUM,
                        isIdempotent = true
                    )
                )
                steps.add(
                    MissionStep(
                        title = "Send WhatsApp message",
                        description = "Dispatch approved message through WhatsApp automation",
                        toolName = "whatsapp_send",
                        parameters = buildMap {
                            put("contact", contact)
                            put("message", msg)
                            if (appNumber != null) put("app_number", appNumber)
                        },
                        riskLevel = MissionRisk.HIGH_CONSEQUENTIAL,
                        isIdempotent = false,
                        expectedEvidence = "Message sent checkmark or chat dispatch"
                    )
                )
                }
            }
        }
        // 2. WhatsApp voice/video calls are consequential and always require explicit approval.
        else if (lower.contains("whatsapp") && (lower.contains("call") || lower.contains("phone"))) {
            val query = cleanGoal
                .replace(Regex("(?i)^(?:please\\s+)?(?:make\\s+)?(?:a\\s+)?whatsapp\\s+(?:voice\\s+|video\\s+)?call\\s*(?:to\\s+)?"), "")
                .replace(Regex("(?i)^(?:please\\s+)?(?:make\\s+)?(?:a\\s+)?(?:voice\\s+|video\\s+)?call\\s*(?:to\\s+)?"), "")
                .replace(Regex("(?i)\\s+on\\s+whatsapp$"), "")
                .trim()
            if (query.isBlank()) {
                clarification = ClarificationRequest(
                    question = "Who should I call on WhatsApp, Sir?",
                    missingField = "contact_name"
                )
            } else {
                val callType = if (lower.contains("video")) "video" else "voice"
                val appNumber = userConstraints.firstNotNullOfOrNull {
                    it.removePrefix("app_number=").toIntOrNull()
                }
                if (requiresWhatsAppProfileChoice(context, appNumber)) {
                    clarification = ClarificationRequest(
                        question = "Which WhatsApp profile should I use for this call? Please specify WhatsApp 1 or WhatsApp 2.",
                        missingField = "app_number"
                    )
                } else {
                    requiresApproval = true
                    approvalPrompt = "Start a WhatsApp $callType call with '$query'?"
                    steps.add(
                    MissionStep(
                        title = "Start WhatsApp $callType call",
                        description = "Open WhatsApp call action for '$query' only after explicit user approval",
                        toolName = "whatsapp_call",
                        parameters = buildMap {
                            put("contact_name", query)
                            put("call_type", callType)
                            if (appNumber != null) put("app_number", appNumber)
                        },
                        riskLevel = MissionRisk.HIGH_CONSEQUENTIAL,
                        isIdempotent = false,
                        expectedEvidence = "WhatsApp call interface opened; connection state remains unverified"
                    )
                )
                }
            }
        }
        // 3. Ambiguity Detection: Phone Call
        else if (lower.startsWith("call") || lower.startsWith("phone") || lower.contains("ko phone") || lower.contains("ko call")) {
            val query = cleanGoal.replace(Regex("(?i)^(call|phone|dial)\\s*"), "").trim()
            if (query.isBlank()) {
                clarification = ClarificationRequest(
                    question = "Which contact would you like me to call, sir?",
                    missingField = "contact_name"
                )
            } else {
                requiresApproval = true
                approvalPrompt = "Place a phone call to '$query'?"
                val contactIndex = userConstraints.firstNotNullOfOrNull {
                    it.removePrefix("contact_index=").toIntOrNull()
                }
                steps.add(
                    MissionStep(
                        title = "Place phone call",
                        description = "Call contact '$query' after explicit user approval",
                        toolName = "call_contact",
                        parameters = buildMap {
                            put("contact_name", query)
                            if (contactIndex != null) put("contact_index", contactIndex)
                        },
                        riskLevel = MissionRisk.HIGH_CONSEQUENTIAL,
                        isIdempotent = false,
                        expectedEvidence = "Outgoing phone call screen launched"
                    )
                )
            }
        }
        else if (youtubeSearch != null) {
            steps.add(
                MissionStep(
                    title = "Search on YouTube",
                    description = "Request the public search results page without playback",
                    toolName = "search_youtube",
                    parameters = mapOf("query" to youtubeSearch.query),
                    riskLevel = MissionRisk.LOW,
                    isIdempotent = false,
                    expectedEvidence = "Search results visible on screen"
                )
            )
        }
        // 3. Web Search & Research Intent
        else if (lower.startsWith("search") || lower.contains("find out") || lower.contains("google")) {
            val query = cleanGoal.replace(Regex("(?i)^(search(\\s+(information|details|results))?|find out|look up|google)\\s*(for|about)?\\s*"), "").trim()
            if (query.isBlank()) {
                clarification = ClarificationRequest(
                    question = "What topic or query would you like me to search for?",
                    missingField = "query"
                )
            } else {
                steps.add(
                    MissionStep(
                        title = "Search information",
                        description = "Query authorized search tool for: $query",
                        toolName = "search_web",
                        parameters = mapOf("query" to query),
                        riskLevel = MissionRisk.LOW,
                        isIdempotent = true,
                        expectedEvidence = "Search results or web page loaded"
                    )
                )
            }
        }
        // 4. YouTube Media Play/Search
        else if (lower.startsWith("play ") || lower.startsWith("youtube play ")) {
            val query = cleanGoal.replace(Regex("(?i)^(play|search youtube for|youtube)\\s*"), "").trim()
            if (query.isBlank()) {
                clarification = ClarificationRequest(
                    question = "What song or video would you like to play on YouTube?",
                    missingField = "query"
                )
            } else {
                steps.add(
                    MissionStep(
                        title = "Play media on YouTube",
                        description = "Search and stream track: $query",
                        toolName = "youtube_play",
                        parameters = mapOf("query" to query),
                        riskLevel = MissionRisk.LOW,
                        isIdempotent = true,
                        expectedEvidence = "Playback initiated"
                    )
                )
            }
        }
        // 5. Device Control Intent
        else if (lower.contains("torch") || lower.contains("volume") || lower.contains("battery") || lower.contains("brightness")) {
            steps.add(
                MissionStep(
                    title = "Adjust device hardware",
                    description = cleanGoal,
                    toolName = "device_control",
                    parameters = mapOf("command" to cleanGoal),
                    riskLevel = MissionRisk.LOW,
                    isIdempotent = true,
                    expectedEvidence = "Hardware state updated"
                )
            )
        }
        // 6. Default General Task
        else {
            steps.add(
                MissionStep(
                    title = "Analyze and process request",
                    description = cleanGoal,
                    toolName = "device_control",
                    parameters = mapOf("command" to cleanGoal),
                    riskLevel = MissionRisk.LOW,
                    isIdempotent = true
                )
            )
        }

        // A plan cannot declare a tool replay-safe when the registry says otherwise.
        // Unknown tools default to non-idempotent and require manual review after interruption.
        val normalizedSteps = steps.map { step ->
            val registeredTool = ToolRegistry.getTool(step.toolName)
            step.copy(
                riskLevel = if (registeredTool != null && registeredTool.riskLevel.ordinal > step.riskLevel.ordinal) {
                    registeredTool.riskLevel
                } else step.riskLevel,
                isIdempotent = step.isIdempotent && registeredTool?.isIdempotent == true
            )
        }

        val overallStatus = when {
            clarification != null -> MissionOverallStatus.CLARIFICATION_REQUIRED
            requiresApproval -> MissionOverallStatus.WAITING_FOR_APPROVAL
            else -> MissionOverallStatus.PLANNING
        }

        return MissionDefinition(
            goal = cleanGoal,
            userConstraints = userConstraints,
            steps = normalizedSteps,
            status = overallStatus,
            approvalState = if (requiresApproval) MissionApprovalState.PENDING_APPROVAL else MissionApprovalState.NOT_REQUIRED,
            approvalPrompt = approvalPrompt,
            clarificationRequest = clarification
        )
    }

    /**
     * Starts a skill-provided, already validated plan through the same durable mission lifecycle
     * used by natural-language missions. Consequential tool definitions always require approval.
     */
    suspend fun startPreparedMission(
        context: Context? = null,
        goal: String,
        userConstraints: List<String> = emptyList(),
        steps: List<MissionStep>,
        requiresApproval: Boolean = false,
        approvalPrompt: String? = null
    ): MissionDefinition = mutex.withLock {
        if (hasBlockingMission()) return@withLock blockedMission(goal)
        val cleanGoal = goal.trim()
        if (cleanGoal.isBlank() || steps.isEmpty()) {
            val rejected = MissionDefinition(
                goal = cleanGoal.ifBlank { "Unnamed skill mission" },
                userConstraints = userConstraints,
                steps = steps,
                status = MissionOverallStatus.FAILED,
                outcomeSummary = "Mission was not started because its goal or step list was empty."
            )
            _activeMission.value = rejected
            persistMission(rejected)
            return@withLock rejected
        }

        // Never allow a skill's declared risk to downgrade the registered tool's risk.
        val riskAdjustedSteps = steps.map { step ->
            val registeredTool = ToolRegistry.getTool(step.toolName)
            val registeredRisk = registeredTool?.riskLevel ?: step.riskLevel
            val policyRequiresApproval = RiskPolicy.evaluateRisk(step.toolName, step.parameters, cleanGoal)
                .requiresExplicitConfirmation
            val effectiveRisk = if (policyRequiresApproval) MissionRisk.HIGH_CONSEQUENTIAL else registeredRisk
            val effectiveIdempotency = step.isIdempotent && registeredTool?.isIdempotent == true
            if (effectiveRisk.ordinal > step.riskLevel.ordinal || effectiveIdempotency != step.isIdempotent) {
                step.copy(riskLevel = effectiveRisk, isIdempotent = effectiveIdempotency)
            } else step
        }
        val needsApproval = requiresApproval || riskAdjustedSteps.any {
            it.riskLevel == MissionRisk.HIGH_CONSEQUENTIAL
        }
        val mission = MissionDefinition(
            goal = cleanGoal,
            userConstraints = userConstraints,
            steps = riskAdjustedSteps,
            status = if (needsApproval) MissionOverallStatus.WAITING_FOR_APPROVAL else MissionOverallStatus.EXECUTING,
            approvalState = if (needsApproval) MissionApprovalState.PENDING_APPROVAL else MissionApprovalState.NOT_REQUIRED,
            approvalPrompt = if (needsApproval) {
                approvalPrompt ?: "Skill '$cleanGoal' contains consequential actions. Do you want to proceed?"
            } else null
        )
        _activeMission.value = mission
        persistMission(mission)

        if (needsApproval && context != null) {
            MissionApprovalNotifier.show(context, mission)
        }
        if (!needsApproval) {
            engineScope.launch { executeMission(context, mission.missionId) }
        }
        mission
    }

    suspend fun awaitMissionOutcome(
        missionId: String,
        timeoutMs: Long = 120_000L
    ): MissionDefinition? = withTimeoutOrNull(timeoutMs) {
        activeMission.first { mission ->
            mission?.let {
                it.missionId == missionId && it.status in setOf(
                    MissionOverallStatus.WAITING_FOR_APPROVAL,
                    MissionOverallStatus.PAUSED,
                    MissionOverallStatus.CLARIFICATION_REQUIRED,
                    MissionOverallStatus.COMPLETED,
                    MissionOverallStatus.PARTIALLY_COMPLETED,
                    MissionOverallStatus.FAILED,
                    MissionOverallStatus.CANCELLED,
                    MissionOverallStatus.UNVERIFIED
                )
            } == true
        }
    }

    /**
     * Approves or rejects a pending mission requiring user consent.
     */
    suspend fun resolveApproval(missionId: String, approved: Boolean, context: Context? = null) = mutex.withLock {
        val current = _activeMission.value ?: return@withLock
        if (current.missionId != missionId || current.status != MissionOverallStatus.WAITING_FOR_APPROVAL) {
            return@withLock
        }

        if (current.steps.any { it.status == MissionStepStatus.UNVERIFIED }) {
            Log.w(TAG, "Mission $missionId contains an unverified in-flight action; approval cannot safely replay it.")
            return@withLock
        }
        MissionApprovalNotifier.cancel(context, missionId)

        if (approved) {
            val updated = current.copy(
                approvalState = MissionApprovalState.APPROVED,
                status = MissionOverallStatus.EXECUTING,
                updatedAt = System.currentTimeMillis()
            )
            _activeMission.value = updated
            persistMission(updated)
            engineScope.launch {
                if (isLlmPlannedMission(updated)) {
                    continueApprovedLlmMission(context, updated)
                } else {
                    executeMission(context, missionId)
                }
            }
        } else {
            val updated = current.copy(
                approvalState = MissionApprovalState.REJECTED,
                status = MissionOverallStatus.CANCELLED,
                outcomeSummary = "Mission cancelled by user; approval was declined.",
                updatedAt = System.currentTimeMillis()
            )
            _activeMission.value = updated
            persistMission(updated)
            Log.i(TAG, "Mission $missionId rejected by user.")
        }
    }

    /** Requests a safe pause after the current tool action returns. */
    suspend fun pauseMission(missionId: String): Boolean = mutex.withLock {
        val current = _activeMission.value ?: return@withLock false
        if (current.missionId != missionId ||
            current.status !in setOf(MissionOverallStatus.EXECUTING, MissionOverallStatus.VERIFYING)
        ) return@withLock false

        if (isLlmPlannedMission(current)) {
            val planner = llmPlanner ?: return@withLock false
            planner.requestPause()
            val requested = current.copy(
                outcomeSummary = "LLM planner pause requested; waiting for the current action to reach a safe boundary.",
                updatedAt = System.currentTimeMillis()
            )
            _activeMission.value = requested
            persistMission(requested, current.currentStepIndex)
        } else {
            pauseRequestedMissions.add(missionId)
            val requested = current.copy(
                outcomeSummary = "Pause requested; the current action will finish before execution stops.",
                updatedAt = System.currentTimeMillis()
            )
            _activeMission.value = requested
            persistMission(requested, current.currentStepIndex)
        }
        true
    }

    /** Resumes a paused mission from verified steps only; unverified actions are never replayed. */
    suspend fun resumeMission(context: Context?, missionId: String): Boolean = mutex.withLock {
        val current = _activeMission.value ?: return@withLock false
        if (current.missionId != missionId || current.status != MissionOverallStatus.PAUSED) {
            return@withLock false
        }
        if (current.steps.any { it.status == MissionStepStatus.UNVERIFIED }) {
            Log.w(TAG, "Paused mission contains an unverified action and cannot be replayed.")
            return@withLock false
        }

        pauseRequestedMissions.remove(missionId)
        cancelRequestedMissions.remove(missionId)
        val resumed = current.copy(
            status = MissionOverallStatus.EXECUTING,
            outcomeSummary = if (isLlmPlannedMission(current)) "LLM planner resuming" else "Mission resumed by user.",
            updatedAt = System.currentTimeMillis()
        )
        _activeMission.value = resumed
        persistMission(resumed, current.currentStepIndex)
        engineScope.launch {
            if (isLlmPlannedMission(current)) {
                continuePausedLlmMission(context, resumed)
            } else {
                executeMission(context, missionId)
            }
        }
        true
    }

    private suspend fun continuePausedLlmMission(context: Context?, mission: MissionDefinition) {
        val planner = llmPlanner ?: run {
            persistLlmPlannerOutcome(
                mission,
                com.jarvis.assistant.automation.agent.LlmMissionExecutionResult(
                    false, "LLM planner is unavailable; the paused mission was not resumed.",
                    mission.steps.size, emptyList(), "PLANNER_UNAVAILABLE"
                ),
                context
            )
            return
        }
        planner.resetCancellation()
        val verifiedSteps = mission.steps.filter {
            it.status == MissionStepStatus.COMPLETED && it.verificationEvidence?.isVerified == true
        }
        val history = verifiedSteps.mapIndexed { index, step ->
            com.jarvis.assistant.automation.agent.LlmPlannerStepRecord(
                stepIndex = index + 1,
                toolName = ToolRegistry.resolveToolName(step.toolName),
                arguments = step.parameters,
                isVerified = true,
                observation = step.verificationEvidence!!.details
            )
        }
        val result = planner.planAndExecute(
            goal = buildPlannerGoal(mission.goal, mission.userConstraints),
            allowedToolNames = MissionRoutePolicy.allowedTools(mission.userConstraints),
            context = context,
            initialHistory = history,
            onStepStarted = { toolName, args -> checkpointLlmStepStarted(mission, toolName, args) },
            onStepRecorded = { record -> checkpointLlmStepRecorded(mission, record) }
        ) { toolName, args ->
            val step = MissionStep(
                title = "LLM Step: $toolName",
                toolName = toolName,
                parameters = args,
                riskLevel = ToolRegistry.getTool(toolName)?.riskLevel ?: MissionRisk.LOW
            )
            val (success, evidence) = executeSingleStep(step, context)
            Pair(success && evidence.isVerified, evidence.details)
        }
        persistLlmPlannerOutcome(mission, result, context)
    }

    /** Clears the execution lock after the user explicitly reviews an unverified outcome. */
    suspend fun acknowledgeUnverifiedMission(missionId: String): Boolean = mutex.withLock {
        val current = _activeMission.value ?: return@withLock false
        if (current.missionId != missionId || current.status != MissionOverallStatus.UNVERIFIED) {
            return@withLock false
        }
        val acknowledged = current.copy(
            status = MissionOverallStatus.CANCELLED,
            outcomeSummary = "User acknowledged that the final outcome could not be verified. No automatic replay was performed.",
            updatedAt = System.currentTimeMillis()
        )
        if (!persistMission(acknowledged, current.currentStepIndex)) {
            _activeMission.value = current.copy(
                outcomeSummary = "Acknowledgement could not be saved. The mission remains locked for manual review.",
                updatedAt = System.currentTimeMillis()
            )
            return@withLock false
        }
        _activeMission.value = acknowledged
        true
    }

    /**
     * Cancels an active mission cleanly.
     */
    fun requestUserCancellation() {
        val id = _activeMission.value?.missionId ?: return
        engineScope.launch { cancelMission(id) }
    }

    suspend fun cancelMission(missionId: String, reason: String = "User requested cancellation") = mutex.withLock {
        val current = _activeMission.value ?: return@withLock
        if (current.missionId != missionId || current.isFinished) return@withLock

        pauseRequestedMissions.remove(missionId)
        val isExecuting = current.status in setOf(MissionOverallStatus.EXECUTING, MissionOverallStatus.VERIFYING)
        if (isExecuting && isLlmPlannedMission(current)) {
            val planner = llmPlanner
            if (planner == null) {
                val unresolved = current.copy(
                    status = MissionOverallStatus.UNVERIFIED,
                    outcomeSummary = "LLM planner is unavailable while cancellation was requested. The in-flight outcome is unknown; manual review is required.",
                    updatedAt = System.currentTimeMillis()
                )
                _activeMission.value = unresolved
                persistMission(unresolved, current.currentStepIndex)
            } else {
                planner.cancel()
                val requested = current.copy(
                    outcomeSummary = "LLM planner cancellation requested; waiting for the current action to return.",
                    updatedAt = System.currentTimeMillis()
                )
                _activeMission.value = requested
                persistMission(requested, current.currentStepIndex)
                Log.i(TAG, "LLM mission cancellation requested; waiting for a safe execution boundary.")
            }
        } else if (isExecuting) {
            cancelRequestedMissions.add(missionId)
            val requested = current.copy(
                outcomeSummary = "Cancellation requested; the current action will finish before the mission stops.",
                updatedAt = System.currentTimeMillis()
            )
            _activeMission.value = requested
            persistMission(requested, current.currentStepIndex)
            Log.i(TAG, "Mission cancellation requested; waiting for a safe execution boundary.")
        } else {
            val updated = current.copy(
                status = MissionOverallStatus.CANCELLED,
                outcomeSummary = "Mission cancelled: $reason",
                updatedAt = System.currentTimeMillis()
            )
            _activeMission.value = updated
            persistMission(updated, current.currentStepIndex)
            Log.i(TAG, "Mission $missionId cancelled; user-provided reason omitted from logs")
        }
    }

    /**
     * Main sequential execution loop.
     */
    private suspend fun executeMission(context: Context?, missionId: String) {
        var mission = mutex.withLock {
            val current = _activeMission.value ?: return
            if (current.missionId != missionId ||
                current.status !in setOf(MissionOverallStatus.PLANNING, MissionOverallStatus.EXECUTING)
            ) return
            current.copy(status = MissionOverallStatus.EXECUTING, updatedAt = System.currentTimeMillis())
                .also { _activeMission.value = it }
        }
        persistMission(mission)

        val unverifiedNotes = mutableListOf<String>()
        val updatedSteps = mission.steps.toMutableList()
        if (updatedSteps.isEmpty()) {
            val failed = mission.copy(
                status = MissionOverallStatus.FAILED,
                outcomeSummary = "No executable mission steps were produced. Nothing was reported as completed.",
                updatedAt = System.currentTimeMillis()
            )
            _activeMission.value = failed
            persistMission(failed)
            return
        }
        var completedCount = 0

        for (index in updatedSteps.indices) {
            mission = _activeMission.value ?: break
            if (cancelRequestedMissions.remove(missionId)) {
                if (updatedSteps[index].status == MissionStepStatus.PENDING) {
                    updatedSteps[index] = updatedSteps[index].copy(
                        status = MissionStepStatus.CANCELLED,
                        failureReason = "Mission cancelled before this step started."
                    )
                }
                val cancelled = mission.copy(
                    steps = updatedSteps.toList(),
                    currentStepIndex = index,
                    status = MissionOverallStatus.CANCELLED,
                    outcomeSummary = "Mission cancelled after the previous action reached a safe boundary.",
                    updatedAt = System.currentTimeMillis()
                )
                _activeMission.value = cancelled
                persistMission(cancelled, index)
                return
            }
            if (pauseRequestedMissions.remove(missionId)) {
                val hasUnverifiedOutcome = updatedSteps.any { it.status == MissionStepStatus.UNVERIFIED }
                val paused = mission.copy(
                    steps = updatedSteps.toList(),
                    currentStepIndex = index,
                    status = if (hasUnverifiedOutcome) MissionOverallStatus.UNVERIFIED else MissionOverallStatus.PAUSED,
                    outcomeSummary = if (hasUnverifiedOutcome) {
                        "Pause reached a safe boundary, but an action outcome is unverified. Manual review is required."
                    } else {
                        "Mission paused after the current action reached a safe boundary."
                    },
                    unverifiedDisclaimers = if (hasUnverifiedOutcome) {
                        updatedSteps.filter { it.status == MissionStepStatus.UNVERIFIED }.mapNotNull { it.failureReason }
                    } else mission.unverifiedDisclaimers,
                    updatedAt = System.currentTimeMillis()
                )
                _activeMission.value = paused
                persistMission(paused, index)
                return
            }
            if (mission.status == MissionOverallStatus.CANCELLED) {
                Log.i(TAG, "Mission execution aborted: mission is cancelled.")
                break
            }

            var currentStep = updatedSteps[index]

            // Resume only from work that has not already been verified. This prevents
            // approval/recovery from repeating completed actions, including idempotent ones.
            if (currentStep.status == MissionStepStatus.COMPLETED &&
                currentStep.verificationEvidence?.isVerified == true
            ) {
                completedCount++
                continue
            }

            // 1. Idempotency Check: Skip already completed non-idempotent steps
            if (!currentStep.isIdempotent && completedNonIdempotentSteps.contains(currentStep.stepId)) {
                Log.i(TAG, "Skipping an already completed non-idempotent step; title omitted from logs")
                continue
            }

            // 2. Precondition & Tool Validation Check
            val validation = ToolRegistry.validate(currentStep.toolName, currentStep.parameters, context)
            when (validation) {
                is ToolValidationResult.InvalidParameters -> {
                    currentStep = currentStep.copy(status = MissionStepStatus.BLOCKED,
                        failureReason = "Invalid parameter types: ${validation.fields.joinToString()}")
                    updatedSteps[index] = currentStep
                    finalizeFailure(mission, updatedSteps, index, currentStep.failureReason!!, completedCount, unverifiedNotes)
                    return
                }
                is ToolValidationResult.MissingParameters -> {
                    currentStep = currentStep.copy(
                        status = MissionStepStatus.BLOCKED,
                        failureReason = "Missing required parameters: ${validation.missingParams.joinToString()}"
                    )
                    updatedSteps[index] = currentStep
                    finalizeFailure(mission, updatedSteps, index, currentStep.failureReason!!, completedCount, unverifiedNotes)
                    return
                }
                is ToolValidationResult.MissingPermissions -> {
                    currentStep = currentStep.copy(
                        status = MissionStepStatus.BLOCKED,
                        failureReason = "Missing permissions: ${validation.missingPermissions.joinToString()}"
                    )
                    updatedSteps[index] = currentStep
                    finalizeFailure(mission, updatedSteps, index, currentStep.failureReason!!, completedCount, unverifiedNotes)
                    return
                }
                is ToolValidationResult.AccessibilityUnavailable -> {
                    currentStep = currentStep.copy(
                        status = MissionStepStatus.BLOCKED,
                        failureReason = validation.guidance
                    )
                    updatedSteps[index] = currentStep
                    finalizeFailure(mission, updatedSteps, index, currentStep.failureReason!!, completedCount, unverifiedNotes)
                    return
                }
                is ToolValidationResult.UnknownTool -> {
                    currentStep = currentStep.copy(
                        status = MissionStepStatus.BLOCKED,
                        failureReason = "Unknown tool '${validation.toolName}'"
                    )
                    updatedSteps[index] = currentStep
                    finalizeFailure(mission, updatedSteps, index, currentStep.failureReason!!, completedCount, unverifiedNotes)
                    return
                }
                ToolValidationResult.Valid -> Unit
            }

            var dispatchReservation: Pair<String, Long>? = null
            // 3. Deduplication Check for High Consequential Actions (60s Safety Window)
            if (currentStep.riskLevel == MissionRisk.HIGH_CONSEQUENTIAL) {
                val actionKey = try {
                    MissionActionIdentity.key(currentStep.toolName, currentStep.parameters)
                } catch (_: IllegalArgumentException) {
                    currentStep = currentStep.copy(status = MissionStepStatus.BLOCKED,
                        failureReason = "Action arguments could not be safely identified; execution was not attempted.")
                    updatedSteps[index] = currentStep
                    finalizeFailure(mission, updatedSteps, index, currentStep.failureReason!!, completedCount, unverifiedNotes)
                    return
                }
                val lastRun = MissionActionIdentity.previousTimestamp(currentStep.toolName, currentStep.parameters, recentConsequentialActions)
                val now = System.currentTimeMillis()
                if (now - lastRun < 60_000L) {
                    val skippedEvidence = MissionVerificationEvidence(
                        evidenceType = EvidenceType.UNVERIFIED,
                        isVerified = false,
                        details = "Skipped duplicate consequential action within safety cooldown window."
                    )
                    currentStep = currentStep.copy(
                        status = MissionStepStatus.BLOCKED,
                        failureReason = "Duplicate consequential action detected within 60s cooldown.",
                        verificationEvidence = skippedEvidence
                    )
                    updatedSteps[index] = currentStep
                    unverifiedNotes.add("Step '${currentStep.title}' was blocked to prevent duplicate consequential operations.")
                    continue
                }
                recentConsequentialActions[actionKey] = now
                dispatchReservation = actionKey to now
            }

            // 4. Mark step as running
            currentStep = currentStep.copy(
                status = MissionStepStatus.RUNNING,
                startedAt = System.currentTimeMillis()
            )
            updatedSteps[index] = currentStep
            mission = mission.copy(steps = updatedSteps.toList(), currentStepIndex = index)
            _activeMission.value = mission
            if (!persistMission(mission, index)) {
                dispatchReservation?.let { (key, time) -> recentConsequentialActions.remove(key, time) }
                currentStep = currentStep.copy(
                    status = MissionStepStatus.BLOCKED,
                    failureReason = "The in-flight checkpoint could not be saved. This action was not attempted."
                )
                updatedSteps[index] = currentStep
                finalizeFailure(
                    mission, updatedSteps, index, currentStep.failureReason!!,
                    completedCount, unverifiedNotes
                )
                return
            }

            // 5. Execute through the shared self-healing policy while retaining
            // MissionEngine as the sole mission/ToolRegistry execution authority.
            var stepSuccess = false
            var actionAttempted = false
            var evidence = MissionVerificationEvidence(
                evidenceType = EvidenceType.UNVERIFIED,
                isVerified = false,
                details = "No verifier attached."
            )
            val registeredTool = ToolRegistry.getTool(currentStep.toolName)
            val consequential = !currentStep.isIdempotent || registeredTool?.isIdempotent != true ||
                currentStep.riskLevel == MissionRisk.HIGH_CONSEQUENTIAL ||
                registeredTool?.riskLevel == MissionRisk.HIGH_CONSEQUENTIAL
            val budget = MissionExecutionBudget.from(
                requestedTimeoutMs = currentStep.timeoutMs,
                requestedRetries = currentStep.maxRetries,
                // This step already polls within its deadline. Do not restart it on a new
                // accessibility connection if permission was lost during the first observation.
                registryAllowsRetry = registeredTool?.isIdempotent == true &&
                    ToolRegistry.resolveToolName(currentStep.toolName) != "wait_for_screen_text",
                stepAllowsRetry = currentStep.isIdempotent,
                consequential = consequential,
            )
            val selfHealingStep = SelfHealingAgentLoop.TaskStep(
                stepId = currentStep.stepId,
                title = currentStep.title,
                toolName = ToolRegistry.resolveToolName(currentStep.toolName),
                arguments = currentStep.parameters.filterValues { it != null }.mapValues { it.value!! },
                expectedOutcome = currentStep.expectedEvidence,
                isConsequential = consequential,
                maxRetries = budget.maxRetries
            )
            val selfHealingMission = SelfHealingAgentLoop.MissionPlan(
                missionId = mission.missionId,
                goal = mission.goal,
                steps = listOf(selfHealingStep)
            )
            var lastActionEvidence = evidence
            val selfHealingOutcome = withTimeoutOrNull(budget.overallTimeoutMs) {
                SelfHealingAgentLoop.executeStepWithSelfHealing(
                    step = selfHealingStep,
                    mission = selfHealingMission,
                    isCancelled = {
                        cancelRequestedMissions.contains(missionId) ||
                            (!actionAttempted && pauseRequestedMissions.contains(missionId))
                    },
                    userApproved = mission.approvalState == MissionApprovalState.APPROVED,
                    executeAction = {
                        val actionResult = withTimeoutOrNull(budget.attemptTimeoutMs) {
                            actionAttempted = true
                            executeSingleStep(currentStep, context, mission.approvalState == MissionApprovalState.APPROVED)
                        }
                        if (actionResult == null) {
                            lastActionEvidence = MissionVerificationEvidence(
                                evidenceType = EvidenceType.UNVERIFIED,
                                isVerified = false,
                                details = "The tool timed out after dispatch; its effect is unknown. No automatic retry.",
                            )
                            // Timeout is not proof that nothing happened. Fail closed against duplicate effects.
                            ActionOutcomeResult(isVerified = false, stateMutated = true, message = lastActionEvidence.details)
                        } else {
                            lastActionEvidence = actionResult.second
                            ActionOutcomeResult(
                                isVerified = actionResult.first && actionResult.second.isVerified,
                                stateMutated = actionResult.first,
                                message = actionResult.second.details,
                            )
                        }
                    },
                    attemptRecovery = {
                        val tool = ToolRegistry.getTool(currentStep.toolName)
                        if (tool?.requiresAccessibility == true) {
                            val refreshed = ScreenGroundingEngine.captureScreen(JarvisAccessibilityService.instance)
                            refreshed.isFresh && refreshed.elements.isNotEmpty() && !refreshed.isSecureWindow
                        } else {
                            delay(150L)
                            true
                        }
                    }
                )
            }

            if (!actionAttempted) {
                dispatchReservation?.let { (key, time) -> recentConsequentialActions.remove(key, time) }
            }

            when (selfHealingOutcome) {
                null -> {
                    // A timeout after the tool started cannot prove that there was no side effect.
                    stepSuccess = actionAttempted
                    evidence = MissionVerificationEvidence(
                        evidenceType = EvidenceType.UNVERIFIED,
                        isVerified = false,
                        details = if (actionAttempted) {
                            "The mission timed out after a tool started. Its effect is unknown; no automatic replay."
                        } else {
                            "The mission timed out before starting the tool."
                        }
                    )
                }
                SelfHealingAgentLoop.StepOutcome.SUCCESS -> {
                    stepSuccess = true
                    evidence = lastActionEvidence
                }
                SelfHealingAgentLoop.StepOutcome.UNVERIFIED_TIMEOUT -> {
                    // Preserve a possibly-mutated action as unverified and stop the mission below.
                    stepSuccess = true
                    evidence = lastActionEvidence.copy(
                        evidenceType = EvidenceType.UNVERIFIED,
                        isVerified = false,
                        details = selfHealingStep.executionMessage.ifBlank { lastActionEvidence.details }
                    )
                }
                SelfHealingAgentLoop.StepOutcome.CANCELLED -> {
                    stepSuccess = false
                    evidence = lastActionEvidence.copy(
                        evidenceType = EvidenceType.UNVERIFIED,
                        isVerified = false,
                        details = selfHealingStep.executionMessage.ifBlank { "Execution cancelled." }
                    )
                }
                SelfHealingAgentLoop.StepOutcome.APPROVAL_REQUIRED -> {
                    stepSuccess = false
                    evidence = lastActionEvidence.copy(
                        evidenceType = EvidenceType.UNVERIFIED,
                        isVerified = false,
                        details = selfHealingStep.executionMessage.ifBlank { "Action requires approval." }
                    )
                }
                SelfHealingAgentLoop.StepOutcome.RECOVERABLE_FAILURE,
                SelfHealingAgentLoop.StepOutcome.FATAL_FAILURE -> {
                    stepSuccess = false
                    evidence = lastActionEvidence.copy(
                        evidenceType = EvidenceType.UNVERIFIED,
                        isVerified = false,
                        details = selfHealingStep.executionMessage.ifBlank { lastActionEvidence.details }
                    )
                }
            }

            if (cancelRequestedMissions.remove(missionId)) {
                val cancelledStepStatus = when {
                    !actionAttempted -> MissionStepStatus.CANCELLED
                    stepSuccess && evidence.isVerified -> MissionStepStatus.COMPLETED
                    stepSuccess || !currentStep.isIdempotent -> MissionStepStatus.UNVERIFIED
                    else -> MissionStepStatus.FAILED
                }
                currentStep = currentStep.copy(
                    status = cancelledStepStatus,
                    verificationEvidence = evidence,
                    failureReason = if (cancelledStepStatus == MissionStepStatus.UNVERIFIED) {
                        "Cancellation arrived while this action's outcome could not be fully verified."
                    } else currentStep.failureReason,
                    completedAt = System.currentTimeMillis()
                )
                updatedSteps[index] = currentStep
                if (cancelledStepStatus == MissionStepStatus.COMPLETED && !currentStep.isIdempotent) {
                    completedNonIdempotentSteps.add(currentStep.stepId)
                }
                val cancelled = (_activeMission.value ?: mission).copy(
                    steps = updatedSteps.toList(),
                    currentStepIndex = index,
                    status = if (cancelledStepStatus == MissionStepStatus.UNVERIFIED) {
                        MissionOverallStatus.UNVERIFIED
                    } else {
                        MissionOverallStatus.CANCELLED
                    },
                    outcomeSummary = if (cancelledStepStatus == MissionStepStatus.UNVERIFIED) {
                        "Cancellation reached a safe boundary, but the last non-idempotent action outcome is unverified. Manual review is required."
                    } else {
                        "Mission cancelled after the current action returned; recorded evidence was preserved."
                    },
                    updatedAt = System.currentTimeMillis()
                )
                _activeMission.value = cancelled
                persistMission(cancelled, index)
                return
            }

            if (!actionAttempted && pauseRequestedMissions.remove(missionId)) {
                // Restore the step to pending only when its execution callback was never entered.
                updatedSteps[index] = currentStep.copy(status = MissionStepStatus.PENDING, startedAt = null)
                val paused = (_activeMission.value ?: mission).copy(
                    steps = updatedSteps.toList(),
                    status = MissionOverallStatus.PAUSED,
                    outcomeSummary = "Mission paused before the next action started.",
                    updatedAt = System.currentTimeMillis()
                )
                if (persistMission(paused, index)) {
                    _activeMission.value = paused
                } else {
                    val unresolved = paused.copy(
                        status = MissionOverallStatus.UNVERIFIED,
                        outcomeSummary = "The pause checkpoint could not be saved. No action was attempted; manual review is required."
                    )
                    _activeMission.value = unresolved
                    persistMission(unresolved, index)
                }
                return
            }

            // 6. Verify Outcome
            if (stepSuccess) {
                val stepStatus = if (evidence.isVerified) MissionStepStatus.COMPLETED else MissionStepStatus.UNVERIFIED
                currentStep = currentStep.copy(
                    status = stepStatus,
                    verificationEvidence = evidence,
                    completedAt = System.currentTimeMillis()
                )
                if (!currentStep.isIdempotent) {
                    completedNonIdempotentSteps.add(currentStep.stepId)
                }
                completedCount++
                if (!evidence.isVerified) {
                    unverifiedNotes.add("Step '${currentStep.title}' executed, but physical verification was incomplete: ${evidence.details}")
                }
            } else {
                currentStep = currentStep.copy(
                    status = MissionStepStatus.FAILED,
                    failureReason = evidence.details,
                    verificationEvidence = evidence,
                    completedAt = System.currentTimeMillis()
                )
                updatedSteps[index] = currentStep
                unverifiedNotes.add("Step '${currentStep.title}' failed: ${evidence.details}")

                finalizeFailure(mission, updatedSteps, index, evidence.details, completedCount, unverifiedNotes)
                persistMission(_activeMission.value ?: mission, index)
                return
            }

            updatedSteps[index] = currentStep
            mission = mission.copy(steps = updatedSteps.toList(), currentStepIndex = index)
            _activeMission.value = mission
            if (!persistMission(mission, index)) {
                val persistenceFailure = currentStep.copy(
                    status = MissionStepStatus.UNVERIFIED,
                    failureReason = "The action returned, but its result checkpoint could not be saved. Manual review is required."
                )
                updatedSteps[index] = persistenceFailure
                val unresolved = mission.copy(
                    steps = updatedSteps.toList(),
                    status = MissionOverallStatus.UNVERIFIED,
                    outcomeSummary = "Mission stopped because an action result could not be durably saved. No later steps were executed.",
                    unverifiedDisclaimers = unverifiedNotes + persistenceFailure.failureReason.orEmpty(),
                    updatedAt = System.currentTimeMillis()
                )
                _activeMission.value = unresolved
                persistMission(unresolved, index)
                return
            }
            if (currentStep.status == MissionStepStatus.UNVERIFIED) {
                val unresolved = mission.copy(
                    status = MissionOverallStatus.UNVERIFIED,
                    outcomeSummary = "Mission stopped because an action may have changed real state but could not be verified. Later steps were not executed.",
                    unverifiedDisclaimers = unverifiedNotes.toList(),
                    updatedAt = System.currentTimeMillis()
                )
                _activeMission.value = unresolved
                persistMission(unresolved, index)
                return
            }
        }

        if (cancelRequestedMissions.remove(missionId)) {
            val cancelled = (_activeMission.value ?: mission).copy(
                steps = updatedSteps.toList(),
                currentStepIndex = updatedSteps.indexOfFirst { it.status != MissionStepStatus.COMPLETED }.coerceAtLeast(0),
                status = MissionOverallStatus.CANCELLED,
                outcomeSummary = "Mission cancelled after the current action returned; its recorded evidence was preserved.",
                updatedAt = System.currentTimeMillis()
            )
            _activeMission.value = cancelled
            persistMission(cancelled, cancelled.currentStepIndex)
            return
        }

        if (pauseRequestedMissions.remove(missionId) && updatedSteps.any { it.status != MissionStepStatus.COMPLETED }) {
            val hasUnverifiedOutcome = updatedSteps.any { it.status == MissionStepStatus.UNVERIFIED }
            val paused = (_activeMission.value ?: mission).copy(
                steps = updatedSteps.toList(),
                currentStepIndex = updatedSteps.indexOfFirst { it.status != MissionStepStatus.COMPLETED }.coerceAtLeast(0),
                status = if (hasUnverifiedOutcome) MissionOverallStatus.UNVERIFIED else MissionOverallStatus.PAUSED,
                outcomeSummary = if (hasUnverifiedOutcome) {
                    "Pause reached a safe boundary, but an action outcome is unverified. Manual review is required."
                } else {
                    "Mission paused after the current action reached a safe boundary."
                },
                unverifiedDisclaimers = if (hasUnverifiedOutcome) {
                    updatedSteps.filter { it.status == MissionStepStatus.UNVERIFIED }.mapNotNull { it.failureReason }
                } else mission.unverifiedDisclaimers,
                updatedAt = System.currentTimeMillis()
            )
            _activeMission.value = paused
            persistMission(paused, paused.currentStepIndex)
            return
        }

        // 7. Finalize Overall Mission Outcome Truthfully
        val finalStatus = when {
            unverifiedNotes.isNotEmpty() -> MissionOverallStatus.UNVERIFIED
            completedCount < updatedSteps.size && completedCount > 0 -> MissionOverallStatus.PARTIALLY_COMPLETED
            completedCount == updatedSteps.size -> MissionOverallStatus.COMPLETED
            else -> MissionOverallStatus.FAILED
        }

        val finalSummary = when (finalStatus) {
            MissionOverallStatus.COMPLETED ->
                "Mission '${mission.goal}' completed and fully verified with evidence."
            MissionOverallStatus.UNVERIFIED ->
                "Mission executed with unverified observations: ${unverifiedNotes.joinToString("; ")}"
            MissionOverallStatus.PARTIALLY_COMPLETED ->
                "Mission partially completed ($completedCount/${updatedSteps.size} steps). Observations: ${unverifiedNotes.joinToString("; ")}"
            else ->
                "Mission could not be completed."
        }

        val finalizedMission = mission.copy(
            steps = updatedSteps.toList(),
            status = finalStatus,
            outcomeSummary = finalSummary,
            unverifiedDisclaimers = unverifiedNotes,
            updatedAt = System.currentTimeMillis()
        )
        _activeMission.value = finalizedMission
        persistMission(finalizedMission, updatedSteps.size)
        Log.i(TAG, "Mission finalized with status $finalStatus; outcome text omitted from logs")
    }

    private suspend fun finalizeFailure(
        mission: MissionDefinition,
        updatedSteps: List<MissionStep>,
        failedIndex: Int,
        reason: String,
        completedCount: Int,
        unverifiedNotes: List<String>
    ) {
        pauseRequestedMissions.remove(mission.missionId)
        cancelRequestedMissions.remove(mission.missionId)
        val hasUnverifiedOutcome = unverifiedNotes.isNotEmpty() ||
            updatedSteps.any { it.status == MissionStepStatus.UNVERIFIED }
        val finalStatus = when {
            hasUnverifiedOutcome -> MissionOverallStatus.UNVERIFIED
            completedCount > 0 -> MissionOverallStatus.PARTIALLY_COMPLETED
            else -> MissionOverallStatus.FAILED
        }
        val failedStepTitle = updatedSteps.getOrNull(failedIndex)?.title ?: "unknown step"
        val finalized = mission.copy(
            steps = updatedSteps,
            status = finalStatus,
            outcomeSummary = "Mission stopped at step '$failedStepTitle': $reason",
            unverifiedDisclaimers = unverifiedNotes,
            updatedAt = System.currentTimeMillis()
        )
        _activeMission.value = finalized
        persistMission(finalized, failedIndex)
    }

    /**
     * Executes one already-planned council step through the same validation and platform
     * execution path used by regular missions. Missing context, tools, permissions, or
     * integrations are returned as failures; this method never fabricates success.
     */
    suspend fun executeStepForCouncil(
        step: MissionStep,
        context: Context?
    ): Pair<Boolean, MissionVerificationEvidence> {
        if (context == null) {
            return Pair(false, MissionVerificationEvidence(
                EvidenceType.UNVERIFIED, false, "Context unavailable; execution was not attempted."
            ))
        }

        return when (val validation = ToolRegistry.validate(step.toolName, step.parameters, context)) {
            is ToolValidationResult.InvalidParameters -> Pair(false, MissionVerificationEvidence(
                EvidenceType.UNVERIFIED, false, "Invalid parameter types: ${validation.fields.joinToString()}; execution was not attempted."
            ))
            ToolValidationResult.Valid -> executeSingleStep(step, context)
            is ToolValidationResult.UnknownTool -> Pair(false, MissionVerificationEvidence(
                EvidenceType.UNVERIFIED, false, "Unknown tool '${validation.toolName}'; execution was not attempted."
            ))
            is ToolValidationResult.MissingParameters -> Pair(false, MissionVerificationEvidence(
                EvidenceType.UNVERIFIED, false, "Missing required parameters: ${validation.missingParams.joinToString()}."
            ))
            is ToolValidationResult.MissingPermissions -> Pair(false, MissionVerificationEvidence(
                EvidenceType.UNVERIFIED, false, "Missing Android permissions: ${validation.missingPermissions.joinToString()}."
            ))
            is ToolValidationResult.AccessibilityUnavailable -> Pair(false, MissionVerificationEvidence(
                EvidenceType.UNVERIFIED, false, validation.guidance
            ))
        }
    }

    /**
     * Executes a single step with component health tracking. Only verified success resets health;
     * transient failures are recorded, while non-idempotent actions are never replayed here.
     */
    private suspend fun executeSingleStep(
        step: MissionStep,
        context: Context?,
        isApprovedByUser: Boolean = false
    ): Pair<Boolean, MissionVerificationEvidence> {
        val component = "mission_tool:${step.toolName}"
        if (toolExecutor == null && ReliabilityCoordinator.getComponentState(component) == SystemHealthState.UNAVAILABLE) {
            return Pair(false, MissionVerificationEvidence(
                EvidenceType.UNVERIFIED,
                false,
                "Tool '${step.toolName}' is temporarily blocked by the reliability circuit breaker after repeated recoverable failures."
            ))
        }

        val result = try {
            executeSingleStepInternal(step, context, isApprovedByUser)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Pair(false, MissionVerificationEvidence(
                EvidenceType.UNVERIFIED,
                false,
                "Tool execution failed (${error.javaClass.simpleName})."
            ))
        }

        if (toolExecutor == null) {
            if (result.first && result.second.isVerified) {
                ReliabilityCoordinator.resetComponent(component)
            } else if (step.isIdempotent && isRecoverableToolFailure(result.second.details)) {
                ReliabilityCoordinator.reportDiagnostic(
                    DiagnosticEvent(
                        category = classifyToolFailure(result.second.details),
                        component = component,
                        rawMessage = result.second.details,
                        isRecoverable = true
                    )
                )
            }
        }
        return result
    }

    private fun isRecoverableToolFailure(details: String): Boolean {
        val normalized = details.lowercase(Locale.ROOT)
        return listOf(
            "timeout", "timed out", "temporarily unavailable", "service disconnected",
            "connection lost", "hardware unavailable", "execution threw", "exception",
            "provider failure", "camera unavailable", "audio record", "database unavailable"
        ).any(normalized::contains)
    }

    private fun classifyToolFailure(details: String): ErrorCategory {
        val normalized = details.lowercase(Locale.ROOT)
        return when {
            "timeout" in normalized || "timed out" in normalized -> ErrorCategory.NETWORK_TIMEOUT
            "camera" in normalized || "audio" in normalized || "hardware" in normalized -> ErrorCategory.HARDWARE_UNAVAILABLE
            "provider" in normalized || "model" in normalized || "gemini" in normalized -> ErrorCategory.PROVIDER_FAILURE
            else -> ErrorCategory.SERVICE_DISCONNECTED
        }
    }

    /** Use only the package identity from the same authorized accessibility connection. */
    private suspend fun awaitForegroundPackage(
        context: Context,
        expected: String?,
        requiredService: JarvisAccessibilityService? = null,
    ): String? {
        if (expected.isNullOrBlank()) return null
        val service = requiredService ?: JarvisAccessibilityService.instance ?: return null
        val token = service.connectionToken
        val keyguard = context.getSystemService(android.app.KeyguardManager::class.java) ?: return null
        if (token <= 0L) return null
        return ForegroundPackageWaiter.await(expected) {
            withContext(Dispatchers.Main.immediate) {
                if (keyguard.isDeviceLocked || keyguard.isKeyguardLocked ||
                    JarvisAccessibilityService.instance !== service || service.connectionToken != token
                ) return@withContext null
                val root = service.getActiveRootNode()
                try {
                    root?.takeIf { it.isVisibleToUser }?.packageName?.toString()
                } finally {
                    service.recycleOwnedNode(root)
                }
            }
        }
    }

    /**
     * A mission may only use a fresh read-only snapshot from the original connection.
     * A null snapshot ends a screen wait; it must never prove a label is absent.
     */
    private fun readableMissionScreen(
        context: Context,
        service: JarvisAccessibilityService,
        connectionToken: Long,
    ): ScreenContext? {
        val keyguard = context.getSystemService(android.app.KeyguardManager::class.java) ?: return null
        fun allowedNow(): Boolean = connectionToken > 0L &&
            service === JarvisAccessibilityService.instance && service.connectionToken == connectionToken &&
            !keyguard.isDeviceLocked && !keyguard.isKeyguardLocked &&
            !com.jarvis.assistant.automation.accessibility.FinancialScreenPolicy.projectionBlocked
        if (!allowedNow()) return null

        val screen = ScreenGroundingEngine.captureScreen(service, forReadOnly = true)
        return screen.takeIf {
            allowedNow() && it.connectionToken == connectionToken && it.isFresh &&
                it.windowRevision == JarvisAccessibilityService.uiChanges.value.revision &&
                it.foregroundPackage.isNotBlank() && !it.isSecureWindow &&
                !com.jarvis.assistant.automation.accessibility.FinancialScreenPolicy.isProtected(it.foregroundPackage) &&
                it.elements.none { element -> element.isPassword || element.isProtected }
        }
    }

    private fun visibleMissionLabels(screen: ScreenContext): Sequence<String> =
        screen.elements.asSequence()
            .filter { it.isVisibleToUser && !it.isEditable && it.packageName == screen.foregroundPackage }
            .map { it.displayLabel }.filter { it.isNotBlank() }

    /**
     * Executes a single step using registered hook or real platform tool integrations.
     */
    private suspend fun executeSingleStepInternal(
        step: MissionStep,
        context: Context?,
        isApprovedByUser: Boolean = false
    ): Pair<Boolean, MissionVerificationEvidence> {
        val customHook = toolExecutor
        if (customHook != null) {
            return try {
                customHook(step, context)
            } catch (e: Exception) {
                Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Execution threw: ${e.javaClass.simpleName}"))
            }
        }

        if (context == null) {
            return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Android context unavailable; action was not executed."))
        }

        val appContext = context.applicationContext
        val app = appContext as? JarvisApp
        val visual = VisualTaskOrchestrator.getInstance()

        return when (step.toolName) {
            "inspect_screen" -> {
                val screen = withContext(Dispatchers.Main.immediate) {
                    val service = JarvisAccessibilityService.instance ?: return@withContext null
                    readableMissionScreen(context, service, service.connectionToken)
                }
                if (screen == null || screen.foregroundPackage == context.packageName) {
                    Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Private, secure or unavailable screen; no UI content shared."))
                } else {
                    val labels = visibleMissionLabels(screen)
                        .filterNot { com.jarvis.assistant.automation.notification.NotificationPrivacyFilter.sanitize("", it).containsCredential }
                        .map { it.take(120) }.distinct().take(45).toList()
                    Pair(labels.isNotEmpty(), MissionVerificationEvidence(EvidenceType.TEXT_MATCH, labels.isNotEmpty(),
                        "Visible controls in ${screen.foregroundPackage}: " + labels.joinToString(" | ")))
                }
            }
            "wait_for_screen_text" -> {
                val packageName = step.parameters["package_name"] as? String ?: ""
                val text = step.parameters["text"] as? String ?: ""
                val present = step.parameters["present"] as? Boolean ?: true
                val timeout = (step.parameters["timeout_ms"] as? Number)?.toLong() ?: 5000L
                val service = JarvisAccessibilityService.instance
                    ?: return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false,
                        "Accessibility disconnected before the screen wait."))
                val connectionToken = service.connectionToken
                val ready = com.jarvis.assistant.automation.macro.ScreenTextWaiter.await(packageName, text, present, timeout) {
                    withContext(Dispatchers.Main.immediate) {
                        val screen = readableMissionScreen(context, service, connectionToken)
                            ?: return@withContext null
                        val readable = screen.foregroundPackage == packageName &&
                            screen.foregroundPackage != context.packageName
                        val labels = if (readable) visibleMissionLabels(screen).take(81).toList() else emptyList()
                        val safeLabels = labels.filterNot {
                            com.jarvis.assistant.automation.notification.NotificationPrivacyFilter.sanitize("", it).containsCredential
                        }
                        com.jarvis.assistant.automation.macro.WaitScreen(
                            packageName = screen.foregroundPackage,
                            labels = safeLabels.take(80).map { it.take(160) },
                            readable = readable,
                            window = com.jarvis.assistant.automation.macro.WaitWindow(screen.connectionToken, screen.windowRevision),
                            complete = readable && !screen.traversalTruncated && labels.size == safeLabels.size &&
                                labels.size <= 80 && labels.all { it.length <= 160 },
                        )
                    }
                }
                Pair(ready, MissionVerificationEvidence(EvidenceType.TEXT_MATCH, ready,
                    if (ready) "Screen text condition verified twice in the target app." else "Screen text condition could not be verified in the target window."))
            }
            "device_control" -> {
                val command = step.parameters["command"] as? String ?: ""
                val reflex = com.jarvis.assistant.automation.reflex.OfflineReflexExecutor.tryExecuteReflex(command, context, null)
                if (reflex.handled && reflex.succeeded) {
                    val isNavigationRequest = reflex.actionName == "open_app"
                    Pair(true, MissionVerificationEvidence(
                        if (isNavigationRequest) EvidenceType.UNVERIFIED else EvidenceType.DEVICE_SETTING_VERIFIED,
                        !isNavigationRequest, reflex.spokenResponse
                    ))
                } else {
                    Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Device setting command could not be matched or verified."))
                }
            }

            "open_app" -> {
                val packageName = step.parameters["package_name"] as? String
                val appName = packageName?.takeIf { it.isNotBlank() }
                    ?: (step.parameters["app_name"] as? String).orEmpty()
                val (launchResult, requiredService) = if (packageName.isNullOrBlank()) {
                    AppLauncher.openAppResult(context, appName) to null
                } else {
                    // A reviewed, pinned launch must still be verifiable at dispatch time.
                    // Recheck on main, alongside accessibility connection lifecycle callbacks.
                    withContext(Dispatchers.Main.immediate) {
                        val service = JarvisAccessibilityService.instance ?: return@withContext null
                        val keyguard = context.getSystemService(android.app.KeyguardManager::class.java)
                            ?: return@withContext null
                        if (keyguard.isDeviceLocked || keyguard.isKeyguardLocked) return@withContext null
                        AppLauncher.openExactPackageResult(context, packageName) to service
                    } ?: return Pair(false, MissionVerificationEvidence(
                        EvidenceType.UNVERIFIED, false,
                        "Saved navigation needs connected Accessibility and an unlocked screen. No app was launched."
                    ))
                }
                when (val result = launchResult) {
                    is AppLauncher.OpenAppResult.Success -> {
                        val activePackage = awaitForegroundPackage(context, result.app.packageName, requiredService)
                        foregroundLaunchEvidence(
                            dispatched = true, expectedPackage = result.app.packageName, observedPackage = activePackage,
                            verifiedMessage = "Foreground package verified: ${result.app.packageName}.",
                            unverifiedMessage = "Launch was requested for ${result.app.packageName}, but foreground state could not be verified.",
                            rejectedMessage = "Android did not dispatch the requested app."
                        )
                    }
                    is AppLauncher.OpenAppResult.MultipleFound -> Pair(false, MissionVerificationEvidence(
                        EvidenceType.UNVERIFIED, false,
                        "Multiple apps matched '${result.appName}': ${result.matches.take(4).joinToString { it.label }}. Clarification is required; no app was launched."
                    ))
                    is AppLauncher.OpenAppResult.NotFound -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Installed app '${result.appName}' was not found."))
                    AppLauncher.OpenAppResult.Failure -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Android did not launch the requested app."))
                }
            }

            "click_ui_element" -> {
                val target = step.parameters["target_text"] as? String ?: ""
                if (target.isBlank()) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Target text is missing."))
                val result = visual.handleClick(target, taskGoal = _activeMission.value?.goal.orEmpty())
                Pair(result.success && result.verified == true, MissionVerificationEvidence(EvidenceType.UI_STATE_CHANGE, result.verified == true, result.message))
            }

            "type_text" -> {
                val textToType = step.parameters["text"] as? String ?: ""
                val target = step.parameters["target_text"] as? String
                if (textToType.isEmpty()) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Text input is empty."))
                val result = visual.handleType(text = textToType, targetInputName = target, submit = false)
                Pair(result.success && result.verified == true, MissionVerificationEvidence(EvidenceType.TEXT_MATCH, result.verified == true, result.message))
            }

            "scroll_screen" -> {
                val direction = (step.parameters["direction"] as? String).orEmpty().lowercase(Locale.ROOT)
                if (direction !in setOf("up", "down")) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Scroll direction must be up or down."))
                // Mission scroll uses the same bounded verifier as direct user commands.
                // A generic gesture or an unrelated foreground change cannot advance the mission.
                val result = withContext(Dispatchers.Main.immediate) {
                    JarvisAccessibilityService.instance?.verifyForegroundScroll(direction)
                } ?: return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false,
                    "Accessibility is not connected; no scroll was sent."))
                Pair(result.verified, MissionVerificationEvidence(
                    if (result.verified) EvidenceType.UI_STATE_CHANGE else EvidenceType.UNVERIFIED,
                    result.verified, result.message
                ))
            }

            "navigate_back" -> {
                val service = JarvisAccessibilityService.instance
                    ?: return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Accessibility service is not running."))
                val before = com.jarvis.assistant.automation.agent.ScreenSignatureCalculator.computeSignature(service.getActiveRootNode())
                val action = visual.handleKey("back")
                delay(300)
                val after = com.jarvis.assistant.automation.agent.ScreenSignatureCalculator.computeSignature(service.getActiveRootNode())
                val verified = action.success && !after.isEquivalentTo(before)
                Pair(verified, MissionVerificationEvidence(EvidenceType.UI_STATE_CHANGE, verified, if (verified) "Back navigation changed the active screen." else "Back was dispatched but the screen transition was not verified."))
            }

            "navigate_home" -> {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val expectedHomePackage = context.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName
                val launched = runCatching { context.startActivity(intent); true }.getOrDefault(false)
                val activePackage = if (launched) awaitForegroundPackage(context, expectedHomePackage) else null
                foregroundLaunchEvidence(
                    dispatched = launched, expectedPackage = expectedHomePackage, observedPackage = activePackage,
                    verifiedMessage = "Android home launcher foreground state verified.",
                    unverifiedMessage = "Home intent was dispatched, but launcher foreground state was not verified.",
                    rejectedMessage = "Android did not dispatch the Home intent."
                )
            }

            "search_youtube" -> {
                val query = step.parameters["query"] as? String ?: ""
                val search = com.jarvis.assistant.automation.youtube.YouTubeController.searchYouTube(context, query)
                Pair(search.success, MissionVerificationEvidence(
                    EvidenceType.UNVERIFIED, false,
                    search.message ?: "YouTube search results were not verified."
                ))
            }

            "youtube_play" -> {
                val query = step.parameters["query"] as? String ?: ""
                if (app == null || query.isBlank()) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "YouTube player unavailable or query missing."))
                val output = app.commandExecutor.execute(JarvisCommand.PlayYouTube(query))
                val failed = output.contains("failed", true) || output.contains("could not", true) || output.contains("unable", true)
                if (failed) Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, output))
                else Pair(true, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "YouTube request dispatched. Playback state was not independently verified; $output"))
            }

            "search_web" -> {
                val query = step.parameters["query"] as? String ?: ""
                if (com.jarvis.assistant.ui.aura.AuraOptions.enabled("backgroundSearch")) {
                    val answer = com.jarvis.assistant.ui.aura.AuraCloudClient.search(query)
                    return Pair(true, MissionVerificationEvidence(EvidenceType.TEXT_MATCH, true, answer))
                }
                if (_activeMission.value?.userConstraints?.let { MissionRoutePolicy.route(it) } == MissionExecutionRoute.CORE_LLM) {
                    return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Enable Background Web Search in Aura. Core LLM route will not launch a browser."))
                }
                if (app == null || query.isBlank()) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Browser unavailable or query missing."))
                val output = app.commandExecutor.execute(JarvisCommand.SearchWeb(query))
                val launched = output.startsWith("Opening ", ignoreCase = true)
                if (!launched) Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, output))
                else {
                    delay(900)
                    val screen = visual.inspectScreen(waitForContent = true)
                    val verified = screen.contains(query, ignoreCase = true) && (screen.contains("result", true) || screen.contains("search", true))
                    Pair(launched, MissionVerificationEvidence(
                        EvidenceType.TEXT_MATCH, verified,
                        if (verified) "Search query and result surface were observed on screen."
                        else "Browser opened, but search results could not be independently read."
                    ))
                }
            }

            "whatsapp_prepare" -> {
                val contact = step.parameters["contact"] as? String ?: ""
                val message = step.parameters["message"] as? String ?: ""
                if (app != null && contact.isNotBlank() && message.isNotBlank()) {
                    val draftResult = app.whatsAppAssistant.createDraft(contact, message)
                    val verified = app.whatsAppAssistant.hasPendingDraft()
                    Pair(verified, MissionVerificationEvidence(EvidenceType.TEXT_MATCH, verified, if (verified) "WhatsApp draft staged for '$contact'. No message has been sent." else draftResult))
                } else Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "WhatsApp draft service unavailable or inputs missing."))
            }

            "send_whatsapp", "whatsapp_send" -> {
                if (!isApprovedByUser) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Explicit user approval is required before sending a WhatsApp message."))
                val contact = step.parameters["contact"] as? String ?: ""
                val message = step.parameters["message"] as? String ?: ""
                if (app == null || contact.isBlank() || message.isBlank()) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "WhatsApp assistant unavailable or message inputs missing."))
                val appNumber = (step.parameters["app_number"] as? Number)?.toInt()
                when (val sendResult = com.jarvis.assistant.util.WhatsAppMessenger.sendMessage(
                    context = context,
                    recipientName = contact,
                    message = message,
                    appNumber = appNumber,
                    confirmed = true
                )) {
                    is com.jarvis.assistant.util.WhatsAppMessenger.SendResult.Success -> Pair(
                        true,
                        MissionVerificationEvidence(
                            EvidenceType.UNVERIFIED,
                            false,
                            "WhatsApp opened and the send action was queued for ${sendResult.contactName}; delivery is not independently verified."
                        )
                    )
                    is com.jarvis.assistant.util.WhatsAppMessenger.SendResult.MultipleAppsFound -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Multiple WhatsApp profiles are available; specify the app number."))
                    is com.jarvis.assistant.util.WhatsAppMessenger.SendResult.ContactNotFound -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "WhatsApp contact '${sendResult.name}' was not found."))
                    is com.jarvis.assistant.util.WhatsAppMessenger.SendResult.MultipleContactsFound -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Multiple contacts matched '${sendResult.name}'; clarification is required."))
                    is com.jarvis.assistant.util.WhatsAppMessenger.SendResult.MissingPermission -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Contacts permission is not granted."))
                    is com.jarvis.assistant.util.WhatsAppMessenger.SendResult.RequiresConfirmation -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "WhatsApp message confirmation is still required."))
                    is com.jarvis.assistant.util.WhatsAppMessenger.SendResult.Error -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, sendResult.reason))
                }
            }

            "whatsapp_call" -> {
                if (!isApprovedByUser) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Explicit user approval is required before placing a WhatsApp call."))
                val contact = step.parameters["contact_name"] as? String ?: ""
                val callType = (step.parameters["call_type"] as? String).orEmpty().ifBlank { "voice" }
                val appNumber = (step.parameters["app_number"] as? Number)?.toInt()
                if (contact.isBlank()) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "WhatsApp contact name is missing."))
                when (val result = com.jarvis.assistant.util.WhatsAppMessenger.placeCall(
                    context = context ?: return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Android context is unavailable.")),
                    recipientName = contact,
                    callType = callType,
                    appNumber = appNumber,
                    confirmed = true
                )) {
                    is com.jarvis.assistant.util.WhatsAppMessenger.CallResult.Success -> Pair(
                        true,
                        MissionVerificationEvidence(
                            EvidenceType.UNVERIFIED,
                            false,
                            "WhatsApp $callType call interface was opened for ${result.contactName}; call connection is not verified."
                        )
                    )
                    is com.jarvis.assistant.util.WhatsAppMessenger.CallResult.MultipleAppsFound -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Multiple WhatsApp apps are available; select a profile before retrying."))
                    is com.jarvis.assistant.util.WhatsAppMessenger.CallResult.ContactNotFound -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "WhatsApp contact '${result.name}' was not found."))
                    is com.jarvis.assistant.util.WhatsAppMessenger.CallResult.MultipleContactsFound -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Multiple contacts matched '${result.name}'; clarification is required."))
                    is com.jarvis.assistant.util.WhatsAppMessenger.CallResult.MissingPermission -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Contacts permission is not granted."))
                    is com.jarvis.assistant.util.WhatsAppMessenger.CallResult.RequiresConfirmation -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "WhatsApp call confirmation is still required."))
                    is com.jarvis.assistant.util.WhatsAppMessenger.CallResult.Error -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, result.reason))
                }
            }

            "call_contact" -> {
                if (!isApprovedByUser) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Explicit user approval is required before placing a phone call."))
                val contact = step.parameters["contact_name"] as? String ?: ""
                val idx = (step.parameters["contact_index"] as? Number)?.toInt()
                if (contact.isBlank()) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Contact name is missing."))
                when (val result = com.jarvis.assistant.util.ContactCaller.callContact(context, contact, idx)) {
                    is com.jarvis.assistant.util.ContactCaller.CallResult.Success -> Pair(true, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Call intent launched for ${result.contact.name}; connection state was not verified."))
                    is com.jarvis.assistant.util.ContactCaller.CallResult.MultipleMatches -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Ambiguous contact name; ${result.matches.size} matches found. No call was placed."))
                    else -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Call failed or required permissions are missing."))
                }
            }

            "delete_whatsapp_message" -> {
                if (!isApprovedByUser) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Explicit user approval is required before deleting a WhatsApp message."))
                val contact = step.parameters["contact"] as? String ?: ""
                val targetText = step.parameters["target_text"] as? String
                if (targetText?.isNotBlank() == true) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Targeted message deletion is not supported; no message was deleted."))
                if (app == null || contact.isBlank()) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "WhatsApp contact is missing or service unavailable."))
                val output = app.commandExecutor.execute(JarvisCommand.WhatsAppDeleteMessage(contact, forEveryone = false))
                Pair(true, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "$output Deletion is asynchronous and was not independently verified."))
            }

            "read_unread_notifications" -> {
                if (JarvisNotificationListenerService.instance == null) Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Notification listener is not connected; unread notification state is unavailable."))
                else Pair(true, MissionVerificationEvidence(EvidenceType.TEXT_MATCH, true, JarvisNotificationListenerService.getUnreadWhatsAppSummary()))
            }

            "log_recall_core" -> {
                val key = step.parameters["key"] as? String ?: ""
                val value = step.parameters["value"] as? String ?: ""
                if (app == null || key.isBlank() || value.isBlank()) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Memory key/value missing or memory store unavailable."))
                val id = app.memoryRepository.remember(
                    content = value,
                    type = com.jarvis.assistant.data.memory.MemoryEntity.TYPE_PERSONAL_FACT,
                    key = key,
                    importance = 0.7f,
                    confidence = 0.9f
                )
                val verified = id > 0L && app.memoryRepository.searchMemories(key).any { it.id == id }
                Pair(verified, MissionVerificationEvidence(EvidenceType.DATABASE_RECORD, verified, if (verified) "Memory '$key' was persisted and read back from the encrypted database." else "Memory write could not be verified."))
            }

            "query_recall_core" -> {
                val query = step.parameters["query"] as? String ?: ""
                if (app == null || query.isBlank()) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Memory query missing or memory store unavailable."))
                val matches = app.memoryRepository.searchMemories(query).take(8)
                val summary = if (matches.isEmpty()) "Memory query completed; no saved memories matched '$query'."
                    else matches.joinToString("; ") { "${it.key}: ${it.value.take(240)}" }
                Pair(true, MissionVerificationEvidence(EvidenceType.DATABASE_RECORD, true, summary))
            }

            "termux_execute" -> {
                if (!isApprovedByUser) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Explicit user approval is required before executing shell commands."))
                val command = step.parameters["command"] as? String ?: ""
                if (command.isBlank()) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Shell command is empty."))
                if (sandbox.validateInputText(command) is SandboxCheckResult.Blocked) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Shell command was blocked by the capability sandbox."))
                when (val result = TermuxBridge.executeCommand(context, command, workDir = null, timeoutSeconds = 60L, reviewedCommand = command)) {
                    is DevToolResult.Success -> Pair(true, MissionVerificationEvidence(EvidenceType.EXTERNAL_API_ACKNOWLEDGED, true, TermuxBridge.maskSecrets(result.output).take(2_000)))
                    is DevToolResult.Failure -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Termux command failed (exit ${result.exitCode}): ${TermuxBridge.maskSecrets(result.error).take(1_000)}"))
                    is DevToolResult.EnvironmentUnsupported -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, result.reason))
                    is DevToolResult.AwaitingApproval -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, result.reason))
                }
            }

            "inspect_code" -> {
                val project = DevProjectWorkspaceRegistry.activeProject ?: return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "No development workspace is selected in Dev Studio."))
                val relativePath = step.parameters["path"] as? String ?: ""
                if (relativePath.isBlank()) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "File path is missing."))
                if (isSensitiveWorkspacePath(relativePath)) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Sensitive configuration and credential files are blocked from mission inspection."))
                if (sandbox.validateFilePath(project.workspaceRoot, relativePath) !is SandboxCheckResult.Allowed) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "File path was blocked by the workspace sandbox."))
                val root = File(project.workspaceRoot).canonicalFile
                val target = File(root, relativePath).canonicalFile
                if (!target.toPath().startsWith(root.toPath()) || !target.isFile) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Requested file does not exist inside the selected workspace."))
                val text = target.readText().take(40_000)
                Pair(true, MissionVerificationEvidence(EvidenceType.TEXT_MATCH, true, "Read $relativePath (${text.length} characters):\n${text.take(3_000)}"))
            }

            "edit_code" -> {
                if (!isApprovedByUser) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Explicit user approval is required before modifying source files."))
                val project = DevProjectWorkspaceRegistry.activeProject ?: return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "No development workspace is selected in Dev Studio."))
                val relativePath = step.parameters["path"] as? String ?: ""
                val newContent = step.parameters["content"] as? String ?: ""
                if (relativePath.isBlank() || newContent.isEmpty()) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "File path or replacement content is missing."))
                if (isSensitiveWorkspacePath(relativePath)) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Sensitive configuration and credential files are blocked from mission editing."))
                if (sandbox.validateFilePath(project.workspaceRoot, relativePath) !is SandboxCheckResult.Allowed) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "File path was blocked by the workspace sandbox."))
                val root = File(project.workspaceRoot).canonicalFile
                val target = File(root, relativePath).canonicalFile
                if (!target.toPath().startsWith(root.toPath())) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Resolved path escapes the selected workspace."))
                val parent = target.parentFile ?: return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Target parent directory is unavailable."))
                if (!parent.exists() && !parent.mkdirs()) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Could not create target directory."))
                val temporary = File(parent, ".${target.name}.${step.stepId}.tmp")
                try {
                    FileOutputStream(temporary).use { stream ->
                        stream.write(newContent.toByteArray(Charsets.UTF_8))
                        stream.fd.sync()
                    }
                    try {
                        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                    } catch (_: Exception) {
                        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    }
                    val verified = target.isFile && target.readText() == newContent
                    Pair(verified, MissionVerificationEvidence(EvidenceType.FILE_CREATED, verified, if (verified) "File content was written and read back." else "File write completed but read-back verification failed."))
                } catch (error: Exception) {
                    temporary.delete()
                    Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "File edit failed (${error.javaClass.simpleName})."))
                }
            }

            "run_git" -> {
                if (!isApprovedByUser) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Explicit user approval is required before running Git operations."))
                val project = DevProjectWorkspaceRegistry.activeProject ?: return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "No development workspace is selected in Dev Studio."))
                val safeSubcommand = (step.parameters["subcommand"] as? String).orEmpty().trim()
                val verb = safeSubcommand.substringBefore(' ')
                val allowedVerbs = setOf("status", "diff", "log", "branch", "show", "rev-parse", "fetch", "pull", "push", "add", "commit", "checkout", "switch", "reset", "clean", "merge", "rebase")
                val safeArgumentSyntax = safeSubcommand.matches(Regex("^[A-Za-z0-9._/=@:+, -]+$"))
                if (safeSubcommand.isBlank() || !safeArgumentSyntax || verb !in allowedVerbs) {
                    return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Git subcommand was rejected by the command allowlist."))
                }
                val root = File(project.workspaceRoot).canonicalPath
                if (!(root.startsWith("/sdcard/") || root.startsWith("/storage/emulated/0/"))) return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Termux cannot access this app-private workspace. Move the selected project to shared storage before Git operations."))
                val quotedRoot = "'" + root.replace("'", "'\\''") + "'"
                val command = "git -C $quotedRoot $safeSubcommand"
                when (val result = TermuxBridge.executeCommand(context, command, workDir = root, timeoutSeconds = 90L, reviewedCommand = command)) {
                    is DevToolResult.Success -> Pair(true, MissionVerificationEvidence(EvidenceType.EXTERNAL_API_ACKNOWLEDGED, true, TermuxBridge.maskSecrets(result.output).take(2_000)))
                    is DevToolResult.Failure -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Git command failed (exit ${result.exitCode}): ${TermuxBridge.maskSecrets(result.error).take(1_000)}"))
                    is DevToolResult.EnvironmentUnsupported -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, result.reason))
                    is DevToolResult.AwaitingApproval -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, result.reason))
                }
            }

            "schedule_reminder" -> {
                val title = (step.parameters["title"] as? String).orEmpty().trim()
                val description = (step.parameters["description"] as? String).orEmpty().trim()
                val delayMinutes = (step.parameters["delay_minutes"] as? Number)?.toLong()
                    ?: return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Reminder delay is missing."))
                if (title.isBlank() || description.isBlank()) {
                    return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Reminder title or description is missing."))
                }
                if (delayMinutes !in 0L..43_200L) {
                    return Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Reminder delay must be between 0 minutes and 30 days."))
                }
                val reminder = com.jarvis.assistant.automation.proactive.ProactiveAssistantCoordinator.scheduleReminder(
                    context = context,
                    title = title,
                    description = description,
                    delayMs = delayMinutes * 60_000L,
                    missionId = _activeMission.value?.missionId
                )
                if (reminder == null) {
                    Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Reminder could not be persisted or scheduled; no success was reported."))
                } else {
                    Pair(true, MissionVerificationEvidence(
                        EvidenceType.DATABASE_RECORD,
                        true,
                        "Reminder '${reminder.title}' was persisted in encrypted storage and scheduled with WorkManager. It will notify only; it will not execute a mission automatically."
                    ))
                }
            }

            "task_completed" -> Pair(false, MissionVerificationEvidence(EvidenceType.UNVERIFIED, false, "Completion signals are accepted only by LlmPlanner after all tool steps have verified."))

            else -> Pair(false, MissionVerificationEvidence(
                EvidenceType.UNVERIFIED, false,
                "No real executor is registered for tool '${step.toolName}'; action was not executed."
            ))
        }
    }
}

/** A dispatched launch may have changed state even before a foreground observation catches up. */
internal fun foregroundLaunchEvidence(
    dispatched: Boolean, expectedPackage: String?, observedPackage: String?,
    verifiedMessage: String, unverifiedMessage: String, rejectedMessage: String,
): Pair<Boolean, MissionVerificationEvidence> {
    val verified = dispatched && !expectedPackage.isNullOrBlank() && expectedPackage == observedPackage
    return dispatched to MissionVerificationEvidence(
        if (verified) EvidenceType.UI_STATE_CHANGE else EvidenceType.UNVERIFIED,
        verified,
        when {
            verified -> verifiedMessage
            dispatched -> unverifiedMessage
            else -> rejectedMessage
        },
        observedAppPackage = observedPackage.takeIf { verified },
    )
}
