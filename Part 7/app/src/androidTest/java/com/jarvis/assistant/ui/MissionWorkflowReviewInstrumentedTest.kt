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
                inDialog(scenario) { dialog ->
                    val editor = descendants(dialog).filterIsInstance<EditText>().firstOrNull()
                        ?: return@inDialog false
                    editor.setText(json)
                    click(dialog, context.getString(R.string.workflow_review))
                }
                inDialog(scenario) { dialog -> click(dialog, context.getString(R.string.workflow_save)) }
                waitFor("saved workflow") { library.findByName(name) != null }
                assertEquals(missionIdBeforeSave, MissionEngine.activeMission.value?.missionId)
            }

            val saved = checkNotNull(library.findByName(name))
            assertEquals(listOf(first, second), MacroCompiler.compile(saved.json).steps.map {
                it.parameters["package_name"]
            })
            ActivityScenario.launch<MissionDeskActivity>(MissionDeskActivity.reviewIntent(context, saved.id)).use { scenario ->
                inDialog(scenario) { dialog ->
                    val message = dialog.findViewById<TextView>(android.R.id.message)?.text?.toString().orEmpty()
                    assertTrue("Both pinned destinations must be shown in order",
                        message.indexOf(first) >= 0 && message.indexOf(second) > message.indexOf(first))
                    assertTrue("Reopening should offer a separate, explicit Start action",
                        descendants(dialog).filterIsInstance<Button>().any {
                            it.text.toString() == context.getString(R.string.workflow_start)
                        })
                    click(dialog, context.getString(android.R.string.cancel))
                }
                assertEquals(missionIdBeforeSave, MissionEngine.activeMission.value?.missionId)
            }
        } finally {
            library.findByName(name)?.let { library.delete(it) }
        }
    }

    private fun inDialog(scenario: ActivityScenario<MissionDeskActivity>, operate: (View) -> Boolean) {
        waitFor("workflow dialog") {
            var operated = false
            scenario.onActivity { activity ->
                val top = WindowInspector.getGlobalWindowViews().asReversed()
                    .firstOrNull { it !== activity.window.decorView && it.isShown && it.hasWindowFocus() }
                operated = top?.let(operate) == true
            }
            operated
        }
    }

    private fun click(root: View, text: String): Boolean = descendants(root).filterIsInstance<Button>()
        .firstOrNull { it.isShown && it.text.toString().equals(text, ignoreCase = true) }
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
