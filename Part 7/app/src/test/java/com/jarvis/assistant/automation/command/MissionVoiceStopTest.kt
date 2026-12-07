package com.jarvis.assistant.automation.command

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MissionVoiceStopTest {
    @Test fun finalStopPhrasesRecognizeEnglishHindiAndHinglish() {
        listOf("Stop the mission.", "Hey Jarvis, mission cancel karo!", "जार्विस, मिशन रोक दो।",
            "ruko", "  task  rok do ", "रुक जाओ!", "Jarvis stop task").forEach {
            assertTrue(it, MissionVoiceStop.matches(it))
        }
    }

    @Test fun negationQuestionsAndIncidentalWordsCannotCancelAMission() {
        listOf("don't stop", "mission mat rokna", "wait for the app", "why did you stop?",
            "stop using the browser and continue", "रुको मत", "task ko cancel mat karo",
            "cancelled yesterday", "stopwatch", "").forEach {
            assertFalse(it, MissionVoiceStop.matches(it))
        }
    }
}
