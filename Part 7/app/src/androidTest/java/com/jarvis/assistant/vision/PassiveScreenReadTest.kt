package com.jarvis.assistant.vision

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jarvis.assistant.automation.grounding.GroundedElement
import com.jarvis.assistant.automation.grounding.ScreenContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PassiveScreenReadTest {
    private val target = "com.example.fixture"
    private val own = "com.jarvis.assistant"
    private fun element(text: String, visible: Boolean = true, editable: Boolean = false, pkg: String = target) =
        GroundedElement(id = "", text = text, packageName = pkg, isVisibleToUser = visible, isEditable = editable)

    @Test fun readsOnlyVisibleUniqueLabelsFromTheForegroundApp() {
        val screen = ScreenContext(foregroundPackage = target, elements = listOf(
            element("Visible label"), element("Hidden", visible = false),
            element("Typed text", editable = true), element("Another app", pkg = "com.example.other"),
            element("Visible label")
        ))
        assertEquals(PassiveScreenRead.Readable(listOf("Visible label")), PassiveScreenRead.fromScreen(screen, own))
    }

    @Test fun refusesProtectedStaleAndOwnObservations() {
        val base = ScreenContext(foregroundPackage = target, elements = listOf(element("Do not return")))
        for (denied in listOf(base.copy(isSecureWindow = true), base.copy(isInvalidated = true),
            base.copy(foregroundPackage = "com.android.systemui"), base.copy(foregroundPackage = own))) {
            assertTrue(PassiveScreenRead.fromScreen(denied, own) is PassiveScreenRead.Unavailable)
        }
    }
}
