package com.jarvis.assistant.ui

import android.content.Intent
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.webkit.WebView
import android.widget.ListView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.ui.home.MainActivity
import com.jarvis.assistant.util.VisualMotionSettings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ControlsNavigationInstrumentedTest {
    @Test fun controlsSurviveRotationAndHomeRespectsLightThemeAndLocalAssetIsolation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = (context.applicationContext as JarvisApp).preferences
        val previousTheme = preferences.appTheme
        val previousMotion = VisualMotionSettings.preference(context)
        preferences.appTheme = "light"
        VisualMotionSettings.setPreference(context, true)
        val scenario = ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java))
        try {
            scenario.onActivity { activity ->
                assertEquals("light", preferences.appTheme)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.bottomDock).visibility)
                assertTrue(activity.findViewById<View>(R.id.btnTopChat).performClick())
            }
            val controlsLabel = context.getString(R.string.phase2_home_nav_controls)
            val selected = if (Build.VERSION.SDK_INT >= 29) {
                instrumentation.waitForIdleSync()
                var targetList: ListView? = null
                var targetPosition = -1
                scenario.onActivity { activity ->
                    // AlertDialog is a separate window; its list rows may be offscreen and
                    // absent from the accessibility tree on compact emulator displays.
                    for (root in WindowInspector.getGlobalWindowViews().asReversed()) {
                        if (root === activity.window.decorView) continue
                        val list = findDialogList(root) ?: continue
                        val position = (0 until list.count).firstOrNull {
                            list.adapter.getItem(it)?.toString() == controlsLabel
                        } ?: continue
                        targetList = list
                        targetPosition = position
                        list.setSelection(position)
                        break
                    }
                }
                instrumentation.waitForIdleSync()
                var clicked = false
                scenario.onActivity {
                    targetList?.let { list ->
                        val row = list.getChildAt(targetPosition - list.firstVisiblePosition)
                        clicked = row != null && row.isShown && list.performItemClick(
                            row, targetPosition, list.adapter.getItemId(targetPosition)
                        )
                    }
                }
                clicked
            } else {
                var clicked = false
                repeat(30) {
                    if (!clicked) {
                        instrumentation.waitForIdleSync()
                        val matches = instrumentation.uiAutomation.rootInActiveWindow
                            ?.findAccessibilityNodeInfosByText(controlsLabel).orEmpty()
                        val label = matches.firstOrNull { it.text?.toString() == controlsLabel }
                        val clickable = label?.takeIf { it.isClickable } ?: label?.parent?.takeIf { it.isClickable }
                        clicked = clickable?.performAction(
                            android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
                        ) == true
                        if (!clicked) android.os.SystemClock.sleep(100)
                    }
                }
                clicked
            }
            assertTrue("Controls must open from the visible Workspace menu", selected)
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertTrue(activity.findViewById<View>(R.id.btnControlWake).isShown)
                assertTrue(activity.findViewById<TextView>(R.id.tvControlAccessibility).text.startsWith("Accessibility:"))
                assertNull(com.jarvis.assistant.audio.MicrophoneOwnership.owner.value)
                assertEquals(
                    context.getString(R.string.controls_status_voice, context.getString(R.string.controls_voice_idle)),
                    activity.findViewById<TextView>(R.id.tvControlVoice).text.toString()
                )
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertTrue(activity.findViewById<View>(R.id.btnControlWake).isShown)
                assertTrue(activity.findViewById<View>(R.id.btnControlsBack).performClick())
                val web = activity.findViewById<WebView>(R.id.orbWebView)
                assertFalse(web.settings.allowFileAccess)
                assertFalse(web.settings.allowContentAccess)
                assertFalse(web.settings.domStorageEnabled)
                assertEquals(android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW, web.settings.mixedContentMode)
                assertEquals("https://appassets.androidplatform.net/assets/orb.html?embedded=1&mode=neural_wave", web.url)
                activity.selectTab(MainActivity.TAB_CODING)
                assertTrue(activity.supportFragmentManager.findFragmentByTag("TAB_2")?.isHidden == false)
                activity.selectTab(MainActivity.TAB_CONTROLS)
                assertTrue(activity.findViewById<View>(R.id.btnControlWake).isShown)
            }
        } finally {
            scenario.close()
            preferences.appTheme = previousTheme
            VisualMotionSettings.setPreference(context, previousMotion)
        }
    }
    private fun findDialogList(view: View): ListView? {
        if (view is ListView && view.isShown) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findDialogList(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }
}
