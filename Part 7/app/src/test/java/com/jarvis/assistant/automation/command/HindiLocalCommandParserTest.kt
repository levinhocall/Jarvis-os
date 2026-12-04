package com.jarvis.assistant.automation.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HindiLocalCommandParserTest {
    @Test fun exactHindiPhrasesUseTheExistingLocalControls() {
        val pairs = listOf(
            "जार्विस, टॉर्च चालू करो।" to "turn on flashlight",
            "टॉर्च बुझाओ" to "turn off flashlight",
            "आवाज़  बढ़ाओ" to "volume up",
            "हे जार्विस आवाज कम करो" to "volume down",
            "आवाज़ बंद करो" to "mute",
            "स्क्रीन की चमक बढ़ाओ" to "brightness up",
            "स्क्रीन की चमक कम करो" to "brightness down",
        )
        pairs.forEach { (hindi, english) ->
            val expected = CommandParser.parse(english)
            assertTrue(english, expected.command is JarvisCommand.Flash ||
                expected.command is JarvisCommand.Volume || expected.command is JarvisCommand.Brightness)
            assertEquals(hindi, expected, CommandParser.parse(hindi))
        }
    }

    @Test fun negationsAndQuotedPhrasesDoNotBecomeLocalActions() {
        listOf(
            "टॉर्च चालू मत करो",
            "उसने कहा टॉर्च चालू करो",
            "क्या तुमने आवाज कम करो कहा",
            "टॉर्च चालू करो और कॉल करो",
            "जार्विसटॉर्च चालू करो",
        ).forEach { phrase ->
            val command = CommandParser.parse(phrase).command
            assertFalse(phrase, command is JarvisCommand.Flash || command is JarvisCommand.Volume ||
                command is JarvisCommand.Brightness)
        }
    }

    @Test fun aliasesStayOutOfPendingConfirmationAndContactRouting() {
        val phrase = "टॉर्च चालू करो"
        assertFalse(CommandParser.parse(phrase, isAwaitingConfirmation = true).command is JarvisCommand.Flash)
        assertEquals(JarvisCommand.DisambiguationChoice(phrase),
            CommandParser.parse(phrase, isAwaitingDisambiguation = true).command)
    }
}
