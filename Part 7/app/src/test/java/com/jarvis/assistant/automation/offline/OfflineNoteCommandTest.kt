package com.jarvis.assistant.automation.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineNoteCommandTest {
    @Test fun exactSavePhrasesPreservePayloadWithoutInvokingHardware() {
        assertEquals(OfflineNoteCommand.Parsed.Save("Bring a torch"),
            OfflineNoteCommand.parse("Remember that Bring a torch"))
        assertEquals(OfflineNoteCommand.Parsed.Save("दूध लेना"),
            OfflineNoteCommand.parse("याद रखो: दूध लेना"))
        assertEquals(OfflineNoteCommand.Parsed.Save("bright hallway"),
            OfflineNoteCommand.parse("yaad rakhna bright hallway"))
        assertEquals(OfflineNoteCommand.Parsed.Other, OfflineNoteCommand.parse("notebook"))
        assertEquals(OfflineNoteCommand.Parsed.Other, OfflineNoteCommand.parse("don't remember this"))
    }

    @Test fun rejectsEmptyAndOverlongNotes() {
        assertEquals(OfflineNoteCommand.Parsed.Empty, OfflineNoteCommand.parse("note:  "))
        assertEquals(OfflineNoteCommand.Parsed.TooLong,
            OfflineNoteCommand.parse("note " + "x".repeat(OfflineNoteCommand.MAX_CHARS + 1)))
    }

    @Test fun temporaryNotesHaveFixedCapacityAndBoundedSearch() {
        val notes = TemporaryOfflineNotes()
        notes.save("oldest", "unique marker")
        repeat(OfflineNoteCommand.MAX_TEMP_NOTES) { index -> notes.save("note-$index", "Bring a torch") }
        assertTrue(notes.search("unique marker").isEmpty())
        assertEquals(8, notes.search("torch").size)
        assertTrue(notes.search("torch").first().startsWith("note-63:"))
    }
}
