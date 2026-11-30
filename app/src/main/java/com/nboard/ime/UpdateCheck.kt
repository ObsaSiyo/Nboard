package com.nboard.ime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal const val RELEASES_API = "https://api.github.com/repos/ObsaSiyo/Nboard/releases/latest"

/** Parses "v1.6.0-fork.2" or "1.6.0-fork.2" into comparable numbers; null if not a release version. */
internal fun parseReleaseVersion(raw: String): List<Int>? {
    val match = Regex("""^v?(\d+)\.(\d+)\.(\d+)(?:-fork\.(\d+))?$""").matchEntire(raw.trim()) ?: return null
    return match.groupValues.drop(1).map { it.toIntOrNull() ?: 0 }
}

internal fun isNewerRelease(latest: String, installed: String): Boolean {
    val a = parseReleaseVersion(latest) ?: return false
    val b = parseReleaseVersion(installed) ?: return false
    for (i in a.indices) if (a[i] != b[i]) return a[i] > b[i]
    return false
}

internal sealed interface UpdateResult {
    data class Available(val version: String, val url: String) : UpdateResult
    data object UpToDate : UpdateResult
    data object Failed : UpdateResult
}

internal suspend fun checkForUpdate(installed: String): UpdateResult = withContext(Dispatchers.IO) {
    try {
        val connection = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            if (connection.responseCode != 200) return@withContext UpdateResult.Failed
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText().take(1_000_000) })
            val tag = json.getString("tag_name")
            val url = json.getString("html_url")
            if (!url.startsWith("https://github.com/ObsaSiyo/Nboard/")) return@withContext UpdateResult.Failed
            if (isNewerRelease(tag, installed)) UpdateResult.Available(tag, url) else UpdateResult.UpToDate
        } finally {
            connection.disconnect()
        }
    } catch (_: Exception) {
        UpdateResult.Failed
    }
}
