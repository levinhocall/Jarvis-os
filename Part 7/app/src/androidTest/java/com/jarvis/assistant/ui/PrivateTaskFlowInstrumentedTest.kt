package com.jarvis.assistant.ui

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.core.content.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.button.MaterialButton
import com.jarvis.assistant.R
import com.jarvis.assistant.data.tasks.PrivateTaskClient
import com.jarvis.assistant.ui.directives.PrivateTasksActivity
import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrivateTaskFlowInstrumentedTest {
    @Test fun submitsAndDisplaysRealPrivateWorkerResult() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Requires the disposable HTTPS fixture", args.getString("jarvisPrivateFixture") == "true")
        val host = checkNotNull(args.getString("jarvisPrivateOrigin"))
        require(Regex("https://127\\.0\\.0\\.1:[0-9]{1,5}").matches(host))
        val token = checkNotNull(args.getString("jarvisPrivateToken"))
        val certificate = Base64.decode(checkNotNull(args.getString("jarvisPrivateCertificate")), Base64.DEFAULT)
        val transport = fixtureTransport(certificate)
        val calls = AtomicInteger()
        val countedTransport = object : Call.Factory {
            override fun newCall(request: Request): Call {
                calls.incrementAndGet()
                return transport.newCall(request)
            }
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferenceName = "private_task_diagnostic_instrumentation"
        val preferences = context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
        preferences.edit { clear() }
        try {
            ActivityScenario.launch(PrivateTasksActivity::class.java).use { scenario ->
                scenario.onActivity { screen ->
                    screen.fixtureState = preferences
                    screen.clientFactory = { origin -> PrivateTaskClient(origin, countedTransport) }
                    val root = screen.window.decorView
                    edit(root, screen.getString(R.string.private_tasks_origin)).setText(host)
                    edit(root, screen.getString(R.string.private_tasks_token)).setText("_$token")
                    click(root, screen.getString(R.string.private_storage_check))
                }
                assertTrue("The screen did not report the rejected token", eventually(scenario) { screen, root ->
                    contains(root, screen.getString(R.string.private_tasks_owner_token_rejected))
                })
                assertTrue("The read-only failure changed the saved task state", preferences.all.isEmpty())
                scenario.onActivity { screen ->
                    val root = screen.window.decorView
                    edit(root, screen.getString(R.string.private_tasks_token)).setText(token)
                    click(root, screen.getString(R.string.private_storage_check))
                }
                assertTrue("The authenticated database check never became readable", eventually(scenario) { screen, root ->
                    contains(root, screen.getString(R.string.private_storage_readable))
                })
                scenario.onActivity { screen ->
                    click(screen.window.decorView, screen.getString(R.string.private_tasks_submit))
                }
                assertTrue("No acknowledged task ID appeared in the screen", eventually(scenario) { screen, root ->
                    edit(root, screen.getString(R.string.private_tasks_id)).text.matches(Regex("[0-9a-f]{32}")) &&
                        button(root, screen.getString(R.string.private_tasks_check)).isEnabled
                })
                assertTrue("The task never displayed the worker's database result", eventually(scenario) { screen, root ->
                    if (contains(root, screen.getString(R.string.private_tasks_database_readable))) return@eventually true
                    val refresh = button(root, screen.getString(R.string.private_tasks_check))
                    if (refresh.isEnabled) refresh.performClick()
                    false
                })
                assertTrue("The acknowledged task ID was not saved",
                    preferences.getString("task_id", null)?.matches(Regex("[0-9a-f]{32}")) == true)
                assertTrue("The acknowledged request left a recovery key", !preferences.contains("pending_key"))
                assertTrue("The owner token was saved", preferences.all.values.none { it == token || it == "_$token" })
                val savedState = preferences.all
                val beforeWrongOrigin = calls.get()
                scenario.onActivity { screen ->
                    val root = screen.window.decorView
                    val otherPort = if (host.endsWith(":1")) 2 else 1
                    edit(root, screen.getString(R.string.private_tasks_origin)).setText("https://127.0.0.1:$otherPort")
                    for (action in listOf(R.string.private_tasks_check, R.string.private_tasks_cancel)) {
                        click(root, screen.getString(action))
                        assertTrue(contains(root, screen.getString(R.string.private_tasks_saved_task_other_origin)))
                    }
                }
                assertEquals("A saved task request crossed to another origin", beforeWrongOrigin, calls.get())
                assertEquals("Blocked requests changed the saved task", savedState, preferences.all)
            }
        } finally {
            context.deleteSharedPreferences(preferenceName)
        }
    }

    private fun fixtureTransport(der: ByteArray): OkHttpClient {
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(der))
        val trust = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("jarvis-loopback", certificate)
        }
        val manager = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(trust)
        }.trustManagers.filterIsInstance<X509TrustManager>().single()
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(manager), null) }
        return OkHttpClient.Builder()
            .sslSocketFactory(ssl.socketFactory, manager)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
    }

    private fun eventually(
        scenario: ActivityScenario<PrivateTasksActivity>,
        check: (PrivateTasksActivity, View) -> Boolean,
    ): Boolean {
        val deadline = SystemClock.elapsedRealtime() + 12_000
        do {
            var ready = false
            scenario.onActivity { screen -> ready = check(screen, screen.window.decorView) }
            if (ready) return true
            SystemClock.sleep(200)
        } while (SystemClock.elapsedRealtime() < deadline)
        return false
    }

    private fun views(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) for (index in 0 until root.childCount) yieldAll(views(root.getChildAt(index)))
    }

    private fun edit(root: View, hint: String) =
        views(root).filterIsInstance<EditText>().single { it.hint?.toString() == hint }

    private fun button(root: View, text: String) =
        views(root).filterIsInstance<MaterialButton>().single { it.text.toString() == text }

    private fun click(root: View, text: String) {
        val target = button(root, text)
        assertTrue(target.isShown && target.isEnabled)
        assertTrue(target.performClick())
    }

    private fun contains(root: View, text: String) =
        views(root).filterIsInstance<TextView>().any { it.text.toString() == text && it.isShown }
}
