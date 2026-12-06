package com.jarvis.assistant.automation.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeSearchCommandParserTest {
    @Test
    fun compoundSearchDoesNotBecomePlayback() {
        assertEquals(
            JarvisCommand.SearchYouTube("arijit singh songs"),
            CommandParser.parse("Open YouTube and search for Arijit Singh songs.").command,
        )
        assertEquals(
            JarvisCommand.SearchYouTube("play guitar"),
            CommandParser.parse("Open YouTube and search play guitar.").command,
        )
    }

    @Test
    fun hinglishSearchDoesNotBecomePlayback() {
        assertEquals(
            JarvisCommand.SearchYouTube("arijit singh ke gaane"),
            CommandParser.parse("YouTube pe Arijit Singh ke gaane search karo.").command,
        )
    }

    @Test
    fun searchTopicEndingInPlaybackWordsRemainsSearch() {
        assertEquals(
            JarvisCommand.SearchYouTube("gana chalao"),
            CommandParser.parse("YouTube pe search karo gana chalao.").command,
        )
        assertEquals(
            JarvisCommand.SearchYouTube("bajao"),
            CommandParser.parse("Search for bajao on YouTube.").command,
        )
    }

    @Test
    fun devanagariSearchAndWakePunctuationAreRecognized() {
        assertEquals(
            JarvisCommand.SearchYouTube("अरिजीत सिंह के गाने"),
            CommandParser.parse("हे जार्विस, यूट्यूब पर अरिजीत सिंह के गाने खोजो।").command,
        )
        assertFalse(CommandParser.parse("यूट्यूब पर खोजो।").command is JarvisCommand.SearchYouTube)
    }

    @Test
    fun searchDoesNotInterruptPendingConfirmation() {
        assertNull(CommandParser.parse("Search YouTube for Believer", isAwaitingConfirmation = true).command)
    }

    @Test
    fun explicitCompoundPlaybackStillWorks() {
        assertEquals(
            JarvisCommand.PlayYouTube("believer"),
            CommandParser.parse("Open YouTube and play Believer.").command,
        )
        assertFalse(CommandParser.parse("Open YouTube and search for").command is JarvisCommand.SearchYouTube)
    }
}
