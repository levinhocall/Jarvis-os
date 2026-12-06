package com.jarvis.assistant.ui

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.NotificationManagerCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.data.model.ChatTurn
import com.jarvis.assistant.ui.chat.ChatAdapter
import com.jarvis.assistant.ui.chat.ChatHistoryBottomSheet
import com.jarvis.assistant.ui.directives.VoiceModeActivity
import com.jarvis.assistant.ui.documents.DocumentStudioActivity
import com.jarvis.assistant.ui.home.FeatureHubActivity
import com.jarvis.assistant.ui.home.MainActivity
import com.jarvis.assistant.ui.memory.MemoryActivity
import com.jarvis.assistant.ui.notification.NotificationHistoryActivity
import com.jarvis.assistant.ui.permission.PermissionActivity
import com.jarvis.assistant.ui.settings.ApiConnectionActivity
import com.jarvis.assistant.ui.settings.HandsFreeActivity
import com.jarvis.assistant.ui.settings.PersonaActivity
import com.jarvis.assistant.ui.settings.PrivacyShieldActivity
import com.jarvis.assistant.ui.settings.SettingsFragment
import com.jarvis.assistant.ui.settings.SetupGuideBottomSheet
import com.jarvis.assistant.ui.voice.VoiceEnrollmentActivity
import com.jarvis.assistant.util.ThemeManager
import android.provider.MediaStore
import java.io.OutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real app frames for design review; not visual assertions or a replacement for the runtime suite.
 * Run only on a fresh, disposable emulator, never a device with a person's app data.
 */
@RunWith(AndroidJUnit4::class)
class PhaseTwoEvidenceInstrumentedTest {
    @Test fun captureExistingEntryScreens() {
        val options = InstrumentationRegistry.getArguments()
        val wide = options.getString("phase2WideEvidence") == "true"
        assumeTrue(wide || options.getString("phase2Evidence") == "true")
        assertTrue("Capture is restricted to Android Emulator",
            Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = (context.applicationContext as JarvisApp).preferences
        assertTrue("Use a fresh emulator without a voice provider key",
            prefs.apiKey.isBlank() && prefs.getNextActiveKey("gemini").isNullOrBlank())
        assertFalse("Do not capture an active voice session", JarvisConversationService.isSessionOn.value)
        assertFalse("Do not capture an active standby microphone", JarvisConversationService.isStandby.value)

        assumeTrue(Build.VERSION.SDK_INT >= 29)
        // Gradle can uninstall the tested APK after instrumentation. The disposable
        // runner pulls only these opt-in synthetic test frames from Downloads.
        fun publish(name: String, mime: String, write: (OutputStream) -> Unit) {
            val resolver = context.contentResolver
            val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/JarvisPhase2Evidence")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }))
            try {
                checkNotNull(resolver.openOutputStream(uri)).use(write)
                check(resolver.update(uri, ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }, null, null) == 1)
            } catch (failure: Throwable) {
                resolver.delete(uri, null, null)
                throw failure
            }
        }
        fun frame(name: String, settleMillis: Long = 750) {
            instrumentation.waitForIdleSync()
            SystemClock.sleep(settleMillis)
            assertFalse("Unexpected active voice while capturing $name", JarvisConversationService.isSessionOn.value)
            assertFalse("Unexpected standby microphone while capturing $name", JarvisConversationService.isStandby.value)
            val automation = instrumentation.uiAutomation
            fun activePackage() = automation.rootInActiveWindow?.packageName?.toString()
            repeat(10) { if (activePackage() != context.packageName) SystemClock.sleep(150) }
            assertTrue("App window is not focused for $name", activePackage() == context.packageName)
            val bitmap = checkNotNull(automation.takeScreenshot()) {
                "Emulator screenshot unavailable for $name"
            }
            try {
                publish("$name.png", "image/png") { stream ->
                    assertTrue("PNG encoding failed for $name", bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
                }
            } finally {
                bitmap.recycle()
            }
        }

        if (!wide) {
            assertFalse("Evidence requires a fresh emulator without microphone access",
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            ActivityScenario.launch(VoiceEnrollmentActivity::class.java).use { enrollment ->
                enrollment.onActivity {
                    assertTrue("Enrollment header is missing",
                        it.findViewById<TextView>(R.id.tvHeaderTitle).text.toString() == "Voice enrollment")
                    assertTrue("No-profile and denied states must be visible before recording",
                        it.findViewById<TextView>(R.id.tvEnrollmentStatus).text.toString() == "No voice profile" &&
                        it.findViewById<TextView>(R.id.btnRecordSample).text.toString() == "Allow microphone access")
                }
                frame("voice-enrollment-denied")
            }
        }

        val permissions = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        // Grant only on the disposable emulator to keep OS permission dialogs out of the frames.
        // No UI action enabling the microphone is invoked, and voice has no provider credentials.
        for (permission in permissions) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, permission)
        }

        if (wide) {
            fun Activity.checkVisible(vararg controls: Int) {
                assertTrue("Not a wide window in dp: ${resources.configuration.screenWidthDp}",
                    resources.configuration.screenWidthDp >= 800)
                controls.forEach { id ->
                    val child = checkNotNull(findViewById<View>(id))
                    val bounds = Rect()
                    assertTrue("Clipped wide control: ${resources.getResourceEntryName(id)}",
                        child.isShown && child.getGlobalVisibleRect(bounds) &&
                            bounds.width() >= child.width - 1 && bounds.height() >= child.height - 1)
                }
            }
            fun Activity.checkReadingWidth(id: Int, maxWidthResource: Int) {
                val child = checkNotNull(findViewById<View>(id))
                val maxWidth = resources.getDimensionPixelSize(maxWidthResource)
                val position = IntArray(2)
                child.getLocationOnScreen(position)
                val decorPosition = IntArray(2)
                window.decorView.getLocationOnScreen(decorPosition)
                val windowCenter = decorPosition[0] + window.decorView.width / 2f
                val childCenter = position[0] + child.width / 2f
                assertTrue("Reading column stretches across the wide display", child.width in 1..(maxWidth + 1))
                assertTrue("Reading column is not centered", kotlin.math.abs(childCenter - windowCenter) <= 2)
            }
            fun launch(activity: Class<out Activity>) = Intent(context, activity)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            ActivityScenario.launch<MainActivity>(launch(MainActivity::class.java)).use { app ->
                frame("home-wide")
                app.onActivity {
                    it.checkVisible(R.id.btnTopChat, R.id.btnBarKeyboard, R.id.btnBarVoice)
                    it.checkReadingWidth(R.id.orbContainer, R.dimen.jarvis_home_orb_max_width)
                    it.checkReadingWidth(R.id.layoutHomeActionBar, R.dimen.jarvis_reading_column_max_width)
                    val orb = checkNotNull(it.findViewById<View>(R.id.orbContainer))
                    val greeting = checkNotNull(it.findViewById<View>(R.id.phase2HomeGreeting))
                    val dock = checkNotNull(it.findViewById<View>(R.id.layoutHomeActionBar))
                    val density = it.resources.displayMetrics.density
                    assertTrue("Wide orb should use the bounded stage",
                        kotlin.math.abs(orb.height - (320 * density).toInt()) <= 1)
                    assertTrue("Wide greeting should sit close below the orb",
                        greeting.top - orb.bottom in 0..(24 * density).toInt())
                    assertTrue("Wide dock must stay below the greeting", dock.top >= greeting.bottom)
                }
                app.onActivity { it.selectTab(MainActivity.TAB_CHAT) }
                frame("chat-wide")
                app.onActivity {
                    it.checkVisible(R.id.etMessageInput, R.id.btnSendMessage)
                    it.checkReadingWidth(R.id.cardInputContainer, R.dimen.jarvis_reading_column_max_width)
                }
            }
            ActivityScenario.launch<FeatureHubActivity>(launch(FeatureHubActivity::class.java)).use { tools ->
                frame("tools-wide")
                tools.onActivity {
                    it.checkVisible(R.id.workspaceSearch)
                    val search = it.findViewById<View>(R.id.workspaceSearch)
                    val widthDp = search.width / it.resources.displayMetrics.density
                    assertTrue("Tools search should not span the full wide window", widthDp in 460f..680f)
                }
            }
            return
        }

        val appLaunchMeasurements = mutableListOf<Pair<String, Long>>()
        val appLaunchFrameRows = mutableListOf<String>()

        fun captureHomeAndChat(themeSuffix: String, default: Boolean = false) {
            val launch = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            val started = SystemClock.elapsedRealtime()
            ActivityScenario.launch<MainActivity>(launch).use { app ->
                appLaunchMeasurements += themeSuffix.ifBlank { "default" } to (SystemClock.elapsedRealtime() - started)
                val suffix = if (themeSuffix.isBlank()) "" else "-$themeSuffix"
                collectWindowFrames(appLaunchFrameRows, "main-${themeSuffix.ifBlank { "default" }}", app) {
                    frame("home$suffix", settleMillis = 2_500)
                    app.onActivity {
                        val status = checkNotNull(it.findViewById<TextView>(R.id.tvListeningStatus))
                        assertTrue("Fresh Home must explicitly describe inactive voice",
                            status.isShown && status.text.toString() == it.getString(R.string.phase2_home_voice_off))
                        it.selectTab(MainActivity.TAB_CHAT)
                    }
                    frame("chat$suffix")
                    if (default) {
                        app.onActivity { activity ->
                            val manager = activity.supportFragmentManager
                            assertTrue("Chat history button did not open its sheet",
                                activity.findViewById<View>(R.id.btnChatMenu).performClick())
                            manager.executePendingTransactions()
                            assertTrue("Search field missing from Chat history",
                                manager.findFragmentByTag(ChatHistoryBottomSheet.TAG)
                                    ?.view?.findViewById<EditText>(R.id.chatHistorySearch) != null)
                        }
                        frame("chat-history")
                        val repository = JarvisApp.instance.conversationRepository
                        val previousSessionId = repository.currentSessionId.value
                        val sampleSession = runBlocking {
                            withTimeout(5_000) { repository.createNewSession("Disposable UI test") }
                        }
                        try {
                            runBlocking {
                                withTimeout(5_000) {
                                    repository.mergeHistoricalTurns(sampleSession.id, listOf(
                                        ChatTurn(userTranscript = "Plan a weekend",
                                            jarvisResponse = "Try a museum visit.", timestamp = 1_700_000_000_000),
                                        ChatTurn(userTranscript = "What should I pack?",
                                            jarvisResponse = "Bring a water bottle.", timestamp = 1_700_000_001_000),
                                    ))
                                }
                            }
                            fun checkSearch(query: String, snippets: Set<String>, empty: Boolean = false) {
                                fun historyView(activity: MainActivity) = checkNotNull(
                                    activity.supportFragmentManager
                                        .findFragmentByTag(ChatHistoryBottomSheet.TAG)?.view
                                )
                                app.onActivity { activity ->
                                    historyView(activity).findViewById<EditText>(R.id.chatHistorySearch).setText(query)
                                }
                                val deadline = SystemClock.elapsedRealtime() + 5_000
                                var matched = false
                                do {
                                    app.onActivity { activity ->
                                        val root = historyView(activity)
                                        val list = root.findViewById<RecyclerView>(R.id.rvChatHistory)
                                        val texts = (list.adapter as ChatAdapter).currentList
                                            .map { it.jarvisResponse }.toSet()
                                        val message = root.findViewById<TextView>(R.id.tvEmptyHistory)
                                        matched = texts == snippets && if (empty) {
                                            message.isShown && message.text.toString() ==
                                                activity.getString(R.string.phase2_chat_history_no_matches)
                                        } else {
                                            list.isShown && !message.isShown
                                        }
                                    }
                                    if (!matched) SystemClock.sleep(75)
                                } while (!matched && SystemClock.elapsedRealtime() < deadline)
                                assertTrue("History search did not produce the expected UI for: $query", matched)
                            }
                            checkSearch("", setOf("Try a museum visit.", "Bring a water bottle."))
                            checkSearch("MUSEUM", setOf("Try a museum visit."))
                            frame("chat-history-results")
                            checkSearch("missing sample", emptySet(), empty = true)
                            checkSearch("", setOf("Try a museum visit.", "Bring a water bottle."))
                        } finally {
                            runBlocking {
                                withTimeout(5_000) {
                                    repository.deleteSession(sampleSession.id)
                                    if (previousSessionId != null) repository.selectSession(previousSessionId)
                                    else repository.restoreMostRecentActiveSession()
                                }
                            }
                        }
                        app.onActivity { activity ->
                            val manager = activity.supportFragmentManager
                            (manager.findFragmentByTag(ChatHistoryBottomSheet.TAG) as? ChatHistoryBottomSheet)?.dismiss()
                            manager.executePendingTransactions()
                            activity.selectTab(MainActivity.TAB_CODING)
                        }
                        frame("coding")
                        app.onActivity { it.selectTab(MainActivity.TAB_CONTROLS) }
                        frame("controls")
                        app.onActivity { it.selectTab(MainActivity.TAB_SETTINGS) }
                        frame("settings")
                        var openedGuide = false
                        app.onActivity { activity ->
                            val entry = activity.findViewById<View>(R.id.btnSetupGuide)
                            if (entry != null) {
                                assertTrue("Setup guide could not be opened", entry.performClick())
                                val manager = activity.supportFragmentManager.fragments
                                    .filterIsInstance<SettingsFragment>().single().childFragmentManager
                                val guide = manager.findFragmentByTag(SetupGuideBottomSheet.TAG)
                                assertTrue("Setup guide is not rendered", guide?.view?.findViewById<View>(R.id.setupTitle) != null)
                                openedGuide = true
                            }
                        }
                        if (openedGuide) frame("setup")
                    }
                }
            }
        }

        fun captureIdleVoice(themeSuffix: String) {
            val voice = Intent(context, VoiceModeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            val suffix = if (themeSuffix.isBlank()) "" else "-$themeSuffix"
            // The evidence run has no provider key and never taps Start.
            ActivityScenario.launch<VoiceModeActivity>(voice).use {
                collectWindowFrames(appLaunchFrameRows, "voice-idle$suffix", it) { frame("voice$suffix") }
            }
        }

        val previousTheme = prefs.appTheme
        val previousNightMode = AppCompatDelegate.getDefaultNightMode()
        captureHomeAndChat("", default = true)
        captureIdleVoice("")
        try {
            for (theme in listOf("light", "amoled")) {
                instrumentation.runOnMainSync {
                    prefs.appTheme = theme
                    ThemeManager.applyNightPreference(theme)
                }
                captureHomeAndChat(theme)
                captureIdleVoice(theme)
            }
        } finally {
            instrumentation.runOnMainSync {
                prefs.appTheme = previousTheme
                AppCompatDelegate.setDefaultNightMode(previousNightMode)
            }
        }
        val observations = buildString {
            appendLine("Android SDK: ${Build.VERSION.SDK_INT}; emulator hardware: ${Build.HARDWARE}")
            appendLine("Font scale: ${context.resources.configuration.fontScale}; default emulator viewport")
            appendLine("Wall-clock duration of ActivityScenario.launch(MainActivity), milliseconds")
            appendLine("Disposable emulator, one observation per theme; includes instrumentation/activity lifecycle overhead.")
            appendLine("Process is already instrumented; these are not cold startup, FPS, jank or device benchmarks.")
            appLaunchMeasurements.forEach { (theme, millis) -> appendLine("$theme=$millis") }
        }
        publish("emulator-launch-observations.txt", "text/plain") { it.write(observations.toByteArray(Charsets.UTF_8)) }

        val memory = Intent(context, MemoryActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ActivityScenario.launch<MemoryActivity>(memory).use {
            collectWindowFrames(appLaunchFrameRows, "memory", it) { frame("memory") }
        }
        val permissionsScreen = Intent(context, PermissionActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ActivityScenario.launch<PermissionActivity>(permissionsScreen).use {
            collectWindowFrames(appLaunchFrameRows, "permissions", it) { frame("permissions") }
        }
        // Opening these activities is observation only; it does not request permissions,
        // change Hands Free settings, or open links from the Privacy screen.
        val handsFree = Intent(context, HandsFreeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ActivityScenario.launch<HandsFreeActivity>(handsFree).use {
            collectWindowFrames(appLaunchFrameRows, "hands-free", it) { frame("hands-free") }
        }
        val privacy = Intent(context, PrivacyShieldActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ActivityScenario.launch<PrivacyShieldActivity>(privacy).use {
            collectWindowFrames(appLaunchFrameRows, "privacy-shield", it) { frame("privacy-shield") }
        }
        val tools = Intent(context, FeatureHubActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ActivityScenario.launch<FeatureHubActivity>(tools).use { workspace ->
            frame("tools")
            workspace.onActivity { it.findViewById<EditText>(R.id.workspaceSearch).setText("no-matching-tool-042") }
            frame("tools-no-results")
        }
        val profile = Intent(context, PersonaActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ActivityScenario.launch<PersonaActivity>(profile).use { frame("personalization") }
        assertTrue("Use a fresh emulator without a provider gateway", prefs.customEndpoint.isBlank())
        val provider = Intent(context, ApiConnectionActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ActivityScenario.launch<ApiConnectionActivity>(provider).use { app ->
            app.onActivity {
                val key = it.findViewById<EditText>(R.id.etApiKey)
                assertTrue("Evidence must not contain a key", key.text.isNullOrBlank())
                assertTrue("Empty provider screen must not claim readiness",
                    it.findViewById<TextView>(R.id.tvLiveStatus).text == it.getString(R.string.phase2_provider_no_key) ||
                        it.findViewById<TextView>(R.id.tvLiveStatus).text == it.getString(R.string.phase2_provider_secure_unavailable))
            }
            frame("ai-providers")
        }
        assertFalse("Evidence must never read user notifications",
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context))
        ActivityScenario.launch(NotificationHistoryActivity::class.java).use { history ->
            history.onActivity {
                assertTrue("Notification listener denial must be explicit",
                    it.findViewById<TextView>(R.id.notificationHistoryTitle).text.toString() == "Notification history" &&
                    it.findViewById<TextView>(R.id.notificationHistoryAccessStatus).text.toString() == "Notification access is off")
                assertFalse("Notification history must remain opted out",
                    it.findViewById<CompoundButton>(R.id.notificationHistorySaveSwitch).isChecked)
            }
            frame("notification-history-denied")
        }
        // Document Studio is deliberately protected by FLAG_SECURE. Verify real widget
        // state without capturing a protected window or loading a personal document.
        ActivityScenario.launch(DocumentStudioActivity::class.java).use { studio ->
            studio.onActivity {
                assertTrue("Document privacy protection must not be disabled for evidence",
                    it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                assertTrue("Studio should open to a new empty document",
                    it.findViewById<TextView>(R.id.documentStudioTitle).text.toString() == "Document Studio" &&
                    it.findViewById<EditText>(R.id.documentTitleInput).text.isNullOrBlank() &&
                    it.findViewById<EditText>(R.id.documentBodyInput).text.isNullOrBlank())
                val export = it.findViewById<View>(R.id.documentExport)
                assertFalse("Empty document must not be exportable", export.isEnabled)
                it.findViewById<EditText>(R.id.documentTitleInput).setText("Disposable test draft")
                assertFalse("Title-only document must not be exportable", export.isEnabled)
                it.findViewById<EditText>(R.id.documentBodyInput).setText("Local sample for UI verification.")
                assertTrue("Complete draft should enable PDF export", export.isEnabled)
            }
            studio.recreate()
            studio.onActivity {
                assertTrue("Complete draft did not survive Activity recreation",
                    it.findViewById<EditText>(R.id.documentTitleInput).text.toString() == "Disposable test draft" &&
                    it.findViewById<EditText>(R.id.documentBodyInput).text.toString() == "Local sample for UI verification." &&
                    it.findViewById<View>(R.id.documentExport).isEnabled)
                it.findViewById<EditText>(R.id.documentTitleInput).text.clear()
                it.findViewById<EditText>(R.id.documentBodyInput).text.clear()
                assertFalse("Cleared document must not be exportable", it.findViewById<View>(R.id.documentExport).isEnabled)
            }
        }
        val windowReport = buildString {
            appendLine("Android SDK: ${Build.VERSION.SDK_INT}; emulator hardware: ${Build.HARDWARE}")
            appendLine("Source: read-only Android FrameMetrics callbacks; no content, traces, or identifiers.")
            appendLine("Disposable instrumented emulator; one sample per window or theme, listener attached after launch/resume.")
            appendLine("Warm-process visual evidence workload includes navigation, idling, screenshot capture and PNG encoding.")
            appendLine("Main default covers Home, Chat, Coding, Controls and Settings; alternate themes cover Home and Chat.")
            appendLine("Only observed Activity windows, not the modal Setup Guide window, compositor output, or whole process.")
            appendLine("Dropped callbacks are lost reports, not dropped display frames; do not infer FPS from these numbers.")
            appendLine("Zero observations or unavailable platform deadlines are not a pass and do not establish performance.")
            appendLine("A deadline miss means observed TOTAL_DURATION >= DEADLINE; both are platform frame metrics.")
            appendLine("Not a cold-start, physical-device, power, or 60 FPS sign-off.")
            appLaunchFrameRows.forEach { appendLine(it) }
        }
        publish("emulator-window-frame-metrics.txt", "text/plain") {
            it.write(windowReport.toByteArray(Charsets.UTF_8))
        }
    }

    private fun <T : Activity> collectWindowFrames(
        reportRows: MutableList<String>,
        label: String,
        scenario: ActivityScenario<T>,
        actions: () -> Unit,
    ) {
        val callbackThread = HandlerThread("phase2-frame-evidence").apply { start() }
        val handler = Handler(callbackThread.looper)
        val lock = Any()
        var droppedReports = 0L
        var invalidReports = 0
        var deadlineSamples = 0
        var deadlineMisses = 0
        val durationsNanos = ArrayList<Long>()
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, dropped ->
            synchronized(lock) {
                droppedReports += dropped
                val duration = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
                if (duration <= 0) {
                    invalidReports++
                } else {
                    durationsNanos.add(duration)
                    if (Build.VERSION.SDK_INT >= 31) {
                        val deadline = metrics.getMetric(FrameMetrics.DEADLINE)
                        if (deadline > 0) {
                            deadlineSamples++
                            if (duration >= deadline) deadlineMisses++
                        }
                    }
                }
            }
        }
        var observedWindow: Window? = null
        try {
            scenario.onActivity { activity ->
                activity.window.addOnFrameMetricsAvailableListener(listener, handler)
                observedWindow = activity.window
            }
            actions()
        } finally {
            try {
                observedWindow?.let { window ->
                    InstrumentationRegistry.getInstrumentation().runOnMainSync {
                        window.removeOnFrameMetricsAvailableListener(listener)
                    }
                }
                val drained = CountDownLatch(1)
                val drainedInTime = handler.post { drained.countDown() } && drained.await(2, TimeUnit.SECONDS)
                synchronized(lock) {
                    val valid = durationsNanos.size
                    val avgMs = if (valid == 0) "n/a" else String.format(
                        Locale.ROOT, "%.2f", durationsNanos.average() / 1_000_000.0,
                    )
                    val maxMs = if (valid == 0) "n/a" else String.format(
                        Locale.ROOT, "%.2f", checkNotNull(durationsNanos.maxOrNull()) / 1_000_000.0,
                    )
                    reportRows.add(
                        "$label frames=$valid invalid=$invalidReports lost_callbacks=$droppedReports " +
                            "mean_total_ms=$avgMs max_total_ms=$maxMs " +
                            "deadline_samples=$deadlineSamples deadline_misses=$deadlineMisses drained=$drainedInTime",
                    )
                }
            } finally {
                callbackThread.quitSafely()
            }
        }
    }
}
