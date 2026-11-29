package com.nboard.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.Base64
import kotlin.coroutines.coroutineContext

internal const val STICKER_ENDPOINT_SECRET = "sticker_provider_endpoint"
internal const val STICKER_MODEL_SECRET = "sticker_provider_model"
internal const val STICKER_KEY_SECRET = "sticker_provider_key"

internal fun parseStickerProviderImage(response: String): ByteArray {
    val item = JSONObject(response).getJSONArray("data").getJSONObject(0)
    val encoded = item.getString("b64_json")
    if (encoded.length !in 1..22_369_620) throw IOException("Image response exceeds limit")
    return try { Base64.getMimeDecoder().decode(encoded) } catch (_: IllegalArgumentException) {
        throw IOException("Provider returned invalid image data")
    }.also { if (it.size !in 1..16_777_216) throw IOException("Image response exceeds limit") }
}

internal suspend fun generateStickerFromProvider(
    context: Context, client: OkHttpClient, endpoint: String, model: String, prompt: String, key: String
): java.io.File = withContext(Dispatchers.IO) {
    require(validStickerEndpoint(endpoint) && model.isNotBlank() && prompt.isNotBlank() && key.isNotBlank())
    val body = JSONObject().put("model", model).put("prompt", prompt).put("size", "1024x1024").put("n", 1)
        .toString().toRequestBody("application/json; charset=utf-8".toMediaType())
    val request = Request.Builder().url(endpoint).header("Authorization", "Bearer $key").post(body).build()
    val bytes = client.newBuilder().followRedirects(false).followSslRedirects(false).build()
        .newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw IOException("Provider rejected request (${response.code})")
        val stream = response.body?.byteStream() ?: throw IOException("Provider returned no image")
        val buffer = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (true) {
            coroutineContext.ensureActive()
            val length = stream.read(chunk)
            if (length < 0) break
            if (buffer.size() + length > 22_369_620) throw IOException("Provider response exceeds limit")
            buffer.write(chunk, 0, length)
        }
        parseStickerProviderImage(buffer.toString(Charsets.UTF_8.name()))
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth !in 1..4096 || bounds.outHeight !in 1..4096 ||
        bounds.outWidth.toLong() * bounds.outHeight > 16_777_216L) throw IOException("Unsupported provider image")
    var sample = 1
    while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
        inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888
    }) ?: throw IOException("Provider returned undecodable image")
    try {
        val bitmap = if (decoded.width <= 1024 && decoded.height <= 1024) decoded else Bitmap.createScaledBitmap(
            decoded, minOf(decoded.width, 1024), minOf(decoded.height, 1024), true)
        try { writeStickerBitmap(context, bitmap) } finally { if (bitmap !== decoded) bitmap.recycle() }
    } finally { decoded.recycle() }
}
