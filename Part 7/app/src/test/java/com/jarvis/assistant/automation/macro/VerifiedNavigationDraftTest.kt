package com.jarvis.assistant.automation.macro

import com.google.gson.JsonParser
import com.jarvis.assistant.automation.mission.EvidenceType
import com.jarvis.assistant.automation.mission.MissionDefinition
import com.jarvis.assistant.automation.mission.MissionOverallStatus
import com.jarvis.assistant.automation.mission.MissionRisk
import com.jarvis.assistant.automation.mission.MissionStep
import com.jarvis.assistant.automation.mission.MissionStepStatus
import com.jarvis.assistant.automation.mission.MissionVerificationEvidence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class VerifiedNavigationDraftTest {
    private val own = "com.jarvis.test"
    private val first = launch("com.example.first")
    private val second = launch("com.example.second")

    @Test
    fun capturesOnlyConfirmedPackageIdentifiersInOrder() {
        val packages = checkNotNull(VerifiedNavigationDraft.packages(completed(first, second), own))
        assertEquals(listOf("com.example.first", "com.example.second"), packages)
        val json = VerifiedNavigationDraft.json("My apps", packages)
        assertFalse(json.contains("original private"))
        val rows = JsonParser.parseString(json).asJsonObject.getAsJsonArray("steps")
        assertEquals(2, rows.size())
        val args = rows[0].asJsonObject.getAsJsonObject("arguments")
        assertEquals(setOf("app_name", "package_name"), args.keySet())
        assertEquals("com.example.first", args.get("package_name").asString)
    }

    @Test
    fun refusesWholeDraftIfAnyActionIsUnverifiedOrNotNavigation() {
        for (blocked in listOf(
            first.copy(toolName = "inspect_screen"),
            first.copy(riskLevel = MissionRisk.HIGH_CONSEQUENTIAL),
            first.copy(status = MissionStepStatus.UNVERIFIED),
            first.copy(verificationEvidence = first.verificationEvidence!!.copy(isVerified = false)),
            first.copy(verificationEvidence = first.verificationEvidence!!.copy(observedAppPackage = null)),
            first.copy(verificationEvidence = first.verificationEvidence!!.copy(evidenceType = EvidenceType.TOOL_RESULT_VERIFIED)),
        )) {
            assertNull(VerifiedNavigationDraft.packages(completed(blocked, second), own))
        }
        assertNull(VerifiedNavigationDraft.packages(completed(first).copy(status = MissionOverallStatus.PARTIALLY_COMPLETED), own))
    }

    @Test
    fun rejectsProtectedPrivateAndInvalidDestinations() {
        for (pkg in listOf(own, "com.phonepe.app", "com.android.settings", "not a package")) {
            assertNull(VerifiedNavigationDraft.packages(completed(launch(pkg)), own))
        }
    }

    private fun completed(vararg steps: MissionStep) = MissionDefinition(
        goal = "original private command",
        steps = steps.toList(),
        status = MissionOverallStatus.COMPLETED,
    )

    private fun launch(pkg: String) = MissionStep(
        title = "original private label",
        toolName = "open_app",
        parameters = mapOf("app_name" to "original private argument"),
        status = MissionStepStatus.COMPLETED,
        verificationEvidence = MissionVerificationEvidence(
            EvidenceType.UI_STATE_CHANGE, true, "original private evidence", observedAppPackage = pkg,
        ),
    )
}
