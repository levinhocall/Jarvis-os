package com.jarvis.assistant.data.memory

import com.jarvis.assistant.data.memory.vector.DeterministicLocalEmbeddingProvider
import com.jarvis.assistant.data.memory.vector.EmbeddingProvider
import com.jarvis.assistant.data.memory.vector.ScoredMemory
import com.jarvis.assistant.data.memory.vector.VectorSearchEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import java.util.Locale

class MemoryRepository(
    private val memoryDao: MemoryDao,
    private val embeddingProvider: EmbeddingProvider = DeterministicLocalEmbeddingProvider(),
    private val vectorSearchEngine: VectorSearchEngine = VectorSearchEngine(),
    private val awaitReady: suspend () -> Unit = {}
) {
    private fun <T> readyFlow(source: () -> Flow<T>): Flow<T> = kotlinx.coroutines.flow.flow {
        awaitReady()
        emitAll(source())
    }

    private suspend fun readyDao(): MemoryDao { awaitReady(); return memoryDao }

    fun getAllMemoriesFlow(): Flow<List<MemoryEntity>> = readyFlow { memoryDao.getAllMemoriesFlow() }
    fun getActiveMemoriesFlow(): Flow<List<MemoryEntity>> = readyFlow { memoryDao.getActiveMemoriesFlow() }
    suspend fun getAllMemories(): List<MemoryEntity> = readyDao().getAllMemories()
    fun getMemoriesByCategoryFlow(category: String): Flow<List<MemoryEntity>> = readyFlow {
        if (category == "All") memoryDao.getAllMemoriesFlow() else memoryDao.getMemoriesByCategoryFlow(category)
    }
    fun getMemoriesByTypeFlow(type: String): Flow<List<MemoryEntity>> = readyFlow { memoryDao.getMemoriesByTypeFlow(type) }
    fun searchMemoriesFlow(query: String): Flow<List<MemoryEntity>> = readyFlow { memoryDao.searchMemoriesFlow(query) }
    internal suspend fun findStoredMemory(id: Long): MemoryEntity? = readyDao().getMemoryById(id)
    suspend fun searchMemories(query: String): List<MemoryEntity> = readyDao().searchMemories(query)

    /**
     * Semantic vector search combined with keyword retrieval.
     */
    suspend fun searchMemoriesSemantic(query: String, limit: Int = 10): List<ScoredMemory> {
        var active = readyDao().getAllMemories()
        // Re-index stale local representations in bounded batches. The production provider
        // uses on-device hashing; no neural backend receives memory contents.
        val stale = active.filter {
            it.embeddingJson.isNullOrBlank() ||
                it.embeddingDimension != embeddingProvider.dimension ||
                it.embeddingModel != embeddingProvider.modelName
        }.take(24)
        if (stale.isNotEmpty()) {
            val vectors = embeddingProvider.generateEmbeddings(stale.map { "${it.key} ${it.value} ${it.rawText}" })
            stale.forEachIndexed { index, memory ->
                val vector = vectors.getOrNull(index)
                if (vector != null && vector.size == embeddingProvider.dimension) {
                    readyDao().updateEmbeddingIfUnchanged(
                        memory,
                        vectorSearchEngine.serializeEmbedding(vector),
                        embeddingProvider.modelName,
                        embeddingProvider.dimension
                    )
                }
            }
            active = readyDao().getAllMemories()
        }
        return vectorSearchEngine.search(query, active, embeddingProvider, limit)
    }

    /**
     * Explicit command to record a memory with secret scrubbing, embedding generation,
     * and contradiction/deduplication handling.
     */
    suspend fun remember(
        content: String,
        type: String = MemoryEntity.TYPE_PERSONAL_FACT,
        key: String = "",
        importance: Float = 0.5f,
        confidence: Float = 0.8f,
        sourceConversationId: String? = null,
        sourceMessageId: String? = null,
        category: String = MemoryEntity.CATEGORY_NOTES,
        expiryTimeMs: Long? = null,
        provenance: String = "EXPLICIT_USER_COMMAND",
        sensitivity: String = "PREFERENCE",
        preserveActiveLocalValue: Boolean = false,
    ): Long {
        val cleanContent = EpisodicVectorMemory.sanitizeForStorage(content).trim()
        require(cleanContent.isNotBlank()) { "Memory content is empty after privacy sanitization." }
        require(importance in 0f..1f && confidence in 0f..1f) { "Memory importance and confidence must be between 0 and 1." }
        val calculatedKey = key.ifBlank {
            cleanContent.take(30).trim()
        }.lowercase(Locale.ROOT)

        // Generate the replacement embedding before touching the currently active value.
        // If embedding generation fails, the old memory remains active and recoverable.
        val vector = embeddingProvider.generateEmbedding("$calculatedKey $cleanContent")
        val embeddingJson = vector?.let { vectorSearchEngine.serializeEmbedding(it) }

        val entity = MemoryEntity(
            category = category,
            key = calculatedKey,
            value = cleanContent,
            rawText = cleanContent,
            provenance = provenance,
            sensitivity = sensitivity,
            expiryTimeMs = expiryTimeMs,
            memoryType = type,
            status = MemoryEntity.STATUS_ACTIVE,
            importance = importance,
            confidence = confidence,
            sourceConversationId = sourceConversationId,
            sourceMessageId = sourceMessageId,
            embeddingJson = embeddingJson,
            embeddingModel = embeddingProvider.modelName,
            embeddingDimension = embeddingProvider.dimension,
            pinned = false
        )

        val dao = readyDao()
        return if (preserveActiveLocalValue) dao.insertBackupWithoutOverwriting(entity)
        else dao.insertReplacingActiveMemory(entity)
    }

    /**
     * Backward-compatible saveMemory method.
     */
    suspend fun saveMemory(
        rawText: String,
        category: String = MemoryEntity.CATEGORY_NOTES,
        key: String = "",
        value: String = "",
        provenance: String = "EXPLICIT_USER_STATEMENT",
        sensitivity: String = "PREFERENCE",
        expiryTimeMs: Long? = null
    ): Long {
        return remember(
            content = value.ifBlank { rawText },
            type = if (category == MemoryEntity.CATEGORY_PREFERENCES) MemoryEntity.TYPE_PREFERENCE else MemoryEntity.TYPE_PERSONAL_FACT,
            key = key,
            category = category,
            expiryTimeMs = expiryTimeMs,
            provenance = provenance,
            sensitivity = sensitivity
        )
    }

    /**
     * Corrects a memory and updates embedding.
     */
    suspend fun correct(memoryId: Long, newContent: String, expectedMemory: MemoryEntity? = null): Boolean {
        val all = readyDao().getAllMemories()
        val target = all.firstOrNull { it.id == memoryId } ?: return false
        if (expectedMemory != null && target != expectedMemory) return false
        val sanitized = EpisodicVectorMemory.sanitizeForStorage(newContent).trim()
        require(sanitized.isNotBlank()) { "Corrected memory is empty after privacy sanitization." }

        // Prepare the new representation before updating the stored row. If embedding
        // generation fails, the previous memory and its searchable vector remain intact.
        val vector = embeddingProvider.generateEmbedding("${target.key} $sanitized")
        val embeddingJson = vector?.let { vectorSearchEngine.serializeEmbedding(it) }

        val updated = target.copy(
            value = sanitized,
            rawText = sanitized,
            timestamp = System.currentTimeMillis(),
            embeddingJson = embeddingJson,
            embeddingModel = embeddingProvider.modelName,
            embeddingDimension = embeddingProvider.dimension
        )
        return readyDao().updateMemoryIfUnchanged(target, updated)
    }

    /**
     * Forgets a memory (soft-delete or permanent deletion).
     */
    suspend fun forget(memoryId: Long, permanent: Boolean = false) {
        if (permanent) {
            readyDao().permanentlyDeleteMemoryById(memoryId)
        } else {
            readyDao().softDeleteMemory(memoryId)
        }
    }

    suspend fun setPinned(memoryId: Long, pinned: Boolean) {
        readyDao().setPinned(memoryId, pinned)
    }

    /**
     * Conservative automatic extraction of stable personal facts and ongoing project context.
     * Never stores passwords, tokens, or guesses.
     */
    suspend fun autoExtractFacts(
        userMessage: String,
        sourceConversationId: String? = null,
        sourceMessageId: String? = null
    ): List<Long> {
        val text = userMessage.trim()
        val lower = text.lowercase(Locale.ROOT)

        // Security check: Ignore anything with secrets
        if (lower.contains("password") || lower.contains("secret") || lower.contains("api key") || lower.contains("token")) {
            return emptyList()
        }

        val extractedIds = mutableListOf<Long>()

        // 1. Preferences
        val prefRegex = Regex("""(?:i prefer|i like|i love|my favorite is|my favorite)\s+([a-zA-Z0-9_\s]{3,50})""", RegexOption.IGNORE_CASE)
        prefRegex.find(text)?.let { match ->
            val pref = match.groupValues[1].trim()
            if (pref.isNotBlank()) {
                val id = remember(
                    content = "User prefers $pref",
                    type = MemoryEntity.TYPE_PREFERENCE,
                    key = "preference_${pref.take(15)}",
                    importance = 0.7f,
                    sourceConversationId = sourceConversationId,
                    sourceMessageId = sourceMessageId
                )
                extractedIds.add(id)
            }
        }

        // 2. Ongoing Projects
        val projectRegex = Regex("""(?:i am working on|working on project|current project is)\s+([a-zA-Z0-9_\s]{3,50})""", RegexOption.IGNORE_CASE)
        projectRegex.find(text)?.let { match ->
            val project = match.groupValues[1].trim()
            if (project.isNotBlank()) {
                val id = remember(
                    content = "User is working on project: $project",
                    type = MemoryEntity.TYPE_PROJECT,
                    key = "project_${project.take(15)}",
                    importance = 0.8f,
                    sourceConversationId = sourceConversationId,
                    sourceMessageId = sourceMessageId
                )
                extractedIds.add(id)
            }
        }

        // 3. Decisions
        val decisionRegex = Regex("""(?:we decided to|i decided to|decision was to)\s+([a-zA-Z0-9_\s]{3,60})""", RegexOption.IGNORE_CASE)
        decisionRegex.find(text)?.let { match ->
            val decision = match.groupValues[1].trim()
            if (decision.isNotBlank()) {
                val id = remember(
                    content = "Decision: $decision",
                    type = MemoryEntity.TYPE_DECISION,
                    key = "decision_${decision.take(15)}",
                    importance = 0.6f,
                    sourceConversationId = sourceConversationId,
                    sourceMessageId = sourceMessageId
                )
                extractedIds.add(id)
            }
        }

        return extractedIds
    }

    suspend fun cleanupExpiredMemories(): Int {
        return readyDao().deleteExpiredMemories(System.currentTimeMillis())
    }

    private val gson = com.google.gson.GsonBuilder()
        .addSerializationExclusionStrategy(object : com.google.gson.ExclusionStrategy {
            override fun shouldSkipClass(clazz: Class<*>): Boolean = false
            override fun shouldSkipField(field: com.google.gson.FieldAttributes): Boolean =
                field.declaringClass == MemoryEntity::class.java && !MemoryBackupPolicy.exportField(field.name)
        })
        .create()

    suspend fun exportMemoriesAsJson(): String {
        val list = readyDao().getBackupCandidates(System.currentTimeMillis(), MemoryBackupPolicy.MAX_RECORDS + 1)
        require(list.size <= MemoryBackupPolicy.MAX_RECORDS) { "Memory backup exceeds the import record limit." }
        return MemoryBackupPolicy.writeBoundedJson { writer -> gson.toJson(list, writer) }
    }

    suspend fun importMemoriesFromJson(jsonStr: String): Int {
        // Imports are untrusted user data. Bound parsing work and restore only active
        // records: superseded/deleted rows must never be resurrected by a backup restore.
        if (jsonStr.length > MemoryBackupPolicy.MAX_BYTES ||
            jsonStr.toByteArray(Charsets.UTF_8).size > MemoryBackupPolicy.MAX_BYTES
        ) return 0
        val list = try {
            val type = object : com.google.gson.reflect.TypeToken<List<MemoryEntity?>>() {}.type
            gson.fromJson<List<MemoryEntity?>>(jsonStr, type) ?: emptyList()
        } catch (_: Exception) {
            return 0
        }
        if (list.size > MemoryBackupPolicy.MAX_RECORDS) return 0

        val now = System.currentTimeMillis()
        val activeRecords = list.asSequence()
            .filterNotNull()
            .filter { it.status == MemoryEntity.STATUS_ACTIVE && !it.key.isNullOrBlank() &&
                MemoryBackupPolicy.notExpired(it.expiryTimeMs, now)
            }
            .groupBy { it.key.trim().lowercase(Locale.ROOT) }
            .values
            .mapNotNull { versions -> versions.maxByOrNull { it.timestamp } }
        var count = 0
        for (item in activeRecords) {
            val imported = try {
                remember(
                    content = item.value.ifBlank { item.rawText },
                    type = item.memoryType,
                    key = item.key.trim(),
                    importance = item.importance,
                    confidence = item.confidence,
                    sourceConversationId = item.sourceConversationId,
                    sourceMessageId = item.sourceMessageId,
                    category = item.category,
                    expiryTimeMs = item.expiryTimeMs,
                    provenance = "IMPORTED_BACKUP:${item.provenance}",
                    sensitivity = item.sensitivity,
                    preserveActiveLocalValue = true,
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (imported != null && imported > 0L) {
                if (item.pinned) runCatching { readyDao().setPinned(imported, true) }
                count++
            }
        }
        return count
    }

    suspend fun updateMemory(memory: MemoryEntity) {
        readyDao().updateMemory(memory.copy(timestamp = System.currentTimeMillis()))
    }

    suspend fun permanentlyDeleteMemoryById(id: Long): Int = readyDao().permanentlyDeleteMemoryById(id)

    suspend fun deleteMemoryById(id: Long) {
        readyDao().deleteMemoryById(id)
    }

    suspend fun deleteMemoriesByKeyword(keyword: String): Int {
        return readyDao().deleteMemoriesByKeyword(keyword)
    }

    suspend fun clearAll() {
        readyDao().clearAllMemories()
    }
}
