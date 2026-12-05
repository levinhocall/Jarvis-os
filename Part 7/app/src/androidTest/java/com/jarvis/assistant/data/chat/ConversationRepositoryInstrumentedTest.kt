package com.jarvis.assistant.data.chat

import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.data.model.ChatTurn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@Database(
    entities = [ChatSessionEntity::class, ChatMessageEntity::class],
    version = 1,
    exportSchema = false
)
abstract class ConversationRepositoryTestDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
}

@RunWith(AndroidJUnit4::class)
class ConversationRepositoryInstrumentedTest {
    private lateinit var database: ConversationRepositoryTestDatabase

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(
            context,
            ConversationRepositoryTestDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        if (::database.isInitialized) database.close()
    }

    @Test
    fun appendTurnPersistsUserAndAssistantMessagesInOneSession() = runBlocking {
        val repository = ConversationRepository(database.chatDao())

        val sessionId = repository.appendTurn("Hello JARVIS", "Hello. How can I help?")

        assertNotNull(sessionId)
        val messages = repository.getMessages(sessionId!!)
        assertEquals(2, messages.size)
        assertEquals("USER", messages[0].role)
        assertEquals("Hello JARVIS", messages[0].content)
        assertEquals("ASSISTANT", messages[1].role)
        assertEquals("Hello. How can I help?", messages[1].content)
    }

    @Test
    fun standaloneTextTurnKeepsActualQuestionAndReplyTogether() = runBlocking {
        val repository = ConversationRepository(database.chatDao())
        val session = repository.prepareTextChatSession()
        assertTrue(repository.appendTextChatTurn(session, "Who is Tony Stark?", "Iron Man's civilian identity."))
        val messages = repository.getMessages(session)
        assertEquals(listOf("USER", "ASSISTANT"), messages.map { it.role })
        assertEquals(listOf("Who is Tony Stark?", "Iron Man's civilian identity."), messages.map { it.content })
        assertEquals("Who is Tony Stark?", repository.getSession(session)?.title)
    }

    @Test
    fun standaloneReplyCannotLandInReplacementOrClearedChat() = runBlocking {
        val repository = ConversationRepository(database.chatDao())
        val original = repository.prepareTextChatSession()
        val replacement = repository.startNewSession().id
        assertFalse(repository.appendTextChatTurn(original, "Old question", "Late reply"))
        assertTrue(repository.getMessages(original).isEmpty())
        assertTrue(repository.getMessages(replacement).isEmpty())
        repository.clearAllConversationData()
        assertFalse(repository.appendTextChatTurn(replacement, "Old replacement", "Late reply"))
        assertTrue(repository.getActiveSessionsFlow().first().isEmpty())
    }

    @Test
    fun historicalTurnImportIsIdempotentAcrossRetries() = runBlocking {
        val repository = ConversationRepository(database.chatDao())
        val session = repository.createNewSession("Imported history")
        val oldTurns = listOf(
            ChatTurn(id = "old-turn-1", userTranscript = "Question", jarvisResponse = "Answer", timestamp = 100L),
            ChatTurn(id = "old-turn-2", userTranscript = "Second", jarvisResponse = "Second answer", timestamp = 200L)
        )

        repository.mergeHistoricalTurns(session.id, oldTurns)
        repository.mergeHistoricalTurns(session.id, oldTurns)

        val messages = repository.getMessages(session.id)
        assertEquals(4, messages.size)
        assertEquals(listOf("USER", "ASSISTANT", "USER", "ASSISTANT"), messages.map { it.role })
        assertEquals(listOf("Question", "Answer", "Second", "Second answer"), messages.map { it.content })
    }

    @Test
    fun verifiedLegacyImportCommitsBeforeClearAndRetriesWithoutDuplicates() = runBlocking {
        val repository = ConversationRepository(database.chatDao())
        var raw: String? = """[{"id":"old","userTranscript":"Repeated","jarvisResponse":"Reply","timestamp":100}]"""
        assertTrue(runCatching {
            repository.migrateLegacyHistory({ raw }) { error("stopped before clear") }
        }.isFailure)
        repository.migrateLegacyHistory({ raw }) {
            raw = null
        }
        assertNull(raw)
        assertEquals(2, database.chatDao().getMessagesForSession("jarvis-legacy-chat-import").size)
    }

    @Test
    fun conflictingLegacyImportRollsBackAndDoesNotClearSource() = runBlocking {
        val repository = ConversationRepository(database.chatDao())
        val raw = """[{"id":"old","userTranscript":"Repeated","jarvisResponse":"Reply","timestamp":100}]"""
        val plan = LegacyChatImport.plan(raw)
        database.chatDao().insertSession(plan.session)
        database.chatDao().insertMessage(plan.messages.first().copy(content = "edited"))
        var cleared = false
        assertTrue(runCatching {
            repository.migrateLegacyHistory({ raw }) { cleared = true }
        }.isFailure)
        assertFalse(cleared)
        val rows = database.chatDao().getMessagesForSession(plan.session.id)
        assertEquals(1, rows.size) // The attempted missing assistant insert was rolled back.
        assertEquals("edited", rows.single().content)
    }

    @Test
    fun clearAllConversationDataRemovesEverySessionAndMessage() = runBlocking {
        val repository = ConversationRepository(database.chatDao())
        val first = repository.createNewSession("First")
        repository.appendTurn("Hello", "Hi")
        repository.startNewSession("Second")
        repository.appendTurn("Another", "Answer")

        repository.clearAllConversationData()

        assertNull(repository.currentSessionId.value)
        assertTrue(repository.getActiveSessionsFlow().first().isEmpty())
        assertTrue(repository.getArchivedSessionsFlow().first().isEmpty())
        assertTrue(repository.getMessages(first.id).isEmpty())
    }

    @Test
    fun repositoryRestoresLatestActiveSessionAfterRecreation() = runBlocking {
        val firstRepository = ConversationRepository(database.chatDao())
        val originalId = firstRepository.appendTurn("First question", "First answer")

        val recreatedRepository = ConversationRepository(database.chatDao())
        val restoredId = recreatedRepository.restoreMostRecentActiveSession()

        assertEquals(originalId, restoredId)
        val nextId = recreatedRepository.appendTurn("Second question", "Second answer")
        assertEquals(originalId, nextId)
        assertEquals(4, recreatedRepository.getMessages(originalId!!).size)
    }

    @Test
    fun startingNewSessionArchivesPreviousConversationAtomically() = runBlocking {
        val repository = ConversationRepository(database.chatDao())
        val previousId = repository.appendTurn("Old topic", "Old answer")
        val recreatedRepository = ConversationRepository(database.chatDao())
        val nextSession = recreatedRepository.startNewSession("New Chat")

        assertTrue(database.chatDao().getSessionById(previousId!!)!!.isArchived)
        assertEquals(nextSession.id, recreatedRepository.currentSessionId.value)
        assertTrue(recreatedRepository.getMessages(nextSession.id).isEmpty())
        assertEquals(1, database.chatDao().getActiveSessionsFlow().first().size)
    }

    @Test
    fun blankTurnDoesNotCreateAnEmptySession() = runBlocking {
        val repository = ConversationRepository(database.chatDao())

        assertEquals(null, repository.appendTurn("  ", "  "))
        assertTrue(database.chatDao().getActiveSessionsFlow().first().isEmpty())
    }
}
