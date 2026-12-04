package com.jarvis.assistant.automation

import android.app.UiAutomation
import android.os.SystemClock
import android.text.InputType
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.automation.accessibility.BoundedSemanticScroll
import com.jarvis.assistant.automation.accessibility.traverseBoundedTree
import com.jarvis.assistant.vision.ProjectionFixtureActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BoundedSemanticScrollTest {
    @Test
    fun realSemanticScrollMovesContentAndStaleRootDoesNotMoveIt() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        ActivityScenario.launch(ProjectionFixtureActivity::class.java).use { scenario ->
            lateinit var list: ScrollView
            scenario.onActivity { list = putSyntheticList(it, showPassword = false) }
            instrumentation.waitForIdleSync()
            val root = awaitFixtureRoot(automation, instrumentation.targetContext.packageName)
            try {
                val pkg = instrumentation.targetContext.packageName
                assertEquals(pkg, root.packageName.toString())
                assertEquals(BoundedSemanticScroll.Dispatch.CHANGED, BoundedSemanticScroll.dispatch(root, "down") { false })
                scenario.onActivity { assertEquals(0, list.scrollY) }
                val event = automation.executeAndWaitForEvent({
                    assertEquals(BoundedSemanticScroll.Dispatch.SENT, BoundedSemanticScroll.dispatch(root, "down") { true })
                }, {
                    it.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED &&
                        it.packageName?.toString() == pkg && it.windowId == root.windowId
                }, 3_000)
                @Suppress("DEPRECATION")
                event.recycle()
                scenario.onActivity { assertTrue("Semantic ACTION_SCROLL_FORWARD moved the fixture", list.scrollY > 0) }
            } finally {
                BoundedSemanticScroll.recycle(root)
            }
        }
    }

    @Test
    fun refusesVisiblePasswordEvenInsideScrollableWindow() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        ActivityScenario.launch(ProjectionFixtureActivity::class.java).use { scenario ->
            lateinit var list: ScrollView
            scenario.onActivity { list = putSyntheticList(it, showPassword = true) }
            instrumentation.waitForIdleSync()
            val root = awaitFixtureRoot(automation, instrumentation.targetContext.packageName, ::hasVisiblePassword)
            try {
                assertEquals(instrumentation.targetContext.packageName, root.packageName.toString())
                assertEquals(BoundedSemanticScroll.Dispatch.PROTECTED, BoundedSemanticScroll.dispatch(root, "down") { true })
                scenario.onActivity { assertEquals(0, list.scrollY) }
            } finally {
                BoundedSemanticScroll.recycle(root)
            }
        }
    }

    private fun awaitFixtureRoot(
        automation: UiAutomation,
        packageName: String,
        ready: (AccessibilityNodeInfo) -> Boolean = { true },
    ): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 10_000L
        while (SystemClock.uptimeMillis() < deadline) {
            val root = automation.rootInActiveWindow
            if (root != null) {
                if (root.packageName?.toString() == packageName && root.isVisibleToUser && root.childCount > 0 && ready(root)) {
                    return root
                }
                BoundedSemanticScroll.recycle(root)
            }
            SystemClock.sleep(60L)
        }
        error("The disposable JARVIS fixture did not expose an active accessibility window")
    }

    private fun hasVisiblePassword(root: AccessibilityNodeInfo): Boolean {
        var visible = false
        traverseBoundedTree(
            root, maxNodes = 32, maxMillis = 250,
            child = { node, index -> node.getChild(index) },
            childCount = { it.childCount }, release = BoundedSemanticScroll::recycle,
        ) { if (it.isVisibleToUser && it.isPassword) visible = true }
        return visible
    }

    private fun putSyntheticList(activity: ProjectionFixtureActivity, showPassword: Boolean): ScrollView {
        val rows = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            if (showPassword) addView(EditText(activity).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            })
            repeat(24) { index ->
                addView(TextView(activity).apply {
                    text = index.toString()
                    minHeight = (112 * resources.displayMetrics.density).toInt()
                })
            }
        }
        return ScrollView(activity).also {
            it.addView(rows)
            activity.setContentView(it)
        }
    }
}
