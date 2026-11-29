package com.nboard.ime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.TimeUnit

internal const val GIF_SECRET_KEY = "giphy_api_key"
private const val GIF_PAGE_SIZE = 20
private const val GIF_MAX_JSON_BYTES = 512 * 1024L
private const val GIF_MAX_MEDIA_BYTES = 5 * 1024 * 1024L
private val GIPHY_BASE = HttpUrl.Builder().scheme("https").host("api.giphy.com").build()

/** Call only after an explicit search or trending request, never with editor text. */
internal suspend fun fetchGiphyPage(
    key: String, query: String, offset: Int,
    client: OkHttpClient = gifHttpClient(),
    baseUrl: HttpUrl = GIPHY_BASE
): GifPage = withContext(Dispatchers.IO) {
    require(query.length <= 50 && offset >= 0 && offset <= if (query.isEmpty()) 499 else 4999)
    require(baseUrl.isHttps && baseUrl.host == "api.giphy.com")
    val url = baseUrl.newBuilder().addPathSegments(if (query.isEmpty()) "v1/gifs/trending" else "v1/gifs/search")
        .addQueryParameter("api_key", key)
        .apply { if (query.isNotEmpty()) addQueryParameter("q", query) }
        .addQueryParameter("limit", GIF_PAGE_SIZE.toString())
        .addQueryParameter("offset", offset.toString())
        .addQueryParameter("rating", "g")
        .build()
    client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
        if (!response.isSuccessful) throw IOException("GIPHY request failed")
        val body = response.body ?: throw IOException("Empty GIPHY response")
        if (body.contentLength() > GIF_MAX_JSON_BYTES) throw IOException("GIPHY response too large")
        val output = ByteArrayOutputStream()
        body.byteStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (output.size() + read > GIF_MAX_JSON_BYTES) throw IOException("GIPHY response too large")
                output.write(buffer, 0, read)
            }
        }
        parseGiphyPage(output.toString(Charsets.UTF_8.name()), offset, if (query.isEmpty()) 499 else 4999)
    }
}

internal fun parseGiphyPage(json: String, offset: Int, maxOffset: Int): GifPage {
    val root = JSONObject(json)
    val data = root.getJSONArray("data")
    val pagination = root.getJSONObject("pagination")
    val items = ArrayList<GifItem>(data.length())
    for (i in 0 until data.length()) {
        val objectValue = data.getJSONObject(i)
        val images = objectValue.optJSONObject("images") ?: continue
        val thumbnail = images.optJSONObject("fixed_width")?.optString("url").orEmpty()
        // A downloaded GIF, not MP4/WebP, is required for commitContent image/gif.
        val media = images.optJSONObject("downsized")?.optString("url").orEmpty()
        if (!isGiphyMediaUrl(thumbnail) || !isGiphyMediaUrl(media)) continue
        val id = objectValue.optString("id")
        if (id.isBlank()) continue
        items.add(GifItem(id, objectValue.optString("title"), thumbnail, media))
    }
    val count = pagination.getInt("count")
    val pageOffset = pagination.getInt("offset")
    if (count < 0 || pageOffset != offset) throw IOException("Unexpected GIPHY pagination")
    val next = (offset.toLong() + count).takeIf {
        count > 0 && it <= maxOffset &&
            (!pagination.has("total_count") || it < pagination.getLong("total_count"))
    }?.toInt()
    return GifPage(items, next)
}

internal fun isGiphyMediaUrl(raw: String): Boolean {
    val url = raw.toHttpUrlOrNull() ?: return false
    return url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.port == 443 &&
        (url.host == "media.giphy.com" || Regex("media[0-9]+\\.giphy\\.com").matches(url.host))
}

internal fun gifHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
    .connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
    .callTimeout(20, TimeUnit.SECONDS).build()

/** Streams bytes only during the recipient's URI read; never caches URLs or media. */
internal fun streamGiphyGif(
    mediaUrl: String, output: OutputStream, client: OkHttpClient = gifHttpClient()
) {
    if (!isGiphyMediaUrl(mediaUrl)) throw IOException("Unsafe GIPHY media URL")
    client.newCall(Request.Builder().url(mediaUrl).get().build()).execute().use { response ->
        if (!response.isSuccessful) throw IOException("GIF request failed")
        if (response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase() != "image/gif")
            throw IOException("Unsupported GIF MIME type")
        val body = response.body ?: throw IOException("Missing GIF content")
        if (body.contentLength() > GIF_MAX_MEDIA_BYTES) throw IOException("GIF too large")
        body.byteStream().use { input ->
            val header = ByteArray(6)
            var headerSize = 0
            while (headerSize < header.size) {
                val read = input.read(header, headerSize, header.size - headerSize)
                if (read < 0) throw IOException("Truncated GIF")
                headerSize += read
            }
            if (!(header.contentEquals("GIF87a".toByteArray()) || header.contentEquals("GIF89a".toByteArray())))
                throw IOException("Invalid GIF signature")
            output.write(header)
            var size = 6L
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                size += read
                if (size > GIF_MAX_MEDIA_BYTES) throw IOException("GIF too large")
                output.write(buffer, 0, read)
            }
        }
    }
}
