package com.jarvis.assistant.automation.macro

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.jarvis.assistant.automation.accessibility.FinancialScreenPolicy
import com.jarvis.assistant.automation.mission.EvidenceType
import com.jarvis.assistant.automation.mission.MissionDefinition
import com.jarvis.assistant.automation.mission.MissionOverallStatus
import com.jarvis.assistant.automation.mission.MissionRisk
import com.jarvis.assistant.automation.mission.MissionStepStatus

/** Converts only a completed navigation mission to an explicit, local review draft. */
internal object VerifiedNavigationDraft {
    private val packageId = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")
    private val restrictedPackages = setOf(
        "com.android.systemui", "com.android.settings", "com.android.permissioncontroller",
        "com.google.android.permissioncontroller", "com.android.packageinstaller",
        "com.google.android.packageinstaller",
    )

    fun packages(mission: MissionDefinition, ownPackage: String): List<String>? {
        if (mission.status != MissionOverallStatus.COMPLETED || mission.steps.size !in 1..24) return null
        return mission.steps.map { step ->
            val evidence = step.verificationEvidence
            val observed = evidence?.observedAppPackage ?: return null
            if (step.toolName != "open_app" || step.status != MissionStepStatus.COMPLETED ||
                step.riskLevel != MissionRisk.LOW || !evidence.isVerified ||
                evidence.evidenceType != EvidenceType.UI_STATE_CHANGE ||
                observed.length > 255 || !packageId.matches(observed) || observed == ownPackage ||
                observed in restrictedPackages || FinancialScreenPolicy.isProtected(observed)
            ) return null
            observed
        }
    }

    fun json(name: String, packages: List<String>): String {
        require(name.trim().length in 1..160 && packages.size in 1..24)
        return JsonObject().apply {
            addProperty("name", name.trim())
            add("steps", JsonArray().apply {
                packages.forEach { target ->
                    require(target.length <= 255 && packageId.matches(target))
                    add(JsonObject().apply {
                        addProperty("tool", "open_app")
                        add("arguments", JsonObject().apply {
                            addProperty("app_name", target)
                            addProperty("package_name", target)
                        })
                    })
                }
            })
        }.toString()
    }
}
