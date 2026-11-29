package com.nboard.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID

/** Images imported here never leave app-private storage except through the app's FileProvider. */
object StickerStore {
    private const val MAX_INPUT_BYTES = 16 * 1024 * 1024
    private const val MAX_SOURCE_SIDE = 16_384
    private const val MAX_SOURCE_PIXELS = 64_000_000L
    private const val MAX_DECODE_SIDE = 2_048
    private const val MAX_STICKER_SIDE = 1_024
    private const val MAX_STICKER_BYTES = 8 * 1024 * 1024
    private val fileName = Regex("[0-9a-f-]{36}\\.png")

    private fun directory(context: Context): File = File(context.filesDir, "stickers")

    fun list(context: Context): List<File> = directory(context).listFiles()
        ?.filter { it.isFile && fileName.matches(it.name) && it.length() in 1..MAX_STICKER_BYTES.toLong() }
        ?.sortedByDescending { it.lastModified() }
        ?: emptyList()

    fun uriFor(context: Context, file: File): Uri {
        require(fileName.matches(file.name) && file.isFile && file.canonicalFile.parentFile == directory(context).canonicalFile) {
            "Not an imported sticker"
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.media", file)
    }

    fun import(context: Context, uri: Uri): File {
        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                if (output.size() + count > MAX_INPUT_BYTES) throw IOException("Image exceeds 16 MB")
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: throw IOException("Cannot open image")
        if (bytes.isEmpty()) throw IOException("Image is empty")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0 || width > MAX_SOURCE_SIDE || height > MAX_SOURCE_SIDE ||
            width.toLong() * height > MAX_SOURCE_PIXELS
        ) throw IOException("Image dimensions are unsupported")
        var sample = 1
        while (width / sample > MAX_DECODE_SIDE || height / sample > MAX_DECODE_SIDE) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }) ?: throw IOException("Cannot decode image")
        val orientation = try {
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: IOException) {
            ExifInterface.ORIENTATION_NORMAL
        }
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
        var oriented = decoded
        var sticker: Bitmap? = null
        val folder = directory(context)
        var temporary: File? = null
        try {
            if (!transform.isIdentity) {
                oriented = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, transform, true)
                if (oriented !== decoded) decoded.recycle()
            }
            val scale = minOf(1f, MAX_STICKER_SIDE.toFloat() / maxOf(oriented.width, oriented.height))
            val outputBitmap = if (scale < 1f) Bitmap.createScaledBitmap(
                oriented, maxOf(1, (oriented.width * scale).toInt()),
                maxOf(1, (oriented.height * scale).toInt()), true
            ) else oriented
            sticker = outputBitmap
            if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Cannot create sticker storage")
            val temp = File.createTempFile("import-", ".tmp", folder)
            temporary = temp
            temp.outputStream().use { output ->
                if (!outputBitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) throw IOException("Cannot save sticker")
            }
            if (temp.length() > MAX_STICKER_BYTES) throw IOException("Sticker exceeds 8 MB")
            val destination = File(folder, "${UUID.randomUUID()}.png")
            if (!temp.renameTo(destination)) throw IOException("Cannot save sticker")
            return destination
        } finally {
            temporary?.delete()
            if (sticker !== oriented) sticker?.recycle()
            oriented.recycle()
        }
    }

    fun remove(file: File): Boolean = fileName.matches(file.name) &&
        file.canonicalFile.parentFile?.name == "stickers" &&
        file.canonicalFile.parentFile?.parentFile?.name == "files" && file.delete()
}
