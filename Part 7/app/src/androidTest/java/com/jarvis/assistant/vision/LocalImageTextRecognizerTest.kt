package com.jarvis.assistant.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalImageTextRecognizerTest {
    @Test fun readsRealTextFromSyntheticUserImage() = runBlocking {
        val bitmap = Bitmap.createBitmap(900, 240, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.drawText("JARVIS SCREEN TEST", 32f, 145f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 70f
        })
        val recognized = withTimeout(25_000L) { LocalImageTextRecognizer.readOwnedBitmap(bitmap) }
        assertTrue(recognized.contains("JARVIS SCREEN TEST", ignoreCase = true))
    }
}
