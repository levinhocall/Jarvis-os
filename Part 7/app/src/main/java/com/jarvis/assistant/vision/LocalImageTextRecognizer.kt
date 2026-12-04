package com.jarvis.assistant.vision

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Bundled local OCR for an explicitly selected image; output is not stored or sent to a provider. */
internal object LocalImageTextRecognizer {
    enum class Script { LATIN, DEVANAGARI }

    private const val MAX_TEXT_LENGTH = 8_000
    private val running = AtomicBoolean(false)

    /**
     * Owns [bitmap] and frees it when the native task finishes. Cancelling discards the result,
     * not the memory still in use by ML Kit. No repeated frame processing or network fallback.
     */
    suspend fun readOwnedBitmap(
        bitmap: Bitmap,
        script: Script = Script.LATIN,
    ): String = suspendCancellableCoroutine { continuation ->
        if (!running.compareAndSet(false, true)) {
            bitmap.recycle()
            continuation.resumeWithException(IllegalStateException("Previous image read is still releasing resources"))
            return@suspendCancellableCoroutine
        }
        val recognizer = try {
            when (script) {
                Script.LATIN -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                Script.DEVANAGARI -> TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
            }
        } catch (error: Exception) {
            bitmap.recycle()
            running.set(false)
            continuation.resumeWithException(error)
            return@suspendCancellableCoroutine
        }
        try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { task ->
                try {
                    if (continuation.isActive) {
                        if (task.isSuccessful) continuation.resume(task.result.text.trim().take(MAX_TEXT_LENGTH))
                        else continuation.resumeWithException(task.exception ?: IllegalStateException("Image text unavailable"))
                    }
                } finally {
                    release(recognizer, bitmap)
                }
            }
        } catch (error: Exception) {
            release(recognizer, bitmap)
            if (continuation.isActive) continuation.resumeWithException(error)
        }
    }

    private fun release(recognizer: com.google.mlkit.vision.text.TextRecognizer, bitmap: Bitmap) {
        try {
            recognizer.close()
        } finally {
            bitmap.recycle()
            running.set(false)
        }
    }
}
