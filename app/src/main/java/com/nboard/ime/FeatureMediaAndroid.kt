package com.nboard.ime

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.util.UUID

private const val FEATURE_HANDOFF_LIFETIME_MS = 24L * 60 * 60 * 1000
private val featureHandoffName = Regex("([0-9]{13})-[0-9a-f-]{36}\\.(png|jpg|webp)")

/** A separately retained file keeps an accepted editor URI valid after its preview is deleted. */
internal fun retainFeatureMediaForEditor(context: Context, media: FeatureMedia, now: Long = System.currentTimeMillis()): File {
    val source = media.file.canonicalFile
    val temporary = File(context.cacheDir, "feature_media").canonicalFile.toPath()
    val library = File(context.filesDir, "stickers").canonicalFile.toPath()
    require(source.isFile && source.length() in 1..8L * 1024 * 1024 &&
        (source.toPath().startsWith(temporary) || source.toPath().startsWith(library))) { "Unsupported feature media" }
    val extension = when (media.mimeType) {
        "image/png" -> "png"
        "image/jpeg" -> "jpg"
        "image/webp" -> "webp"
        else -> throw IllegalArgumentException("Unsupported feature media type")
    }
    val directory = File(context.cacheDir, "feature_media/handoff").apply { mkdirs() }
    val target = File(directory, "$now-${UUID.randomUUID()}.$extension")
    // Android SELinux denies app-created hard links; sharing needs its own bounded file lifetime.
    try {
        Files.copy(source.toPath(), target.toPath())
    } catch (error: Exception) {
        target.delete()
        throw error
    }
    return target
}

internal fun pruneFeatureMediaHandoffs(context: Context, now: Long = System.currentTimeMillis()) {
    val files = File(context.cacheDir, "feature_media/handoff").listFiles().orEmpty()
        .mapNotNull { file -> featureHandoffName.matchEntire(file.name)?.groupValues?.get(1)?.toLongOrNull()?.let { file to it } }
        .sortedByDescending { it.second }
    files.forEachIndexed { index, (file, created) ->
        if (index >= 64 || now - created > FEATURE_HANDOFF_LIFETIME_MS) file.delete()
    }
}
