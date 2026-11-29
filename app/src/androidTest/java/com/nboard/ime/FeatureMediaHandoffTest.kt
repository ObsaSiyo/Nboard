package com.nboard.ime

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FeatureMediaHandoffTest {
    @Test fun receivingEditorCanStillReadAnImageAfterItsCreationPreviewIsClosed() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "feature_media/stickers").apply { mkdirs() }
        val source = File(directory, "${UUID.randomUUID()}.png")
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.RED)
        var handoff: File? = null
        try {
            source.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            handoff = retainFeatureMediaForEditor(context, FeatureMedia(source, "image/png"))
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.media", handoff)
            assertTrue(source.delete())
            val received = context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
            assertNotNull(received)
            assertEquals(android.graphics.Color.RED, received!!.getPixel(0, 0))
            received.recycle()
        } finally {
            bitmap.recycle()
            source.delete()
            handoff?.delete()
        }
    }
}
