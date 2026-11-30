package com.nboard.ime

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Free, offline dictation: Vosk (Apache-2.0) with small Apache-2.0 models. No account, no API key,
 * no per-use cost; the only network use is a one-time, user-started model download.
 */
internal data class VoskModel(
    val id: String,
    val label: String,
    val languagePrefix: String,
    val url: String,
    val sha256: String,
    val bytes: Long,
    val directory: String
)

internal val VOSK_MODELS = listOf(
    VoskModel(
        "en", "English", "en",
        "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip",
        "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498", 41_205_931L,
        "vosk-model-small-en-us-0.15"
    ),
    VoskModel(
        "fr", "French", "fr",
        "https://alphacephei.com/vosk/models/vosk-model-small-fr-0.22.zip",
        "cabf6180e177eb9b3a9a9d43a437bd5e549f3a7d09525e5d69a3fed787be12ad", 42_233_323L,
        "vosk-model-small-fr-0.22"
    )
)

/** The model for a BCP-47 tag such as "fr-FR"; null when no free model exists for that language. */
internal fun voskModelForLanguage(tag: String): VoskModel? {
    val primary = tag.substringBefore('-').substringBefore('_').lowercase()
    return VOSK_MODELS.firstOrNull { it.languagePrefix == primary }
}

/** "partial" for in-progress text, "text" for a finished utterance; anything malformed is empty. */
internal fun parseVoskText(json: String?, final: Boolean): String = try {
    JSONObject(json ?: "{}").optString(if (final) "text" else "partial").trim()
} catch (_: Exception) {
    ""
}

/** Entry names must stay inside the target directory (zip-slip). */
internal fun isSafeZipEntry(name: String): Boolean =
    name.isNotEmpty() && !name.startsWith("/") && !name.contains('\\') &&
        name.split('/').none { it == ".." || it == "." }

internal object VoskModelStore {
    private fun root(context: Context) = File(context.noBackupFilesDir, "vosk")
    fun directory(context: Context, model: VoskModel) = File(root(context), model.directory)
    fun isInstalled(context: Context, model: VoskModel) = File(directory(context, model), "am/final.mdl").isFile

    fun delete(context: Context, model: VoskModel): Boolean = directory(context, model).deleteRecursively()

    /** Downloads, checks the pinned SHA-256, and unpacks atomically; [progress] gets bytes read so far. */
    suspend fun install(context: Context, model: VoskModel, progress: (Long) -> Unit) = withContext(Dispatchers.IO) {
        val rootDir = root(context).apply { mkdirs() }
        val zip = File(rootDir, "${model.directory}.zip.part")
        val staging = File(rootDir, "${model.directory}.staging")
        try {
            val connection = (URL(model.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
            }
            val digest = MessageDigest.getInstance("SHA-256")
            try {
                if (connection.responseCode != 200) throw IOException("Download failed (${connection.responseCode})")
                var total = 0L
                connection.inputStream.use { input ->
                    zip.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > model.bytes + 1_048_576) throw IOException("Model is larger than expected")
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            progress(total)
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != model.sha256) throw IOException("Downloaded model failed its integrity check")
            staging.deleteRecursively()
            staging.mkdirs()
            unzipSafely(zip, staging)
            val target = directory(context, model)
            target.deleteRecursively()
            val unpacked = File(staging, model.directory)
            if (!File(unpacked, "am/final.mdl").isFile || !unpacked.renameTo(target)) throw IOException("Model files are incomplete")
        } finally {
            zip.delete()
            staging.deleteRecursively()
        }
    }

    private fun unzipSafely(zip: File, into: File) {
        val base = into.canonicalPath + File.separator
        var entries = 0
        var expanded = 0L
        ZipInputStream(zip.inputStream().buffered()).use { stream ->
            while (true) {
                val entry = stream.nextEntry ?: break
                if (++entries > 200) throw IOException("Unexpected archive layout")
                if (!isSafeZipEntry(entry.name)) throw IOException("Unsafe archive entry")
                val out = File(into, entry.name)
                if (!out.canonicalPath.startsWith(base)) throw IOException("Unsafe archive entry")
                if (entry.isDirectory) out.mkdirs()
                else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val size = stream.read(buffer)
                            if (size < 0) break
                            expanded += size
                            if (expanded > 150_000_000) throw IOException("Model archive is too large")
                            output.write(buffer, 0, size)
                        }
                    }
                }
                stream.closeEntry()
            }
        }
    }
}

/** One loaded model plus a microphone-backed recognizer; the model stays loaded until [release]. */
internal class VoskDictationEngine {
    private var loadedId: String? = null
    private var model: Model? = null
    private var service: SpeechService? = null
    private var recognizer: Recognizer? = null

    val isListening: Boolean get() = service != null

    /** Loads the model (slow: call off the main thread). */
    @Synchronized
    fun load(context: Context, voskModel: VoskModel) {
        if (loadedId == voskModel.id && model != null) return
        release()
        model = Model(VoskModelStore.directory(context, voskModel).path)
        loadedId = voskModel.id
    }

    /** Must be called on the main thread; results arrive on the main thread through [listener]. */
    @Synchronized
    fun start(listener: RecognitionListener) {
        val loaded = checkNotNull(model) { "Model not loaded" }
        stopService(cancel = true)
        val created = Recognizer(loaded, SAMPLE_RATE)
        try {
            val speech = SpeechService(created, SAMPLE_RATE)
            if (!speech.startListening(listener)) {
                speech.shutdown()
                throw IOException("Speech recognizer is already running")
            }
            recognizer = created
            service = speech
        } catch (error: Exception) {
            created.close()
            throw error
        }
    }

    /** Ends listening; the recognizer flushes a final result to the listener. */
    fun stop() = stopService(cancel = false)
    fun cancel() = stopService(cancel = true)

    private fun stopService(cancel: Boolean) {
        val active = service ?: return
        service = null
        runCatching { if (cancel) active.cancel() else active.stop() }
        runCatching { active.shutdown() }
        // stop() has already read the final result synchronously, so the native recognizer can be freed.
        runCatching { recognizer?.close() }
        recognizer = null
    }

    @Synchronized
    fun release() {
        stopService(cancel = true)
        runCatching { model?.close() }
        model = null
        loadedId = null
    }

    private companion object { const val SAMPLE_RATE = 16000f }
}
