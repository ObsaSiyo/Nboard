package com.nboard.ime

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class StickerStoreTest {
    @Test
    fun importedImageIsDownsampledAndAvailableThroughPrivateProvider() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File(context.cacheDir, "synthetic-sticker-source.png")
        val image = Bitmap.createBitmap(1400, 700, Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.MAGENTA)
        try {
            source.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val imported = StickerStore.import(context, Uri.fromFile(source))
            try {
                assertTrue(StickerStore.list(context).contains(imported))
                val uri = StickerStore.uriFor(context, imported)
                assertEquals("${context.packageName}.media", uri.authority)
                context.contentResolver.openInputStream(uri)!!.use { stream ->
                    val decoded = android.graphics.BitmapFactory.decodeStream(stream)
                    assertEquals(1024, decoded.width)
                    assertEquals(512, decoded.height)
                    decoded.recycle()
                }
            } finally {
                assertTrue(StickerStore.remove(imported))
                assertFalse(imported.exists())
            }
        } finally {
            image.recycle()
            source.delete()
        }
    }

    @Test
    fun oversizedInputIsRejectedWithoutCreatingSticker() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File(context.cacheDir, "synthetic-oversized-image.bin")
        val before = StickerStore.list(context).toSet()
        try {
            source.outputStream().use { output ->
                val block = ByteArray(8192)
                repeat(2049) { output.write(block) }
            }
            try {
                StickerStore.import(context, Uri.fromFile(source))
                throw AssertionError("Oversized image was accepted")
            } catch (_: IOException) {
                assertEquals(before, StickerStore.list(context).toSet())
            }
        } finally {
            source.delete()
        }
    }
}
