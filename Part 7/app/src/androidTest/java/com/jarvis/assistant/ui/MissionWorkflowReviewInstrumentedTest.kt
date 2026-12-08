package com.jarvis.assistant.ui

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.automation.accessibility.JarvisAccessibilityService
import com.jarvis.assistant.automation.grounding.ScreenGroundingEngine
import com.jarvis.assistant.automation.macro.MacroCompiler
import com.jarvis.assistant.automation.mission.EvidenceType
import com.jarvis.assistant.automation.mission.MissionEngine
import com.jarvis.assistant.automation.mission.MissionOverallStatus
import com.jarvis.assistant.automation.mission.MissionStepStatus
import com.jarvis.assistant.automation.mission.MissionVerificationEvidence
import com.jarvis.assistant.ui.directives.MissionDeskActivity
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class MissionWorkflowReviewInstrumentedTest {
    @Test fun savingAndReopeningPinnedNavigationLeavesMissionUntouched() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val library = (context.applicationContext as JarvisApp).preferences.savedWorkflows
        val suffix = UUID.randomUUID().toString().replace("-", "")
        val name = "Navigation review ${suffix.take(8)}"
        val first = "com.example.fixture.a$suffix"
        val second = "com.example.fixture.b$suffix"
        val json = """
            {"name":"$name","steps":[
                {"tool":"open_app","arguments":{"app_name":"$first","package_name":"$first"}},
                {"tool":"open_app","arguments":{"app_name":"$second","package_name":"$second"}}
            ]}
        """.trimIndent()

        val expectedPackages = listOf(first, second)
        assertEquals(expectedPackages, MacroCompiler.compile(json).steps.map { it.parameters["package_name"] })

        try {
            var missionIdBeforeSave: String? = null
            ActivityScenario.launch<MissionDeskActivity>(Intent(context, MissionDeskActivity::class.java)).use { scenario ->
                missionIdBeforeSave = MissionEngine.activeMission.value?.missionId
                val newLabel = context.getString(R.string.workflow_new)
                scenario.onActivity { activity ->
                    val entry = descendants(activity.window.decorView)
                        .filterIsInstance<Button>().first { it.text.toString() == newLabel }
                    assertTrue(entry.performClick())
                }
                inDialog(scenario, "workflow editor") { dialog ->
                    val editor = descendants(dialog).filterIsInstance<EditText>().firstOrNull()
                        ?: return@inDialog false
                    editor.setText(json)
                    click(dialog, android.R.id.button1, context.getString(R.string.workflow_review))
                }
                inDialog(scenario, "review Save button") { dialog ->
                    click(dialog, android.R.id.button3, context.getString(R.string.workflow_save))
                }
                waitFor("saved workflow") { library.findByName(name) != null }
                assertEquals(missionIdBeforeSave, MissionEngine.activeMission.value?.missionId)
            }

            val saved = checkNotNull(library.findByName(name))
            assertEquals(expectedPackages, MacroCompiler.compile(saved.json).steps.map {
                it.parameters["package_name"]
            })
            ActivityScenario.launch<MissionDeskActivity>(MissionDeskActivity.reviewIntent(context, saved.id)).use { scenario ->
                inDialog(scenario, "saved-workflow review") { dialog ->
                    val message = dialog.findViewById<TextView>(android.R.id.message)?.text?.toString()
                        ?: return@inDialog false
                    if (!message.contains(first)) return@inDialog false
                    assertTrue("Both pinned destinations must be shown in order",
                        message.indexOf(first) >= 0 && message.indexOf(second) > message.indexOf(first))
                    assertTrue("Reopening should offer a separate, explicit Start action",
                        dialog.findViewById<Button>(android.R.id.button1)?.text?.toString()
                            .equals(context.getString(R.string.workflow_start), ignoreCase = true))
                    click(dialog, android.R.id.button2, context.getString(android.R.string.cancel))
                }
                assertEquals(missionIdBeforeSave, MissionEngine.activeMission.value?.missionId)
            }
        } finally {
            library.findByName(name)?.let { library.delete(it) }
        }
    }

    @Test fun explicitlyStartingSavedWorkflowVerifiesBothFixtureLaunches() {
        assumeTrue("Only run with the isolated CI fixture apps",
            InstrumentationRegistry.getArguments().getString("jarvisReplayFixture") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val library = (context.applicationContext as JarvisApp).preferences.savedWorkflows
        val first = "com.example.jarvis.replay.alpha"
        val second = "com.example.jarvis.replay.beta"
        val expected = listOf(first, second)
        val name = "Replay fixture ${UUID.randomUUID()}"
        val json = """
            {"name":"$name","steps":[
                {"tool":"open_app","arguments":{"app_name":"$first","package_name":"$first"}},
                {"tool":"open_app","arguments":{"app_name":"$second","package_name":"$second"}}
            ]}
        """.trimIndent()

        waitFor("accessibility service in disposable emulator") { JarvisAccessibilityService.instance != null }
        expected.forEach { target ->
            assertTrue("Missing fixture launch activity: $target",
                context.packageManager.getLaunchIntentForPackage(target) != null)
        }
        try {
            library.save(json)
            val saved = checkNotNull(library.findByName(name))
            ActivityScenario.launch<MissionDeskActivity>(MissionDeskActivity.reviewIntent(context, saved.id)).use { scenario ->
                inDialog(scenario, "saved workflow Start button") { dialog ->
                    val preview = dialog.findViewById<TextView>(android.R.id.message)?.text?.toString()
                        ?: return@inDialog false
                    if (!expected.all { preview.contains(it) }) return@inDialog false
                    click(dialog, android.R.id.button1, context.getString(R.string.workflow_start))
                }
                waitFor("terminal result for fixture workflow", timeoutMs = 20_000) {
                    val mission = MissionEngine.activeMission.value
                    mission?.goal == name && mission.status in setOf(
                        MissionOverallStatus.COMPLETED, MissionOverallStatus.PARTIALLY_COMPLETED,
                        MissionOverallStatus.FAILED, MissionOverallStatus.CANCELLED,
                        MissionOverallStatus.UNVERIFIED, MissionOverallStatus.PAUSED,
                        MissionOverallStatus.WAITING_FOR_APPROVAL, MissionOverallStatus.CLARIFICATION_REQUIRED,
                    )
                }
                val mission = checkNotNull(MissionEngine.activeMission.value)
                assertEquals(mission.outcomeSummary, MissionOverallStatus.COMPLETED, mission.status)
                assertEquals(List(2) { MissionStepStatus.COMPLETED }, mission.steps.map { it.status })
                assertTrue(mission.steps.all { it.verificationEvidence?.isVerified == true })
                assertEquals(expected, mission.steps.map { it.verificationEvidence?.observedAppPackage })
            }

            // Revoke the service on the isolated fixture only, then explicitly Start again.
            // The second run must fail closed without even opening the first fixture.
            val service = checkNotNull(JarvisAccessibilityService.instance)
            InstrumentationRegistry.getInstrumentation().runOnMainSync { service.disableSelf() }
            waitFor("accessibility revocation") { JarvisAccessibilityService.instance == null }
            val previousId = MissionEngine.activeMission.value?.missionId
            ActivityScenario.launch<MissionDeskActivity>(MissionDeskActivity.reviewIntent(context, saved.id)).use { scenario ->
                inDialog(scenario, "Start saved workflow with accessibility revoked") { dialog ->
                    click(dialog, android.R.id.button1, context.getString(R.string.workflow_start))
                }
                waitFor("revoked workflow result", timeoutMs = 20_000) {
                    val mission = MissionEngine.activeMission.value
                    mission != null && mission.missionId != previousId && mission.goal == name &&
                        mission.status !in setOf(MissionOverallStatus.EXECUTING, MissionOverallStatus.VERIFYING)
                }
                val blocked = checkNotNull(MissionEngine.activeMission.value)
                assertEquals(blocked.outcomeSummary, MissionOverallStatus.FAILED, blocked.status)
                assertTrue(blocked.steps.all { it.verificationEvidence?.observedAppPackage == null })
                assertEquals(Lifecycle.State.RESUMED, scenario.state)
            }
        } finally {
            library.findByName(name)?.let { library.delete(it) }
        }
    }

    @Test fun losingAccessibilityDuringScreenWaitPreventsNextLaunch() {
        assumeTrue("Only run in the isolated workflow fixture",
            InstrumentationRegistry.getArguments().getString("jarvisReplayFixture") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val library = (context.applicationContext as JarvisApp).preferences.savedWorkflows
        val first = "com.example.jarvis.replay.alpha"
        val second = "com.example.jarvis.replay.beta"
        val name = "Revocation fixture ${UUID.randomUUID()}"
        val json = """
            {"name":"$name","steps":[
                {"tool":"open_app","arguments":{"app_name":"$first","package_name":"$first"}},
                {"tool":"wait_for_screen_text","arguments":{"package_name":"$first","text":"Not shown $name","timeout_ms":10000}},
                {"tool":"open_app","arguments":{"app_name":"$second","package_name":"$second"}}
            ]}
        """.trimIndent()
        waitFor("connected service for revocation fixture") { JarvisAccessibilityService.instance != null }
        try {
            library.save(json)
            val saved = checkNotNull(library.findByName(name))
            ActivityScenario.launch<MissionDeskActivity>(MissionDeskActivity.reviewIntent(context, saved.id)).use { scenario ->
                inDialog(scenario, "Start revocation fixture") { dialog ->
                    click(dialog, android.R.id.button1, context.getString(R.string.workflow_start))
                }
                waitFor("first launch verified and screen wait running") {
                    val mission = MissionEngine.activeMission.value
                    mission?.goal == name && mission.steps.first().verificationEvidence?.observedAppPackage == first &&
                        mission.steps[1].status == MissionStepStatus.RUNNING
                }
                val service = checkNotNull(JarvisAccessibilityService.instance)
                instrumentation.runOnMainSync { service.disableSelf() }
                waitFor("accessibility disconnected") { JarvisAccessibilityService.instance == null }
                waitFor("workflow stops without waiting out its full deadline", timeoutMs = 5_000) {
                    val mission = MissionEngine.activeMission.value
                    mission?.goal == name && mission.status == MissionOverallStatus.UNVERIFIED
                }
                val mission = checkNotNull(MissionEngine.activeMission.value)
                assertEquals(MissionStepStatus.COMPLETED, mission.steps[0].status)
                assertEquals(MissionStepStatus.FAILED, mission.steps[1].status)
                assertEquals(MissionStepStatus.PENDING, mission.steps[2].status)
                assertEquals(null, mission.steps[2].verificationEvidence)
                assertTrue(runBlocking { MissionEngine.acknowledgeUnverifiedMission(mission.missionId) })
            }
        } finally {
            library.findByName(name)?.let { library.delete(it) }
        }
    }

    @Test fun identicalLabelInWrongAppDoesNotAdvanceWorkflow() {
        assumeTrue("Only run in the isolated workflow fixture",
            InstrumentationRegistry.getArguments().getString("jarvisReplayFixture") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val library = (context.applicationContext as JarvisApp).preferences.savedWorkflows
        val expected = "com.example.jarvis.replay.alpha"
        val other = "com.example.jarvis.replay.beta"
        // Each inert fixture actually renders its package name as its visible label.
        // Beta therefore matches the requested text but not the required app identity.
        val name = "Wrong app fixture ${UUID.randomUUID()}"
        val json = """
            {"name":"$name","steps":[
                {"tool":"open_app","arguments":{"app_name":"$other","package_name":"$other"}},
                {"tool":"wait_for_screen_text","arguments":{"package_name":"$expected","text":"$other","timeout_ms":6000}},
                {"tool":"open_app","arguments":{"app_name":"$expected","package_name":"$expected"}}
            ]}
        """.trimIndent()
        waitFor("connected service for wrong app fixture") { JarvisAccessibilityService.instance != null }
        try {
            library.save(json)
            val saved = checkNotNull(library.findByName(name))
            ActivityScenario.launch<MissionDeskActivity>(MissionDeskActivity.reviewIntent(context, saved.id)).use { scenario ->
                inDialog(scenario, "Start wrong app fixture") { dialog ->
                    click(dialog, android.R.id.button1, context.getString(R.string.workflow_start))
                }
                waitFor("matching text visible in Beta while the wait expects Alpha") {
                    val mission = MissionEngine.activeMission.value
                    if (mission?.goal != name || mission.steps[1].status != MissionStepStatus.RUNNING) {
                        return@waitFor false
                    }
                    var observed = false
                    instrumentation.runOnMainSync {
                        val service = JarvisAccessibilityService.instance ?: return@runOnMainSync
                        val screen = ScreenGroundingEngine.captureScreen(service, forReadOnly = true)
                        observed = screen.isFresh && screen.foregroundPackage == other &&
                            screen.elements.any { it.isVisibleToUser && it.displayLabel == other }
                    }
                    observed
                }
                waitFor("wrong-app wait rejected", timeoutMs = 10_000) {
                    val mission = MissionEngine.activeMission.value
                    mission?.goal == name && mission.status == MissionOverallStatus.UNVERIFIED
                }
                val mission = checkNotNull(MissionEngine.activeMission.value)
                assertEquals(other, mission.steps[0].verificationEvidence?.observedAppPackage)
                assertEquals(MissionStepStatus.FAILED, mission.steps[1].status)
                assertEquals(MissionStepStatus.PENDING, mission.steps[2].status)
                assertEquals(null, mission.steps[2].verificationEvidence)
                assertTrue(runBlocking { MissionEngine.acknowledgeUnverifiedMission(mission.missionId) })
            }
        } finally {
            library.findByName(name)?.let { library.delete(it) }
        }
    }

    @Test fun unsupportedScrollDoesNotAdvanceWorkflow() {
        assumeTrue("Only run in the isolated workflow fixture",
            InstrumentationRegistry.getArguments().getString("jarvisReplayFixture") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val library = (context.applicationContext as JarvisApp).preferences.savedWorkflows
        val first = "com.example.jarvis.replay.alpha"
        val second = "com.example.jarvis.replay.beta"
        // The first fixture is a single TextView, with no scrollable region.
        val name = "Unsupported scroll fixture ${UUID.randomUUID()}"
        val json = """
            {"name":"$name","steps":[
                {"tool":"open_app","arguments":{"app_name":"$first","package_name":"$first"}},
                {"tool":"scroll_screen","arguments":{"direction":"down"}},
                {"tool":"open_app","arguments":{"app_name":"$second","package_name":"$second"}}
            ]}
        """.trimIndent()
        waitFor("connected service for scroll fixture") { JarvisAccessibilityService.instance != null }
        try {
            library.save(json)
            val saved = checkNotNull(library.findByName(name))
            ActivityScenario.launch<MissionDeskActivity>(MissionDeskActivity.reviewIntent(context, saved.id)).use { scenario ->
                inDialog(scenario, "Start unsupported scroll fixture") { dialog ->
                    click(dialog, android.R.id.button1, context.getString(R.string.workflow_start))
                }
                waitFor("unsupported scroll stops the mission", timeoutMs = 12_000) {
                    val mission = MissionEngine.activeMission.value
                    mission?.goal == name && mission.status == MissionOverallStatus.UNVERIFIED
                }
                val mission = checkNotNull(MissionEngine.activeMission.value)
                assertEquals(MissionStepStatus.COMPLETED, mission.steps[0].status)
                assertEquals(first, mission.steps[0].verificationEvidence?.observedAppPackage)
                // The mission treats scrolls as non-idempotent: without evidence it
                // must stop as UNVERIFIED, not retry or mark the action completed.
                assertEquals(MissionStepStatus.UNVERIFIED, mission.steps[1].status)
                val evidence = checkNotNull(mission.steps[1].verificationEvidence)
                assertEquals(EvidenceType.UNVERIFIED, evidence.evidenceType)
                assertTrue("Scroll must not be marked verified", !evidence.isVerified)
                assertTrue(evidence.details, evidence.details.contains("automatic retry suppressed"))
                assertEquals(MissionStepStatus.PENDING, mission.steps[2].status)
                assertEquals(null, mission.steps[2].verificationEvidence)
                assertTrue(runBlocking { MissionEngine.acknowledgeUnverifiedMission(mission.missionId) })
            }
        } finally {
            library.findByName(name)?.let { library.delete(it) }
        }
    }

    @Test fun cancelButtonPreservesInFlightResultAndNeverDispatchesNextStep() {
        assumeTrue("Only run in the isolated workflow fixture",
            InstrumentationRegistry.getArguments().getString("jarvisReplayFixture") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val library = (context.applicationContext as JarvisApp).preferences.savedWorkflows
        val name = "Cancel fixture ${UUID.randomUUID()}"
        val first = "Offline test alpha"
        val second = "Offline test beta"
        val json = """
            {"name":"$name","steps":[
                {"tool":"open_app","arguments":{"app_name":"$first"}},
                {"tool":"open_app","arguments":{"app_name":"$second"}}
            ]}
        """.trimIndent()

        val calls = ConcurrentLinkedQueue<String>()
        val finishFirst = CompletableDeferred<Unit>()
        val previousExecutor = MissionEngine.toolExecutor
        MissionEngine.toolExecutor = { step, _ ->
            val target = step.parameters["app_name"] as String
            calls.add(target)
            if (target == first) finishFirst.await()
            true to MissionVerificationEvidence(EvidenceType.UI_STATE_CHANGE, true, "Synthetic fixture result.")
        }
        try {
            library.save(json)
            val saved = checkNotNull(library.findByName(name))
            ActivityScenario.launch<MissionDeskActivity>(MissionDeskActivity.reviewIntent(context, saved.id)).use { scenario ->
                inDialog(scenario, "Start cancel fixture") { dialog ->
                    click(dialog, android.R.id.button1, context.getString(R.string.workflow_start))
                }
                waitFor("first synthetic action in flight") { calls.peek() == first }
                scenario.onActivity { activity ->
                    val cancel = descendants(activity.window.decorView).filterIsInstance<Button>().single {
                        it.text.toString() == "Cancel mission"
                    }
                    assertTrue(cancel.performClick())
                }
                waitFor("cancellation request reaches the mission engine") {
                    MissionEngine.activeMission.value?.outcomeSummary?.startsWith("Cancellation requested") == true
                }
                finishFirst.complete(Unit)
                waitFor("cancelled mission") {
                    MissionEngine.activeMission.value?.status == MissionOverallStatus.CANCELLED
                }
                val mission = checkNotNull(MissionEngine.activeMission.value)
                assertEquals(name, mission.goal)
                assertEquals(listOf(first), calls.toList())
                assertEquals(MissionStepStatus.COMPLETED, mission.steps.first().status)
                assertTrue(mission.steps.first().verificationEvidence?.isVerified == true)
                assertTrue(mission.steps.last().status in setOf(MissionStepStatus.PENDING, MissionStepStatus.CANCELLED))
                assertEquals(null, mission.steps.last().verificationEvidence)
            }
        } finally {
            finishFirst.complete(Unit)
            MissionEngine.toolExecutor = previousExecutor
            library.findByName(name)?.let { library.delete(it) }
        }
    }

    private fun inDialog(
        scenario: ActivityScenario<MissionDeskActivity>,
        description: String,
        operate: (View) -> Boolean,
    ) {
        waitFor(description) {
            var operated = false
            scenario.onActivity { activity ->
                // The IME can hold window focus even when a dialog and its actions are visible.
                operated = WindowInspector.getGlobalWindowViews().asReversed().any { window ->
                    window !== activity.window.decorView && window.isShown && operate(window)
                }
            }
            operated
        }
    }

    private fun click(root: View, id: Int, label: String): Boolean =
        root.findViewById<Button>(id)
            ?.takeIf { it.isShown && it.isEnabled && it.text.toString().equals(label, ignoreCase = true) }
            ?.performClick() == true

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
        }
    }

    private fun waitFor(description: String, timeoutMs: Long = 8_000, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        do {
            if (predicate()) return
            SystemClock.sleep(75)
        } while (SystemClock.elapsedRealtime() < deadline)
        throw AssertionError("Timed out waiting for $description")
    }
}
