package com.nboard.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.coroutineContext

private fun stickerCache(context: Context): File = File(context.cacheDir, "feature_media/stickers").also {
    if (!it.isDirectory && !it.mkdirs()) throw IOException("Cannot create sticker cache")
}

internal fun stickerTemporaryFile(context: Context): File = File(stickerCache(context), "${UUID.randomUUID()}.png")

internal fun deleteStickerTemporary(context: Context, file: File) {
    if (file.canonicalFile.parentFile == stickerCache(context).canonicalFile) file.delete()
}

internal suspend fun isStickerSubjectModelInstalled(context: Context): Boolean {
    val segmenter = SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundBitmap().build())
    return try { ModuleInstall.getClient(context).areModulesAvailable(segmenter).await().areModulesAvailable() }
        finally { segmenter.close() }
}

internal suspend fun renderStickerSubjectFromLibrary(context: Context, source: File): File {
    val imported = withContext(Dispatchers.IO) {
        StickerStore.list(context).any { it.canonicalFile == source.canonicalFile }
    }
    if (!imported) throw IOException("Choose an imported image first")
    return renderStickerSubject(context, source)
}

internal suspend fun installStickerSubjectModel(context: Context) {
    val segmenter = SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundBitmap().build())
    try {
        val client = ModuleInstall.getClient(context)
        if (client.areModulesAvailable(segmenter).await().areModulesAvailable()) return
        val completed = CompletableDeferred<Unit>()
        val listener = InstallStatusListener { update ->
            when (update.installState) {
                ModuleInstallStatusUpdate.InstallState.STATE_COMPLETED -> completed.complete(Unit)
                ModuleInstallStatusUpdate.InstallState.STATE_FAILED, ModuleInstallStatusUpdate.InstallState.STATE_CANCELED ->
                    completed.completeExceptionally(IOException("Subject model installation failed or was canceled"))
            }
        }
        try {
            val request = ModuleInstallRequest.newBuilder().addApi(segmenter).setListener(listener).build()
            val response = client.installModules(request).await()
            if (!response.areModulesAlreadyInstalled()) completed.await()
        } finally {
            client.unregisterListener(listener)
        }
        if (!client.areModulesAvailable(segmenter).await().areModulesAvailable()) throw IOException("Subject model not yet available")
    } finally {
        segmenter.close()
    }
}

internal suspend fun renderStickerSubject(context: Context, source: File): File {
    val bitmap = withContext(Dispatchers.IO) { boundedStickerBitmap(source) }
    val segmenter = SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundBitmap().build())
    try {
        if (!ModuleInstall.getClient(context).areModulesAvailable(segmenter).await().areModulesAvailable()) {
            throw IOException("Download the subject model first")
        }
        val foreground = segmenter.process(InputImage.fromBitmap(bitmap, 0)).await().foregroundBitmap
            ?: throw IOException("No subject found in image")
        return withContext(Dispatchers.IO) {
            try { writeStickerBitmap(context, foreground) } finally {
                if (foreground !== bitmap) foreground.recycle()
            }
        }
    } finally {
        bitmap.recycle()
        segmenter.close()
    }
}

private fun boundedStickerBitmap(source: File): Bitmap {
    if (!source.isFile || source.length() !in 1..16_777_216L) throw IOException("Image is too large")
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(source.path, options)
    if (options.outWidth !in 1..16_384 || options.outHeight !in 1..16_384 ||
        options.outWidth.toLong() * options.outHeight > 64_000_000L) throw IOException("Unsupported image dimensions")
    var sample = 1
    while (options.outWidth / sample > 1024 || options.outHeight / sample > 1024) sample *= 2
    return BitmapFactory.decodeFile(source.path, BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }) ?: throw IOException("Cannot decode image")
}

internal fun writeStickerBitmap(context: Context, bitmap: Bitmap): File {
    if (bitmap.width !in 1..1024 || bitmap.height !in 1..1024) throw IOException("Sticker exceeds 1024 pixels")
    val target = stickerTemporaryFile(context)
    try {
        target.outputStream().use { if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("Cannot encode image") }
        if (target.length() !in 1..8_388_608L) throw IOException("Sticker exceeds 8 MB")
        return target
    } catch (e: Throwable) {
        target.delete()
        throw e
    }
}

internal suspend fun saveStickerToLibrary(context: Context, preview: File): File = withContext(Dispatchers.IO) {
    require(preview.canonicalFile.parentFile == stickerCache(context).canonicalFile && preview.isFile) { "Invalid preview file" }
    StickerStore.import(context, FileProvider.getUriForFile(context, "${context.packageName}.media", preview))
}

internal suspend fun renderStickerAvatar(context: Context, avatar: StickerAvatar): File = withContext(Dispatchers.Default) {
    require(avatar.skin in 0..4 && avatar.hair in 0..4 && avatar.eyes in 0..3 &&
        avatar.mouth in 0..3 && avatar.accessory in 0..3 && avatar.background in 0..4)
    val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val skin = intArrayOf(0xfff8d7b4.toInt(), 0xffe8b887.toInt(), 0xffba815e.toInt(), 0xff865839.toInt(), 0xff5d392b.toInt())
        val hair = intArrayOf(0xff2d2432.toInt(), 0xffb45926.toInt(), 0xff594333.toInt(), 0xffd1a341.toInt(), 0xff713647.toInt())
        val backgrounds = intArrayOf(Color.TRANSPARENT, 0xffb8e6f0.toInt(), 0xfff3d9ed.toInt(), 0xffd8edd1.toInt(), 0xffffe7ba.toInt())
        paint.color = backgrounds[avatar.background]
        if (avatar.background != 0) canvas.drawCircle(256f, 256f, 245f, paint)
        paint.color = 0xff485478.toInt()
        canvas.drawRoundRect(RectF(94f, 386f, 418f, 550f), 106f, 106f, paint)
        paint.color = skin[avatar.skin]
        canvas.drawRoundRect(RectF(213f, 337f, 299f, 415f), 20f, 20f, paint)
        canvas.drawOval(RectF(135f, 114f, 377f, 395f), paint)
        paint.color = hair[avatar.hair]
        val fringe = Path().apply {
            moveTo(136f, 235f)
            cubicTo(88f, 86f, 317f, 45f, 377f, 164f)
            lineTo(379f, 241f)
            cubicTo(346f, 185f, 335f - avatar.hair * 13f, 189f, 300f, 214f)
            cubicTo(219f, 180f, 177f, 194f, 136f, 235f)
        }
        canvas.drawPath(fringe, paint)
        paint.color = 0xff2e2933.toInt()
        val eyeRadius = if (avatar.eyes == 0) 7f else 6f + avatar.eyes * 2f
        canvas.drawCircle(210f, 268f, eyeRadius, paint)
        canvas.drawCircle(302f, 268f, eyeRadius, paint)
        if (avatar.eyes == 3) {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 5f
            canvas.drawOval(RectF(180f, 246f, 235f, 293f), paint)
            canvas.drawOval(RectF(277f, 246f, 332f, 293f), paint)
            canvas.drawLine(235f, 263f, 277f, 263f, paint)
            paint.style = Paint.Style.FILL
        }
        paint.color = 0xff8b4754.toInt()
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 7f
        val smile = Path().apply { moveTo(224f, 330f); quadTo(256f, 343f + avatar.mouth * 8f, 288f, 330f) }
        canvas.drawPath(smile, paint)
        paint.style = Paint.Style.FILL
        when (avatar.accessory) {
            1 -> { paint.color = 0xffffd448.toInt(); canvas.drawCircle(138f, 311f, 9f, paint); canvas.drawCircle(374f, 311f, 9f, paint) }
            2 -> { paint.color = 0xff7556a3.toInt(); canvas.drawRoundRect(RectF(160f, 214f, 353f, 230f), 7f, 7f, paint) }
            3 -> { paint.color = 0xffecb13e.toInt(); canvas.drawCircle(256f, 154f, 10f, paint) }
        }
        coroutineContext.ensureActive()
        writeStickerBitmap(context, bitmap)
    } finally { bitmap.recycle() }
}

internal suspend fun renderStickerEmoji(context: Context, first: String, second: String): File = withContext(Dispatchers.Default) {
    require(validStickerEmoji(first) && validStickerEmoji(second))
    val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            textSize = 230f
        }
        // Two glyphs overlap on a fresh transparent canvas; the second is deliberately smaller and rotated.
        canvas.drawText(first, 217f, 335f, paint)
        canvas.save()
        canvas.rotate(-19f, 355f, 214f)
        paint.textSize = 142f
        canvas.drawText(second, 355f, 258f, paint)
        canvas.restore()
        coroutineContext.ensureActive()
        writeStickerBitmap(context, bitmap)
    } finally { bitmap.recycle() }
}
