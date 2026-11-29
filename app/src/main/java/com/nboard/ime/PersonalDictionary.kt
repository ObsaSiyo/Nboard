package com.nboard.ime

import java.util.Locale

/** Large enough to survive the learned-word trim, which keeps the highest counts. */
internal const val PERSONAL_WORD_COUNT = 500
private const val MIN_PERSONAL_WORD_LENGTH = 2
private const val MAX_PERSONAL_WORD_LENGTH = 40

/** Same normalization the keyboard applies before storing learned words; null when unusable. */
internal fun normalizePersonalWord(raw: String): String? {
    val word = raw.trim().lowercase(Locale.US)
        .replace('’', '\'').replace('‘', '\'').replace('ʼ', '\'')
        .replace('`', '\'').replace('´', '\'').replace('‛', '\'').replace('＇', '\'')
    return word.takeIf { it.length in MIN_PERSONAL_WORD_LENGTH..MAX_PERSONAL_WORD_LENGTH && ASSET_WORD_REGEX.matches(it) }
}

private fun involves(key: String, word: String) = key.split('|').any { it == word }

internal fun addPersonalWord(data: DictionaryData, word: String): DictionaryData =
    data.copy(words = data.words + (word to maxOf(data.words[word] ?: 0, PERSONAL_WORD_COUNT)))

/** Removing a word also removes its learned pairs so it cannot be predicted back through context. */
internal fun removePersonalWord(data: DictionaryData, word: String): DictionaryData = data.copy(
    words = data.words - word,
    bigrams = data.bigrams.filterKeys { !involves(it, word) },
    trigrams = data.trigrams.filterKeys { !involves(it, word) }
)

internal fun renamePersonalWord(data: DictionaryData, old: String, new: String): DictionaryData {
    val count = maxOf(data.words[old] ?: 0, PERSONAL_WORD_COUNT)
    val removed = removePersonalWord(data, old)
    return removed.copy(words = removed.words + (new to maxOf(removed.words[new] ?: 0, count)))
}

internal fun personalWords(data: DictionaryData, query: String): List<Pair<String, Int>> {
    val filter = query.trim().lowercase(Locale.US)
    return data.words.entries
        .filter { filter.isEmpty() || it.key.contains(filter) }
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .map { it.key to it.value }
}

/** Import never lowers a count and never overwrites an existing text replacement. */
internal fun mergeImportedDictionary(current: DictionaryData, imported: DictionaryData): DictionaryData {
    fun counts(first: Map<String, Int>, second: Map<String, Int>, limit: Int): Map<String, Int> =
        (first.keys + second.keys)
            .associateWith { maxOf(first[it] ?: 0, second[it] ?: 0) }
            .entries.sortedByDescending { it.value }.take(limit).associate { it.key to it.value }
    return DictionaryData(
        words = counts(current.words, imported.words, MAX_LEARNED_WORDS),
        bigrams = counts(current.bigrams, imported.bigrams, MAX_LEARNED_BIGRAMS),
        trigrams = counts(current.trigrams, imported.trigrams, MAX_LEARNED_TRIGRAMS),
        replacements = imported.replacements + current.replacements
    )
}
