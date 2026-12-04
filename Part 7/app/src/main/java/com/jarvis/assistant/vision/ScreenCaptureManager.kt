package com.jarvis.assistant.vision

import android.annotation.SuppressLint
import android.app.Application
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import androidx.core.content.ContextCompat
import com.jarvis.assistant.automation.accessibility.FinancialScreenPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import java.nio.ByteBuffer

/**
 * Manages background screen capture via Android's MediaProjection API.
 * Streams real-time downscaled JPEG frames to Gemini Live WebSocket
 * and supports on-demand high-resolution screen verification snapshots.
 */
class ScreenCaptureManager private constructor() {

    companion object {
        private const val TAG = "ScreenCaptureManager"

        @Volatile
        private var instance: ScreenCaptureManager? = null

        fun getInstance(): ScreenCaptureManager {
            return instance ?: synchronized(this) {
                instance ?: ScreenCaptureManager().also { instance = it }
            }
        }
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null

    private var projectionCallback: MediaProjection.Callback? = null
    private var screenStateApplication: WeakReference<Application>? = null
    private var screenOffReceiver: BroadcastReceiver? = null
    private var capturePower: PowerManager? = null
    private var captureKeyguard: KeyguardManager? = null

    private fun isDisplayUsable(): Boolean =
        capturePower?.isInteractive == true && captureKeyguard?.isKeyguardLocked == false

    private val _isSharing = MutableStateFlow(false)
    val isSharing: StateFlow<Boolean> = _isSharing.asStateFlow()
    private val _hasReceivedFrame = MutableStateFlow(false)
    val hasReceivedFrame: StateFlow<Boolean> = _hasReceivedFrame.asStateFlow()

    private var onFrameCallback: ((ByteArray) -> Unit)? = null
    var onStoppedListener: (() -> Unit)? = null
    private var lastFrameTime = 0L
    private var lastBitmapTime = 0L
    @Volatile
    private var minFrameIntervalMs = 1000L // 1 FPS keeps shared-screen context fresh while remaining lightweight

    private var latestBitmap: Bitmap? = null
    private val sessions = ScreenCaptureSessions()

    fun isScreenShareActive(): Boolean = _isSharing.value

    @Synchronized
    fun hasRecentFrame(maxAgeMs: Long = 2_000L): Boolean =
        _isSharing.value && _hasReceivedFrame.value && isDisplayUsable() && !FinancialScreenPolicy.projectionBlocked &&
            lastBitmapTime > 0L && SystemClock.elapsedRealtime() - lastBitmapTime in 0L..maxAgeMs

    @Synchronized
    fun activeSessionId(): Long? = sessions.current.takeIf { _isSharing.value }

    /** A first-frame watchdog can stop only the specific session that it started. */
    @Synchronized
    fun stopIfNoFrame(sessionId: Long): Boolean {
        if (!sessions.matches(sessionId) || _hasReceivedFrame.value) return false
        stopCapture()
        return true
    }

    @SuppressLint("WrongConstant")
    @Synchronized
    fun startCapture(
        application: Application,
        projection: MediaProjection,
        metrics: DisplayMetrics,
        frameListener: ((ByteArray) -> Unit)? = null
    ): Boolean {
        if (FinancialScreenPolicy.projectionBlocked) {
            runCatching { projection.stop() }
            return false
        }
        if (_isSharing.value) {
            Log.w(TAG, "Screen capture is already active")
            if (projection !== mediaProjection) runCatching { projection.stop() }
            return false
        }

        val power = application.getSystemService(PowerManager::class.java)
        val keyguard = application.getSystemService(KeyguardManager::class.java)
        if (power?.isInteractive != true || keyguard?.isKeyguardLocked != false) {
            runCatching { projection.stop() }
            return false
        }
        val sessionId = sessions.begin()
        capturePower = power
        captureKeyguard = keyguard
        this.mediaProjection = projection
        this.onFrameCallback = frameListener
        lastFrameTime = 0L
        lastBitmapTime = 0L
        _hasReceivedFrame.value = false

        val originalWidth = metrics.widthPixels
        val originalHeight = metrics.heightPixels
        val density = metrics.densityDpi

        // Target 768px max dimension (Google's official specification for Gemini Multimodal Live API)
        val maxDimension = 768f
        val scale = (maxDimension / maxOf(originalWidth, originalHeight)).coerceAtMost(1.0f)
        val captureWidth = (originalWidth * scale).toInt() and 1.inv() // must be even
        val captureHeight = (originalHeight * scale).toInt() and 1.inv()

        Log.i(TAG, "Starting screen capture: ${captureWidth}x${captureHeight} (orig: ${originalWidth}x${originalHeight}) at density $density")

        // Mandatory on Android 14+ (API 34/35): Must register callback before createVirtualDisplay
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                stopSessionFromSystemEvent(sessionId)
            }
        }
        val screenOff = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_OFF) stopSessionFromSystemEvent(sessionId)
            }
        }
        this.projectionCallback = callback
        return try {
            // Android versions and devices differ on when they revoke projection themselves.
            // This app independently stops for screen off and never resumes without consent.
            ContextCompat.registerReceiver(
                application, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            screenStateApplication = WeakReference(application)
            screenOffReceiver = screenOff
            val worker = HandlerThread("JarvisScreenCaptureThread")
            backgroundThread = worker
            worker.start()
            backgroundHandler = Handler(worker.looper)
            projection.registerCallback(callback, backgroundHandler)

            imageReader = ImageReader.newInstance(
                captureWidth,
                captureHeight,
                PixelFormat.RGBA_8888,
                2
            )

            imageReader?.setOnImageAvailableListener({ reader ->
                handleImageAvailable(sessionId, reader, captureWidth, captureHeight)
            }, backgroundHandler)

            virtualDisplay = projection.createVirtualDisplay(
                "JarvisScreenMirror",
                captureWidth,
                captureHeight,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader?.surface,
                object : VirtualDisplay.Callback() {
                    override fun onPaused() {
                        Log.d(TAG, "VirtualDisplay paused")
                    }
                    override fun onResumed() {
                        Log.d(TAG, "VirtualDisplay resumed")
                    }
                    override fun onStopped() {
                        Log.d(TAG, "VirtualDisplay stopped")
                    }
                },
                backgroundHandler
            ) ?: throw IllegalStateException("Android did not create a screen capture display")

            check(isDisplayUsable()) { "The display became unavailable before capture started" }
            _hasReceivedFrame.value = false
            _isSharing.value = true
            Log.i(TAG, "Screen capture display started; waiting for first frame")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Could not start screen capture: ${e.message}", e)
            stopCapture()
            false
        }
    }

    @Synchronized
    private fun stopSessionFromSystemEvent(sessionId: Long) {
        if (!sessions.matches(sessionId)) return
        stopCapture()
        onStoppedListener?.invoke()
    }

    @Synchronized
    private fun handleImageAvailable(sessionId: Long, reader: ImageReader, width: Int, height: Int) {
        // Stop/close cannot race an in-flight buffer read, and queued callbacks from old
        // sessions return before touching a closed ImageReader.
        if (!sessions.matches(sessionId) || reader !== imageReader || !_isSharing.value) return
        val now = SystemClock.elapsedRealtime()
        var image: Image? = null
        var unpublishedBitmap: Bitmap? = null
        try {
            image = reader.acquireLatestImage() ?: return
            // Still drain the reader when a frame is too early.
            if (FinancialScreenPolicy.projectionBlocked ||
                (now - lastBitmapTime < 500L && latestBitmap != null) || !isDisplayUsable()
            ) return
            val planes = image.planes
            if (planes.isEmpty()) return

            val buffer: ByteBuffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - pixelStride * width

            val cleanBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            unpublishedBitmap = cleanBitmap
            val rowBytes = width * pixelStride

            if (rowPadding == 0 && buffer.remaining() >= width * height * pixelStride) {
                buffer.position(0)
                cleanBitmap.copyPixelsFromBuffer(buffer)
            } else {
                val rowBuffer = ByteArray(rowBytes)
                val destBuffer = ByteBuffer.allocate(width * height * 4)
                val totalRows = minOf(height, image.height)
                for (row in 0 until totalRows) {
                    val srcPos = row * rowStride
                    if (srcPos + rowBytes <= buffer.capacity()) {
                        buffer.position(srcPos)
                        buffer.get(rowBuffer, 0, rowBytes)
                        destBuffer.put(rowBuffer, 0, rowBytes)
                    }
                }
                destBuffer.rewind()
                cleanBitmap.copyPixelsFromBuffer(destBuffer)
            }

            // Foreground policy can change independently while copying pixels.
            if (FinancialScreenPolicy.projectionBlocked || !isDisplayUsable()) return
            latestBitmap?.recycle()
            latestBitmap = cleanBitmap
            unpublishedBitmap = null
            lastBitmapTime = now
            _hasReceivedFrame.value = true

            val listener = onFrameCallback
            if (listener != null && now - lastFrameTime >= minFrameIntervalMs) {
                lastFrameTime = now
                val jpegBytes = compressBitmapToJpeg(cleanBitmap, 70)
                if (!FinancialScreenPolicy.projectionBlocked && isDisplayUsable() && jpegBytes.isNotEmpty()) {
                    try {
                        listener(jpegBytes)
                    } catch (callbackError: Exception) {
                        Log.w(TAG, "Screen frame consumer rejected a frame: ${callbackError.message}")
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error acquiring image frame: ${e.message}", e)
        } finally {
            unpublishedBitmap?.recycle()
            image?.close()
        }
    }

    /**
     * Captures a single current snapshot of the screen as JPEG bytes.
     * Ideal for immediate verification after an action was executed.
     */
    @Synchronized
    fun captureSnapshotJpeg(quality: Int = 70): ByteArray? {
        if (!hasRecentFrame()) return null
        val bmp = latestBitmap ?: return null
        if (bmp.isRecycled) return null
        lastFrameTime = SystemClock.elapsedRealtime()
        return compressBitmapToJpeg(bmp, quality)
            .takeIf { it.isNotEmpty() && !FinancialScreenPolicy.projectionBlocked && isDisplayUsable() }
    }

    private fun compressBitmapToJpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
        return stream.toByteArray()
    }

    fun setStreamingInterval(intervalMs: Long) {
        this.minFrameIntervalMs = intervalMs.coerceAtLeast(300L)
    }

    @Synchronized
    fun stopCapture() {
        Log.i(TAG, "Stopping screen capture...")
        sessions.end()
        _isSharing.value = false
        _hasReceivedFrame.value = false
        onFrameCallback = null
        val receiver = screenOffReceiver
        if (receiver != null) runCatching { screenStateApplication?.get()?.unregisterReceiver(receiver) }
        screenOffReceiver = null
        screenStateApplication = null
        capturePower = null
        captureKeyguard = null

        try {
            virtualDisplay?.release()
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing virtual display: ${e.message}")
        }
        virtualDisplay = null

        try {
            imageReader?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing image reader: ${e.message}")
        }
        imageReader = null

        try {
            projectionCallback?.let { mediaProjection?.unregisterCallback(it) }
        } catch (e: Exception) {
            Log.e(TAG, "Error unregistering projection callback: ${e.message}")
        }
        projectionCallback = null

        try {
            mediaProjection?.stop()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping media projection: ${e.message}")
        }
        mediaProjection = null

        backgroundThread?.quitSafely()
        backgroundThread = null
        backgroundHandler = null

        lastBitmapTime = 0L
        latestBitmap?.recycle()
        latestBitmap = null
        Log.i(TAG, "Screen capture stopped cleanly")
    }
}
