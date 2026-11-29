package com.nboard.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** On-device decoding and recognition; ownership of a bitmap passes to [recognize]. */
internal class LocalMediaProcessor(private val context: Context) : MediaProcessor {
    companion object {
        private const val MAX_SCAN_BYTES = 20 * 1024 * 1024
        private const val MAX_SCAN_SIDE = 16_384
        private const val MAX_SCAN_PIXELS = 64_000_000L
        private const val DECODE_SIDE = 2_048
        const val SCRIPT_COUNT = 5
    }

    override fun decodeScan(uri: Uri): Bitmap {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > MAX_SCAN_BYTES) throw IOException("Image too large")
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: throw IOException("Cannot open image")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > MAX_SCAN_SIDE ||
            bounds.outHeight > MAX_SCAN_SIDE || bounds.outWidth.toLong() * bounds.outHeight > MAX_SCAN_PIXELS
        ) throw IOException("Image dimensions unsupported")
        var sample = 1
        while (bounds.outWidth / sample > DECODE_SIDE || bounds.outHeight / sample > DECODE_SIDE) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }) ?: throw IOException("Cannot decode image")
        val orientation = try {
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: IOException) { ExifInterface.ORIENTATION_NORMAL }
        val transform = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            }
        }
        if (transform.isIdentity) return decoded
        return try {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, transform, true)
        } finally { decoded.recycle() }
    }

    /** Completes on the main thread. The recognizer and bitmap remain alive until ML Kit finishes. */
    override fun recognize(bitmap: Bitmap, script: Int, complete: (Result<String>) -> Unit) {
        var client: com.google.mlkit.vision.text.TextRecognizer? = null
        try {
            require(script in 0 until SCRIPT_COUNT)
            client = when (script) {
                1 -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                2 -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
                3 -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
                4 -> TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
                else -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            }
            val recognizer = client
            recognizer.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { task ->
                recognizer.close()
                bitmap.recycle()
                complete(if (task.isSuccessful) Result.success(task.result.text)
                    else Result.failure(task.exception ?: IOException("Text recognition failed")))
            }
        } catch (error: Exception) {
            client?.close()
            bitmap.recycle()
            complete(Result.failure(MediaRecognitionUnavailable(error)))
        }
    }

    override fun importSticker(uri: Uri): File = StickerStore.import(context, uri)
    override fun stickerUri(file: File): Uri = StickerStore.uriFor(context, file)
    override fun discardSticker(file: File) { StickerStore.remove(file) }
}
