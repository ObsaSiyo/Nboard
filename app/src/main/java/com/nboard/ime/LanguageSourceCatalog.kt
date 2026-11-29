package com.nboard.ime

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Only dictionary source metadata is retained; editor context and preedit are never persisted. */
internal fun loadLanguageSources(context: Context): List<LanguageModelSource> {
    val file = File(context.noBackupFilesDir, "language-source-catalog.json")
    if (!file.isFile || file.length() > 16_384) return DEFAULT_LANGUAGE_MODELS
    return try {
        val entries = JSONArray(file.readText(Charsets.UTF_8))
        val sources = DEFAULT_LANGUAGE_MODELS.toMutableList()
        for (index in 0 until minOf(entries.length(), 12)) {
            val entry = entries.getJSONObject(index)
            val source = LanguageModelSource(entry.getString("id"), entry.getString("title"),
                LanguageModelKind.LATIN, entry.getString("url"), entry.getString("attribution"),
                entry.getString("license"), entry.getBoolean("gzip"))
            if (source.id.matches(Regex("[a-z]{2,12}")) && publicLanguageDownloadUrl(source.url) &&
                publicLanguageReferenceUrl(source.licenseUrl) && source.attribution.isNotBlank() &&
                source.url.length <= 2048 && source.attribution.length <= 512 &&
                source.licenseUrl.length <= 2048 && sources.none { it.id == source.id }) sources.add(source)
        }
        sources
    } catch (_: Exception) { DEFAULT_LANGUAGE_MODELS }
}

internal fun saveLanguageSources(context: Context, sources: List<LanguageModelSource>) {
    val entries = JSONArray()
    for (source in sources.filter { it.kind == LanguageModelKind.LATIN &&
        DEFAULT_LANGUAGE_MODELS.none { builtin -> builtin.id == it.id } &&
        publicLanguageDownloadUrl(it.url) && publicLanguageReferenceUrl(it.licenseUrl)
    }.take(12)) {
        entries.put(JSONObject().put("id", source.id).put("title", source.title)
            .put("url", source.url).put("attribution", source.attribution)
            .put("license", source.licenseUrl).put("gzip", source.gzip))
    }
    val file = File(context.noBackupFilesDir, "language-source-catalog.json")
    val temp = File(file.parentFile, "${file.name}.install")
    try {
        temp.writeText(entries.toString(), Charsets.UTF_8)
        check(temp.renameTo(file)) { "Could not save dictionary sources" }
    } finally { temp.delete() }
}
