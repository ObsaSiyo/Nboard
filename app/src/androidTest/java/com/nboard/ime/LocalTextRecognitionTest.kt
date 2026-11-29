package com.nboard.ime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class LocalTextRecognitionTest {
    @Test
    fun bundledModelReadsAnImageWithoutDownloadingALanguageModel() {
        val bitmap = Bitmap.createBitmap(800, 180, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            drawText("NBOARD 123", 30f, 115f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 80f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
            })
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val image = File.createTempFile("ocr-test-", ".png", context.cacheDir)
        try {
            image.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            val processor: MediaProcessor = LocalMediaProcessor(context)
            val decoded = processor.decodeScan(Uri.fromFile(image))
            val done = CountDownLatch(1)
            var recognized: Result<String>? = null
            processor.recognize(decoded, 0) {
                recognized = it
                done.countDown()
            }
            assertTrue("OCR did not complete", done.await(10, TimeUnit.SECONDS))
            assertTrue("OCR did not recognize the generated text",
                Regex("NBOARD\\s+123").containsMatchIn(requireNotNull(recognized).getOrThrow()))
        } finally {
            bitmap.recycle()
            image.delete()
        }
    }
}
