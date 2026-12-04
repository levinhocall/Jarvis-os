package com.jarvis.assistant.vision

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.Gravity
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.jarvis.assistant.R

/** Non-exported, debug-only UI for the isolated emulator. No provider, video recording, or file writes. */
class ProjectionFixtureActivity : ComponentActivity() {
    private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            startForegroundService(Intent(this, ProjectionFixtureService::class.java).putExtra("consent", data))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            setText(R.string.synthetic_projection_fixture_label)
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(35, 60, 95))
        })
    }

    fun requestConsent() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val manager = checkNotNull(getSystemService(MediaProjectionManager::class.java))
        consent.launch(manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()))
    }
}

class ProjectionFixtureService : Service() {
    private val capture = ScreenCaptureManager.getInstance()
    private var sessionId: Long? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val data = intent?.getParcelableExtra("consent", Intent::class.java)
        if (data == null || capture.isSharing.value) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        try {
            val notifications = checkNotNull(getSystemService(NotificationManager::class.java))
            notifications.createNotificationChannel(
                NotificationChannel("projection_fixture", "Screen capture test", NotificationManager.IMPORTANCE_LOW),
            )
            val notification = Notification.Builder(this, "projection_fixture")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("Synthetic screen capture test")
                .build()
            startForeground(781, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            val manager = checkNotNull(getSystemService(MediaProjectionManager::class.java))
            val projection = manager.getMediaProjection(Activity.RESULT_OK, data)
            if (projection != null && capture.startCapture(application, projection, resources.displayMetrics)) {
                sessionId = capture.activeSessionId()
            } else {
                stopSelf(startId)
            }
        } catch (error: IllegalStateException) {
            android.util.Log.w("ProjectionFixture", "Capture could not start", error)
            stopSelf(startId)
        } catch (error: SecurityException) {
            android.util.Log.w("ProjectionFixture", "Capture was not granted", error)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (sessionId != null && sessionId == capture.activeSessionId()) capture.stopCapture()
        super.onDestroy()
    }
}
