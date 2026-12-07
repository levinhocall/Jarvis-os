package com.jarvis.assistant.automation.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedWorkflowVoiceRequestTest {
    @Test fun preservesEnglishHindiAndHinglishTitles() {
        val requests = mapOf(
            "Hey Jarvis, review saved workflow Morning Routine!" to "Morning Routine",
            "OPEN WORKFLOW Drive & Map" to "Drive & Map",
            "workflow Morning  Routine review karo" to "Morning  Routine",
            "saved workflow Wi-Fi kholo" to "Wi-Fi",
            "Jarvis, workflow Notes dikhao?" to "Notes",
            "हे जार्विस, वर्कफ़्लो सुबह की तैयारी दिखाओ।" to "सुबह की तैयारी",
            "वर्कफ़्लो सुबह खोलो" to "सुबह",
        )
        requests.forEach { (input, title) ->
            assertEquals(input, title, SavedWorkflowVoiceRequest.nameFromFinalTranscript(input))
        }
    }

    @Test fun rejectsExecutionNegationIncidentalSpeechAndInvalidInput() {
        listOf(
            "run workflow Morning Routine",
            "start saved workflow Morning Routine",
            "workflow Notes chalao",
            "वर्कफ़्लो सुबह चलाओ",
            "don't open workflow Morning Routine",
            "workflow Notes mat kholo",
            "workflow Notes nahi dikhao",
            "वर्कफ़्लो सुबह मत खोलो",
            "I said review saved workflow Morning Routine",
            "What does open workflow mean?",
            "review workflow",
            "review workflow \nNotes",
            "review workflow \u2028Notes",
            "review workflow \u0000Notes",
            "review workflow " + "x".repeat(161),
        ).forEach { input ->
            assertNull(input, SavedWorkflowVoiceRequest.nameFromFinalTranscript(input))
        }
    }
}
