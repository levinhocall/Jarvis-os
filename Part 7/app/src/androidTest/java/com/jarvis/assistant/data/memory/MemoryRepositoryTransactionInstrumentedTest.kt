package com.jarvis.assistant.data.memory

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.data.memory.vector.DeterministicLocalEmbeddingProvider
import com.jarvis.assistant.data.memory.vector.EmbeddingProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MemoryRepositoryTransactionInstrumentedTest {

    @Test
    fun lateIndexAndCorrectionCannotOverwriteNewValueOrResurrectDeletedMemory() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = MemoryDatabase.getInstance(context).memoryDao()
        val local = DeterministicLocalEmbeddingProvider()
        var deleteDuringEmbedding: Long? = null
        val provider = object : EmbeddingProvider {
            override val modelName = local.modelName
            override val dimension = local.dimension
            override fun isAvailable() = true
            override suspend fun generateEmbedding(text: String): FloatArray? {
                deleteDuringEmbedding?.let { id -> deleteDuringEmbedding = null; dao.softDeleteMemory(id) }
                return local.generateEmbedding(text)
            }
        }
        val repository = MemoryRepository(dao, provider)
        val key = "unicode_guard_${UUID.randomUUID()}"
        val id = repository.remember("मेरा पसंदीदा रंग नीला है", key = key)
        try {
            val old = dao.getMemoryById(id)!!
            assertTrue(repository.correct(id, "मेरा पसंदीदा रंग हरा है"))
            val corrected = dao.getMemoryById(id)!!
            org.junit.Assert.assertFalse(dao.updateEmbeddingIfUnchanged(old, "[]", "obsolete", 1))
            assertEquals(corrected, dao.getMemoryById(id))
            deleteDuringEmbedding = id
            org.junit.Assert.assertFalse(repository.correct(id, "Late correction"))
            assertEquals(MemoryEntity.STATUS_DELETED, dao.getMemoryById(id)!!.status)
            assertEquals(corrected.value, dao.getMemoryById(id)!!.value)
        } finally { dao.permanentlyDeleteMemoryById(id) }
    }

    @Test
    fun permanentErasureRemovesAllVersionsOfOnlyTheSelectedFact() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = MemoryDatabase.getInstance(context).memoryDao()
        val repository = MemoryRepository(dao)
        val key = "erase_${UUID.randomUUID()}"
        val other = "keep_${UUID.randomUUID()}"
        try {
            repository.remember("Old version", key = key)
            val id = repository.remember("New version", key = key)
            val otherId = repository.remember("Keep this record", key = other)
            assertEquals(2, repository.permanentlyDeleteMemoryById(id))
            assertTrue(dao.getMemoriesByKeyIncludingInactive(key).isEmpty())
            assertTrue(dao.getMemoryById(otherId) != null)
        } finally {
            dao.getMemoriesByKeyIncludingInactive(key).firstOrNull()?.let { dao.permanentlyDeleteMemoryById(it.id) }
            dao.getMemoriesByKeyIncludingInactive(other).firstOrNull()?.let { dao.permanentlyDeleteMemoryById(it.id) }
        }
    }

    @Test
    fun backupImportDoesNotResurrectDeletedOrSupersededMemories() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = MemoryDatabase.getInstance(context).memoryDao()
        val repository = MemoryRepository(dao, DeterministicLocalEmbeddingProvider())
        val suffix = UUID.randomUUID().toString()
        val activeKey = "active_$suffix"
        val deletedKey = "deleted_$suffix"
        val versionedKey = "versioned_$suffix"

        try {
            repository.remember("Keep this active", key = activeKey)
            val deletedId = repository.remember("Do not restore this deleted value", key = deletedKey)
            repository.forget(deletedId, permanent = false)
            repository.remember("Old superseded value", key = versionedKey)
            repository.remember("Current active value", key = versionedKey)

            val backup = repository.exportMemoriesAsJson()
            dao.deleteMemoriesByKeyword(suffix)
            val restoredCount = repository.importMemoriesFromJson(backup)

            assertEquals(2, restoredCount)
            assertEquals(1, dao.getMemoriesByKeyIncludingInactive(activeKey).count { it.status == MemoryEntity.STATUS_ACTIVE })
            assertTrue(dao.getMemoriesByKeyIncludingInactive(deletedKey).none { it.status == MemoryEntity.STATUS_ACTIVE })
            val restoredVersion = dao.getMemoriesByKeyIncludingInactive(versionedKey).single { it.status == MemoryEntity.STATUS_ACTIVE }
            assertEquals("Current active value", restoredVersion.value)
            assertEquals(MemoryEntity.STATUS_ACTIVE, restoredVersion.status)
        } finally {
            dao.deleteMemoriesByKeyword(suffix)
        }
    }
    @Test
    fun importingOlderBackupDoesNotReplaceCurrentActiveMemory() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = MemoryDatabase.getInstance(context).memoryDao()
        val repository = MemoryRepository(dao, DeterministicLocalEmbeddingProvider())
        val key = "backup_collision_${UUID.randomUUID()}"
        try {
            repository.remember("Earlier backup value", key = key)
            val backup = repository.exportMemoriesAsJson()
            repository.remember("Current local value", key = key)
            assertEquals(0, repository.importMemoriesFromJson(backup))
            assertEquals("Current local value", dao.getActiveMemoryByKey(key)?.value)
        } finally {
            dao.getMemoriesByKeyIncludingInactive(key).firstOrNull()?.let { dao.permanentlyDeleteMemoryById(it.id) }
        }
    }

    @Test
    fun backupExcludesExpiredAndDerivedMetadataAndLegacyRestoreSkipsExpired() = runBlocking {
        val dao = MemoryDatabase.getInstance(InstrumentationRegistry.getInstrumentation().targetContext).memoryDao()
        val repository = MemoryRepository(dao)
        val activeKey = "portable_${UUID.randomUUID()}"
        val expiredKey = "expired_${UUID.randomUUID()}"
        val active = repository.remember("Portable backup value", key = activeKey)
        val expired = repository.remember("Old value", key = expiredKey, expiryTimeMs = 1L)
        try {
            val records = com.google.gson.JsonParser.parseString(repository.exportMemoriesAsJson()).asJsonArray
            val activeRecord = records.first { it.asJsonObject.get("key").asString == activeKey }.asJsonObject
            assertEquals("Portable backup value", activeRecord.get("value").asString)
            assertTrue(!activeRecord.has("syncId") && !activeRecord.has("embeddingJson"))
            assertTrue(records.none { it.asJsonObject.get("key").asString == expiredKey })

            val legacy = com.google.gson.Gson().toJson(listOf(dao.getMemoryById(expired)))
            dao.permanentlyDeleteMemoryById(expired)
            assertEquals(0, repository.importMemoriesFromJson(legacy))
            assertTrue(dao.getMemoriesByKeyIncludingInactive(expiredKey).isEmpty())
        } finally {
            dao.permanentlyDeleteMemoryById(active)
            dao.permanentlyDeleteMemoryById(expired)
        }
    }

    @Test
    fun correctingMemoryRefreshesEmbeddingAndRejectsEmptySanitizedContent() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = MemoryDatabase.getInstance(context).memoryDao()
        val key = "correction_${UUID.randomUUID()}"
        val provider = DeterministicLocalEmbeddingProvider()
        val repository = MemoryRepository(dao, provider)

        try {
            val id = repository.remember(
                content = "Original memory value",
                key = key,
                category = MemoryEntity.CATEGORY_NOTES
            )
            assertTrue(repository.correct(id, "Corrected durable memory value"))
            val corrected = dao.getMemoriesByKeyIncludingInactive(key).single { it.id == id }
            assertEquals("Corrected durable memory value", corrected.value)
            assertTrue(corrected.embeddingJson?.isNotBlank() == true)
            assertEquals(provider.modelName, corrected.embeddingModel)
            assertEquals(provider.dimension, corrected.embeddingDimension)

            var emptyCorrectionRejected = false
            try {
                repository.correct(id, "   ")
            } catch (_: IllegalArgumentException) {
                emptyCorrectionRejected = true
            }
            assertTrue("An empty correction must be rejected.", emptyCorrectionRejected)
            assertEquals("Corrected durable memory value", dao.getMemoriesByKeyIncludingInactive(key).single { it.id == id }.value)
        } finally {
            dao.deleteMemoriesByKeyword(key)
        }
    }
    @Test
    fun failedEmbeddingDoesNotSupersedeExistingMemoryAndReplacementIsAtomic() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = MemoryDatabase.getInstance(context).memoryDao()
        val key = "transaction_${UUID.randomUUID()}"
        val stableRepository = MemoryRepository(dao, DeterministicLocalEmbeddingProvider())

        try {
            stableRepository.remember(
                content = "Original durable value",
                key = key,
                category = MemoryEntity.CATEGORY_NOTES
            )

            val failingProvider = object : EmbeddingProvider {
                override val modelName: String = "failing-test-provider"
                override val dimension: Int = 128
                override fun isAvailable(): Boolean = true
                override suspend fun generateEmbedding(text: String): FloatArray? {
                    throw IllegalStateException("Simulated embedding failure")
                }
            }
            val failingRepository = MemoryRepository(dao, failingProvider)
            var replacementFailed = false
            try {
                failingRepository.remember(
                    content = "Replacement value must not displace the original",
                    key = key,
                    category = MemoryEntity.CATEGORY_NOTES
                )
            } catch (_: IllegalStateException) {
                replacementFailed = true
            }
            assertTrue("The simulated embedding failure must be surfaced.", replacementFailed)

            val afterFailure = dao.getMemoriesByKeyIncludingInactive(key)
            assertEquals(1, afterFailure.size)
            assertEquals(MemoryEntity.STATUS_ACTIVE, afterFailure.single().status)
            assertEquals("Original durable value", afterFailure.single().value)

            stableRepository.remember(
                content = "Committed replacement value",
                key = key,
                category = MemoryEntity.CATEGORY_NOTES
            )
            val afterReplacement = dao.getMemoriesByKeyIncludingInactive(key)
            assertEquals(2, afterReplacement.size)
            assertEquals(1, afterReplacement.count { it.status == MemoryEntity.STATUS_ACTIVE })
            assertEquals(
                "Committed replacement value",
                afterReplacement.single { it.status == MemoryEntity.STATUS_ACTIVE }.value
            )
            assertTrue(afterReplacement.any { it.status == MemoryEntity.STATUS_SUPERSEDED })
        } finally {
            dao.deleteMemoriesByKeyword(key)
        }
    }
}
