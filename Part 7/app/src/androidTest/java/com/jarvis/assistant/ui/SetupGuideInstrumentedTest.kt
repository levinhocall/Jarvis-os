package com.jarvis.assistant.ui

import android.content.Intent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.R
import com.jarvis.assistant.audio.MicrophoneOwnership
import com.jarvis.assistant.ui.home.MainActivity
import com.jarvis.assistant.ui.settings.SettingsFragment
import com.jarvis.assistant.ui.settings.SetupGuideBottomSheet
import com.jarvis.assistant.ui.settings.ThemeSelectionBottomSheet
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SetupGuideInstrumentedTest {
    @Test fun guideIsOptionalAndAppearanceOpensExistingPickerWithoutUsingMicrophone() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
            scenario.onActivity { activity ->
                activity.selectTab(MainActivity.TAB_SETTINGS)
                val manager = activity.supportFragmentManager.fragments.filterIsInstance<SettingsFragment>()
                    .single().childFragmentManager
                assertNull(manager.findFragmentByTag(SetupGuideBottomSheet.TAG))
                val entry = activity.findViewById<View>(R.id.btnSetupGuide)
                assertTrue(entry.performClick())
                fun guide() = manager.findFragmentByTag(SetupGuideBottomSheet.TAG) as SetupGuideBottomSheet
                assertNotNull(guide().requireView().findViewById<View>(R.id.setupTitle))
                assertTrue(guide().requireView().findViewById<View>(R.id.setupDone).performClick())
                manager.executePendingTransactions()
                assertNull(manager.findFragmentByTag(SetupGuideBottomSheet.TAG))
                assertTrue(entry.performClick())
                assertTrue(guide().requireView().findViewById<View>(R.id.setupAppearance).performClick())
                manager.executePendingTransactions()
                assertNotNull(manager.findFragmentByTag(ThemeSelectionBottomSheet.TAG))
                assertNull(MicrophoneOwnership.owner.value)
            }
        }
    }
}
