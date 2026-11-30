package com.nboard.ime

import org.json.JSONObject
import java.nio.charset.StandardCharsets

/** The user's learned words, word pairs and text replacements: what the personal dictionary edits and exports. */
internal data class DictionaryData(
    val words: Map<String, Int> = emptyMap(),
    val bigrams: Map<String, Int> = emptyMap(),
    val trigrams: Map<String, Int> = emptyMap(),
    val replacements: Map<String, String> = emptyMap()
)

private const val MAX_DICTIONARY_BYTES = 524_288

internal fun encodeDictionary(data: DictionaryData): ByteArray {
    val root = JSONObject().put("version", 1)
    fun counts(values: Map<String, Int>): JSONObject = JSONObject().apply {
        values.toSortedMap().forEach { (key, value) -> put(key, value) }
    }
    root.put("words", counts(data.words)).put("bigrams", counts(data.bigrams))
        .put("trigrams", counts(data.trigrams))
        .put("replacements", JSONObject(data.replacements.toSortedMap()))
    return root.toString().toByteArray(StandardCharsets.UTF_8).also {
        require(it.size <= MAX_DICTIONARY_BYTES) { "Dictionary exceeds export size limit" }
    }
}

internal fun decodeDictionary(bytes: ByteArray): DictionaryData {
    require(bytes.size <= MAX_DICTIONARY_BYTES) { "Dictionary exceeds import size limit" }
    val root = JSONObject(String(bytes, StandardCharsets.UTF_8))
    require(root.getInt("version") == 1) { "Unsupported dictionary version" }
    fun countMap(name: String): Map<String, Int> {
        val json = root.getJSONObject(name)
        require(json.length() <= 20_000) { "Too many dictionary entries" }
        return json.keys().asSequence().associateWith { key ->
            require(key.isNotBlank() && key.length <= 120) { "Invalid dictionary key" }
            json.getInt(key).also { require(it in 1..1_000_000) { "Invalid dictionary count" } }
        }
    }
    val replacements = root.getJSONObject("replacements")
    require(replacements.length() <= 5_000) { "Too many replacements" }
    val phrases = replacements.keys().asSequence().associateWith { key ->
        require(key.isNotBlank() && key.length <= 120) { "Invalid shortcut" }
        replacements.getString(key).also { require(it.isNotBlank() && it.length <= 4_096) { "Invalid phrase" } }
    }
    return DictionaryData(countMap("words"), countMap("bigrams"), countMap("trigrams"), phrases)
}
