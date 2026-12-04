package com.jarvis.assistant.automation.offline

import android.content.Context
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.BuildConfig
import com.jarvis.assistant.automation.reflex.OfflineReflexExecutor
import com.jarvis.assistant.data.memory.EpisodicVectorMemory
import com.jarvis.assistant.data.memory.MemoryEntity
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentLinkedQueue

class OfflineIntelligenceCoordinator {

    private val localKnowledgeCache = ConcurrentHashMap<String, String>()
    private val temporaryNotes = TemporaryOfflineNotes()
    private val syncQueue = ConcurrentLinkedQueue<SyncQueueItem>()

    init {
        // Pre-populate core local cached facts
        localKnowledgeCache["assistant_name"] = "JARVIS"
        localKnowledgeCache["system_version"] = BuildConfig.VERSION_NAME
    }

    /**
     * Stores a fact into the local offline knowledge cache.
     */
    fun cacheFact(key: String, value: String) {
        localKnowledgeCache[key.lowercase().trim()] = value
    }

    /**
     * Searches local knowledge cache for matching keys/values.
     */
    fun searchLocalKnowledge(query: String): List<String> {
        val lower = query.lowercase().trim()
        if (lower.isBlank()) return emptyList()
        return localKnowledgeCache.filter { (k, v) ->
            k.contains(lower) || v.lowercase().contains(lower)
        }.map { "${it.key}: ${it.value}" } + temporaryNotes.search(lower)
    }

    /**
     * Evaluates and executes user input offline, queuing cloud actions if appropriate.
     */
    suspend fun handleCommandOffline(input: String, context: Context? = null): OfflineExecutionResult {
        (context?.applicationContext as? JarvisApp)?.let { app ->
            app.preferences.userName.takeIf { it.isNotBlank() }?.let { cacheFact("owner_name", it) }
            cacheFact("system_version", BuildConfig.VERSION_NAME)
        }
        val lower = input.lowercase().trim()

        // Parse save intent before hardware words so a note cannot also change a setting.
        when (val note = OfflineNoteCommand.parse(input)) {
            OfflineNoteCommand.Parsed.Other -> Unit
            OfflineNoteCommand.Parsed.Empty -> return noteRejected("Tell me what you want to save as a note.")
            OfflineNoteCommand.Parsed.TooLong -> return noteRejected("That note is too long. Try a shorter note.")
            is OfflineNoteCommand.Parsed.Save -> return saveNote(note.text, context)
        }

        // 1. Local Device Control — only report success after a real platform action.
        if (lower.contains("torch") || lower.contains("flashlight") || lower.contains("volume") ||
            lower.contains("brightness")) {
            val reflex = context?.let { OfflineReflexExecutor.tryExecuteReflex(input, it, null) }
            if (reflex?.handled == true && reflex.succeeded) {
                return OfflineExecutionResult.ExecutedLocally(
                    actionType = "DEVICE_HARDWARE",
                    userFeedback = reflex.spokenResponse,
                    outputData = mapOf("action" to reflex.actionName, "verified" to true)
                )
            }
            return OfflineExecutionResult.DegradedExplanation(
                unsupportedFeature = "Device hardware control",
                userFeedback = "The device action was not executed because the Android context or a matching hardware handler is unavailable.",
                availableOfflineAlternatives = listOf("Open JARVIS and retry the device-control command.")
            )
        }

        // 3. Timers and alarms are not reported as scheduled until a real scheduler is connected.
        if (lower.contains("timer") || lower.contains("alarm")) {
            return OfflineExecutionResult.DegradedExplanation(
                unsupportedFeature = "Offline timer scheduling",
                userFeedback = "No timer or alarm was scheduled. The offline timer scheduler is not connected yet.",
                availableOfflineAlternatives = listOf("Use the device Clock app to set a timer or alarm.")
            )
        }

        // 4. Queuing external / cloud actions
        if (lower.startsWith("send email") || lower.contains("pay") || lower.contains("transfer")) {
            // Consequential: queue for sync with user confirmation required
            val item = SyncQueueItem(
                actionType = "CONSEQUENTIAL_CLOUD_ACTION",
                payload = mapOf("command" to input),
                isConsequential = true,
                note = "Requires user confirmation before sending when network returns"
            )
            syncQueue.offer(item)
            return OfflineExecutionResult.QueuedForOnline(
                itemId = item.id,
                userFeedback = "Your consequential request is held in this process's temporary queue and has not been executed. It will be lost if the app process stops; fresh approval is required before any later execution.",
                requiresConfirmationOnSync = true
            )
        }

        if (lower.contains("search") || lower.contains("weather") || lower.contains("google")) {
            // Non-consequential: queue for automatic background sync
            val item = SyncQueueItem(
                actionType = "BACKGROUND_QUERY_SYNC",
                payload = mapOf("query" to input),
                isConsequential = false,
                note = "Will fetch results automatically when online"
            )
            syncQueue.offer(item)
            return OfflineExecutionResult.QueuedForOnline(
                itemId = item.id,
                userFeedback = "Search request is held in this process's temporary queue only. It has not been executed and automatic sync is not currently connected.",
                requiresConfirmationOnSync = false
            )
        }

        // 5. Degraded Explanation
        return OfflineExecutionResult.DegradedExplanation(
            unsupportedFeature = "Full Cloud Reasoning / Web Browsing",
            userFeedback = "Network is unavailable. I cannot perform complex cloud reasoning or browse external websites right now.",
            availableOfflineAlternatives = listOf(
                "Control the flashlight and supported volume/brightness settings",
                "Read local battery, time and network status",
                "Open an installed app",
                "Save and search local notes when persistent app storage is available",
                "Look up previously saved local facts"
            )
        )
    }

    private fun noteRejected(message: String) = OfflineExecutionResult.DegradedExplanation(
        unsupportedFeature = "Offline note input",
        userFeedback = message,
        availableOfflineAlternatives = listOf("Open Memory to create or review your notes."),
    )

    private suspend fun saveNote(raw: String, context: Context?): OfflineExecutionResult {
        val text = EpisodicVectorMemory.sanitizeForStorage(raw).trim()
        if (text.isBlank() || text.length > OfflineNoteCommand.MAX_CHARS) {
            return noteRejected("That note could not be saved. Try a shorter, non-sensitive note.")
        }
        val key = "note_${UUID.randomUUID()}"
        val app = context?.applicationContext as? JarvisApp
        if (app != null) {
            val persisted = try {
                val id = app.memoryRepository.remember(text, key = key, importance = 0.7f, confidence = 0.9f)
                id > 0L && app.memoryRepository.findStoredMemory(id)?.let {
                    it.key == key && it.status == MemoryEntity.STATUS_ACTIVE && it.value == text
                } == true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            if (persisted) return OfflineExecutionResult.ExecutedLocally(
                actionType = "LOCAL_NOTE",
                userFeedback = "Saved and verified in encrypted local memory.",
                outputData = mapOf("key" to key, "persistent" to true, "verified" to true),
            )
        }
        temporaryNotes.save(key, text)
        return OfflineExecutionResult.ExecutedLocally(
            actionType = "LOCAL_NOTE",
            userFeedback = "Note is available in this process's temporary offline cache only; a persistent save was not verified.",
            outputData = mapOf("key" to key, "persistent" to false),
        )
    }

    /**
     * Flushes sync queue when online connectivity is restored.
     */
    @Synchronized
    fun processSyncQueue(
        isOnline: Boolean,
        executor: ((SyncQueueItem) -> Boolean)? = null
    ): SyncResultSummary {
        if (!isOnline) {
            return SyncResultSummary(0, 0, 0, listOf("Still offline; sync deferred."))
        }

        var synced = 0
        var pendingConfirmation = 0
        var failed = 0
        val details = mutableListOf<String>()
        val remaining = mutableListOf<SyncQueueItem>()

        while (!syncQueue.isEmpty()) {
            val item = syncQueue.poll() ?: break
            if (item.isConsequential) {
                val updated = item.copy(syncStatus = SyncStatus.AWAITING_CONFIRMATION)
                remaining.add(updated)
                pendingConfirmation++
                details.add("Action '${item.actionType}' requires fresh user confirmation before execution.")
                continue
            }

            val syncHandler = executor
            if (syncHandler == null) {
                remaining.add(item)
                details.add("'${item.actionType}' remains pending: no real sync executor is registered; nothing was fetched or executed.")
                continue
            }

            val didSync = try {
                syncHandler(item)
            } catch (_: Exception) {
                false
            }
            if (didSync) {
                synced++
                details.add("'${item.actionType}' was processed by the registered sync executor.")
            } else {
                failed++
                remaining.add(item.copy(syncStatus = SyncStatus.FAILED))
                details.add("'${item.actionType}' sync failed and remains queued for retry.")
            }
        }

        syncQueue.addAll(remaining)
        return SyncResultSummary(
            syncedCount = synced,
            pendingConfirmationCount = pendingConfirmation,
            failedCount = failed,
            details = details
        )
    }

    fun getSyncQueue(): List<SyncQueueItem> = syncQueue.toList()

    fun getHonestCapabilityMatrix(): Map<String, Boolean> {
        return mapOf(
            "Hardware Control (Torch, Volume)" to true,
            "Local Memory & Notes" to true,
            "Timers & Alarms" to false,
            "Offline Rules & Heuristics" to true,
            "Web Search & Scraping" to false,
            "Cloud LLM Reasoning" to false,
            "Real-Time Live Streaming Audio" to false
        )
    }
}
