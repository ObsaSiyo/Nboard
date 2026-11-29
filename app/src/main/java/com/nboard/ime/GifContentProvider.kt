package com.nboard.ime

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.provider.OpenableColumns
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.FileNotFoundException
import java.io.IOException

/** One-use-on-read virtual GIF content; the provider owns no file or persistent URL registry. */
class GifContentProvider : ContentProvider() {
    private val http by lazy { gifHttpClient() }
    private val streams by lazy {
        java.util.concurrent.ThreadPoolExecutor(2, 2, 15, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.ArrayBlockingQueue<Runnable>(4),
            java.util.concurrent.ThreadFactory { Thread(it, "nboard-gif-stream") }).apply { allowCoreThreadTimeOut(true) }
    }
    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? = if (gifMediaUrl(uri, context?.packageName.orEmpty()) != null) "image/gif" else null

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("GIF content is read-only")
        val url = gifMediaUrl(uri, context?.packageName.orEmpty()) ?: throw FileNotFoundException("Invalid GIF URI")
        val (reader, writer) = ParcelFileDescriptor.createReliablePipe()
        try {
            streams.execute {
                val stream = ParcelFileDescriptor.AutoCloseOutputStream(writer)
                try {
                    streamGiphyGif(url, stream, http)
                    stream.close()
                } catch (_: Exception) {
                    try { writer.closeWithError("GIF stream failed") } catch (_: IOException) { }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            writer.close()
            reader.close()
            throw FileNotFoundException("GIF readers are busy")
        }
        return reader
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        if (gifMediaUrl(uri, context?.packageName.orEmpty()) == null) throw FileNotFoundException("Invalid GIF URI")
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(columns)
        cursor.addRow(columns.map { if (it == OpenableColumns.DISPLAY_NAME) "giphy.gif" else null })
        return cursor
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException("Read-only provider")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Read-only provider")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Read-only provider")
}

internal fun gifContentUri(packageName: String, item: GifItem): Uri {
    require(isGiphyMediaUrl(item.mediaUrl)) { "Invalid GIPHY media URL" }
    return Uri.Builder().scheme("content").authority("$packageName.gifs")
        .appendPath("gif").appendPath(item.mediaUrl).build()
}

private fun gifMediaUrl(uri: Uri, packageName: String): String? =
    uri.takeIf { it.scheme == "content" && it.authority == "$packageName.gifs" &&
        it.pathSegments.size == 2 && it.pathSegments[0] == "gif" &&
        it.query == null && it.fragment == null }
        ?.pathSegments?.get(1)?.takeIf(::isGiphyMediaUrl)
