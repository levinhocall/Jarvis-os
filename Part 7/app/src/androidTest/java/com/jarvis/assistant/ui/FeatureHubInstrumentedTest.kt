package com.jarvis.assistant.ui

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.R
import com.jarvis.assistant.ui.home.FeatureHubActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeatureHubInstrumentedTest {
    @Test fun filtersRealToolsAndRestoresTheSearchAfterRecreation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch<FeatureHubActivity>(Intent(context, FeatureHubActivity::class.java)).use { scenario ->
            scenario.onActivity { activity ->
                val search = activity.findViewById<EditText>(R.id.workspaceSearch)
                val empty = activity.findViewById<View>(R.id.workspaceEmpty)
                val results = activity.findViewById<ViewGroup>(R.id.workspaceResults).getChildAt(0) as ViewGroup
                val cards = (0 until results.childCount).map { results.getChildAt(it) }.filter { it !== empty }
                assertTrue(cards.size > 1)
                search.setText("Privacy Shield")
                assertEquals(View.GONE, empty.visibility)
                assertTrue(cards.any { it.visibility == View.VISIBLE })
                assertTrue(cards.filter { it.visibility == View.VISIBLE }.all {
                    it.contentDescription?.contains("Privacy Shield", ignoreCase = true) == true
                })
                search.setText("no-matching-tool-042")
                assertEquals(View.VISIBLE, empty.visibility)
                assertTrue(cards.all { it.visibility == View.GONE })
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                val search = activity.findViewById<EditText>(R.id.workspaceSearch)
                val empty = activity.findViewById<View>(R.id.workspaceEmpty)
                assertEquals("no-matching-tool-042", search.text.toString())
                assertEquals(View.VISIBLE, empty.visibility)
                search.text.clear()
                assertEquals(View.GONE, empty.visibility)
            }
        }
    }
}
