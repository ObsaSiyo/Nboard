package com.nboard.ime

import android.content.Context
import android.util.Log
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File

internal data class VectorCandidate(val word: String, val distance: Int)

internal fun interface VectorCandidates {
    fun search(word: String, language: String): List<VectorCandidate>
}

/** Read-only queries; extraction and extension initialization happen in the keyboard's background preload. */
internal class VectorWordIndex(private val context: Context) : VectorCandidates {
    private val lock = Any()
    private var connection: SQLiteConnection? = null
    internal val isInitialized: Boolean get() = initialized
    @Volatile private var initialized = false
    @Volatile private var ready = false

    fun preload() {
        synchronized(lock) {
            if (initialized) return
            try {
                val file = File(context.noBackupFilesDir, "typo-vectors-v1.sqlite")
                if (!file.exists()) {
                    val temporary = File(file.parentFile, "${file.name}.tmp")
                    context.assets.open("dictionaries/typo_vectors.sqlite").use { input ->
                        temporary.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (!temporary.renameTo(file)) {
                        temporary.delete()
                        return
                    }
                }
                val driver = BundledSQLiteDriver()
                driver.addExtension(File(context.applicationInfo.nativeLibraryDir, "libvec0.so").path, "sqlite3_vec_init")
                connection = driver.open(file.path)
                ready = true
            } catch (error: Exception) {
                Log.w(TAG, "Vector index unavailable; using lexical corrections", error)
            } catch (error: LinkageError) {
                Log.w(TAG, "Vector extension unavailable; using lexical corrections", error)
            } finally {
                initialized = true
            }
        }
    }

    override fun search(word: String, language: String): List<VectorCandidate> {
        if (!ready) return emptyList() // Never initialize/copy an 11 MB index on the input thread.
        synchronized(lock) {
            val db = connection ?: return emptyList()
            return try {
                db.prepare("SELECT word, distance FROM words WHERE embedding MATCH vec_bit(?) AND k = 32 AND language = ? AND length >= ? AND length <= ?").use { statement ->
                    statement.bindBlob(1, CharacterVector.encode(word))
                    statement.bindText(2, language)
                    statement.bindInt(3, word.length - 2)
                    statement.bindInt(4, word.length + 2)
                    buildList {
                        while (statement.step()) add(VectorCandidate(statement.getText(0), statement.getDouble(1).toInt()))
                    }
                }
            } catch (error: Exception) {
                Log.w(TAG, "Vector lookup disabled; using lexical corrections", error)
                disable(db)
                emptyList()
            } catch (error: LinkageError) {
                Log.w(TAG, "Vector lookup disabled; using lexical corrections", error)
                disable(db)
                emptyList()
            }
        }
    }

    fun close() {
        synchronized(lock) {
            ready = false
            initialized = true
            connection?.let(::disable)
        }
    }

    /** Frees the native connection under memory pressure; [preload] reopens it on next use. */
    fun release() {
        synchronized(lock) {
            ready = false
            initialized = false
            connection?.let(::disable)
        }
    }

    private fun disable(db: SQLiteConnection) {
        ready = false
        connection = null
        try {
            db.close()
        } catch (_: Exception) {
            // The lexical fallback is still available if native close fails.
        }
    }

    private companion object {
        const val TAG = "NboardVectorIndex"
    }
}
