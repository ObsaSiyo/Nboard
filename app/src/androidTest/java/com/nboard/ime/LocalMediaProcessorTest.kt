package com.nboard.ime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class LocalMediaProcessorTest {
    @Test
    fun decodeHonorsEveryExifOrientation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val processor = LocalMediaProcessor(context)
        val file = File.createTempFile("orientation-", ".jpg", context.cacheDir)
        val source = Bitmap.createBitmap(100, 60, Bitmap.Config.ARGB_8888)
        Canvas(source).apply {
            val paint = Paint()
            listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW).forEachIndexed { index, color ->
                paint.color = color
                drawRect((index % 2 * 50).toFloat(), (index / 2 * 30).toFloat(),
                    ((index % 2 + 1) * 50).toFloat(), ((index / 2 + 1) * 30).toFloat(), paint)
            }
        }
        try {
            file.outputStream().use { source.compress(Bitmap.CompressFormat.JPEG, 100, it) }
            val cases = listOf(
                ExifInterface.ORIENTATION_NORMAL to Color.RED,
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL to Color.GREEN,
                ExifInterface.ORIENTATION_ROTATE_180 to Color.YELLOW,
                ExifInterface.ORIENTATION_FLIP_VERTICAL to Color.BLUE,
                ExifInterface.ORIENTATION_TRANSPOSE to Color.RED,
                ExifInterface.ORIENTATION_ROTATE_90 to Color.BLUE,
                ExifInterface.ORIENTATION_TRANSVERSE to Color.YELLOW,
                ExifInterface.ORIENTATION_ROTATE_270 to Color.GREEN
            )
            for ((orientation, expected) in cases) {
                ExifInterface(file.path).apply {
                    setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                    saveAttributes()
                }
                val result = processor.decodeScan(Uri.fromFile(file))
                try {
                    val transposed = orientation in ExifInterface.ORIENTATION_TRANSPOSE..ExifInterface.ORIENTATION_ROTATE_270
                    assertEquals(if (transposed) 60 else 100, result.width)
                    assertEquals(if (transposed) 100 else 60, result.height)
                    val pixel = result.getPixel(result.width / 4, result.height / 4)
                    assertTrue("orientation $orientation red", kotlin.math.abs(Color.red(expected) - Color.red(pixel)) <= 70)
                    assertTrue("orientation $orientation green", kotlin.math.abs(Color.green(expected) - Color.green(pixel)) <= 70)
                    assertTrue("orientation $orientation blue", kotlin.math.abs(Color.blue(expected) - Color.blue(pixel)) <= 70)
                } finally { result.recycle() }
            }
        } finally {
            source.recycle()
            file.delete()
        }
    }

    @Test
    fun oversizedSourceDimensionsAreRejectedBeforeFullDecode() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("oversized-", ".png", context.cacheDir)
        val image = Bitmap.createBitmap(16_385, 1, Bitmap.Config.ARGB_8888)
        try {
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertThrows(IOException::class.java) {
                LocalMediaProcessor(context).decodeScan(Uri.fromFile(file)).recycle()
            }
        } finally {
            image.recycle()
            file.delete()
        }
    }
}
