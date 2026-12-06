package com.jarvis.assistant.ui

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.automation.macro.MacroCompiler
import com.jarvis.assistant.automation.mission.MissionEngine
import com.jarvis.assistant.ui.directives.MissionDeskActivity
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    private fun waitFor(description: String, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 8_000
        do {
            if (predicate()) return
            SystemClock.sleep(75)
        } while (SystemClock.elapsedRealtime() < deadline)
        throw AssertionError("Timed out waiting for $description")
    }
}
