package com.nboard.ime

internal data class LanguageModelSource(
    val id: String,
    val title: String,
    val kind: LanguageModelKind,
    val url: String,
    val attribution: String,
    val licenseUrl: String,
    val gzip: Boolean
)

internal fun publicLanguageReferenceUrl(value: String): Boolean = try {
    val uri = java.net.URI(value)
    uri.scheme == "https" && !uri.host.isNullOrBlank() &&
        uri.userInfo == null && uri.rawQuery == null
} catch (_: Exception) { false }

internal fun publicLanguageDownloadUrl(value: String): Boolean =
    publicLanguageReferenceUrl(value) && java.net.URI(value).rawFragment == null

internal val DEFAULT_LANGUAGE_MODELS = listOf(
    LanguageModelSource("zh", "Chinese (CC-CEDICT)", LanguageModelKind.CHINESE,
        "https://raw.githubusercontent.com/rhcarvalho/cedict/main/cedict_1_0_ts_utf-8_mdbg.txt",
        "CC-CEDICT © MDBG, via rhcarvalho/cedict mirror; CC BY-SA 4.0. Indexed locally without modifying entries.",
        "https://creativecommons.org/licenses/by-sa/4.0/", false),
    LanguageModelSource("ja", "Japanese (JMdict)", LanguageModelKind.JAPANESE,
        "https://www.edrdg.org/pub/Nihongo/JMdict_e.gz",
        "JMdict © EDRDG / James W. Breen; CC BY-SA 4.0. Indexed locally; update explicitly. Documentation: https://www.edrdg.org/wiki/index.php/JMdict-EDICT_Dictionary_Project",
        "https://www.edrdg.org/edrdg/licence.html", true)
) + listOf("es" to "Spanish", "de" to "German", "it" to "Italian", "pt" to "Portuguese").map { (id, title) ->
        LanguageModelSource(id, "$title (frequency list)", LanguageModelKind.LATIN,
            "https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/$id/${id}_50k.txt",
            "FrequencyWords by hermitdave; OpenSubtitles 2018 frequency corpus; content CC BY-SA 4.0.",
            "https://github.com/hermitdave/FrequencyWords#license", false)
}

