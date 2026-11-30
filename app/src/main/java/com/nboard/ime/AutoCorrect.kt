package com.nboard.ime

import android.content.Context
import java.util.LinkedHashMap
import java.util.Locale

private enum class BilingualLanguageHint {
    FRENCH,
    ENGLISH,
    UNKNOWN
}

class AutoCorrect(
    private val context: Context?,
    private var mode: AutoCorrectMode = AutoCorrectMode.BILINGUAL,
    private val frenchAssetPath: String = "dictionaries/french_50k.txt",
    private val englishAssetPath: String = "dictionaries/english_50k.txt",
    private val maxEditDistance: Int = 2,
    private val cacheCapacity: Int = 1200,
    private val misspellingsAssetPath: String = "dictionaries/common_misspellings.txt",
    private val frenchMisspellingsAssetPath: String = "dictionaries/common_misspellings_fr.txt"
) {
    enum class AutoCorrectMode {
        FRENCH_ONLY,
        ENGLISH_ONLY,
        BILINGUAL
    }

    private class FrequencyDictionary(source: Map<String, Int>) {
        private val trie = CompactTrie.build(source)
        fun frequency(word: String): Int = trie.frequency(word)
        fun contains(word: String): Boolean = trie.contains(word)

        /**
         * The best dictionary word one edit away. Frequency decides, discounted when the slip is unlikely on a
         * keyboard (a replaced letter that is not next to the typed one); then shortest, then alphabetical.
         */
        fun bestEditOne(word: String, alphabet: CharArray): RankedCandidate? {
            var bestNode = -1
            var bestFrequency = 0
            var bestScore = 0.0
            var bestLength = 0
            trie.forEachEditOne(word, MIN_WORD_LENGTH, MAX_WORD_LENGTH, { alphabet.contains(it) }) { node, frequency, length, edit, position, letter ->
                val score = frequency * slipPlausibility(word, edit, position, letter)
                val better = bestNode < 0 || score > bestScore ||
                    (score == bestScore && (length < bestLength ||
                        (length == bestLength && node != bestNode && trie.wordAt(node) < trie.wordAt(bestNode))))
                if (better) {
                    bestNode = node
                    bestFrequency = frequency
                    bestScore = score
                    bestLength = length
                }
            }
            return if (bestNode < 0) null else RankedCandidate(trie.wordAt(bestNode), bestFrequency, 1)
        }

        private fun slipPlausibility(word: String, edit: Int, position: Int, letter: Char): Double = when (edit) {
            CompactTrie.REPLACE -> if (KeyProximity.adjacent(word[position], letter)) 1.0 else 0.4
            CompactTrie.DELETE -> {
                val extra = word[position]
                val before = word.getOrNull(position - 1)
                val after = word.getOrNull(position + 1)
                when {
                    extra == before || extra == after -> 1.0
                    before?.let { KeyProximity.adjacent(extra, it) } == true ||
                        after?.let { KeyProximity.adjacent(extra, it) } == true -> 0.9
                    else -> 0.5
                }
            }
            CompactTrie.INSERT -> 0.9
            else -> 1.0
        }

        /** Most frequent accented/apostrophed spelling for each plain key, e.g. "tres" -> "très". */
        private val restorations: Map<String, String> by lazy {
            val best = HashMap<String, String>()
            trie.forEachWord { word, frequency ->
                val key = plainKey(word)
                if (key == word) return@forEachWord
                val current = best[key]
                if (current == null || frequency > frequency(current)) best[key] = word
            }
            best
        }

        /**
         * Restores accents/apostrophes the user did not type. Only plain typed words qualify, and the richer
         * spelling must be at least [RESTORE_RATIO] times as common, so real words ("tue", "côte") are left alone.
         */
        fun restore(word: String): String? {
            if (plainKey(word) != word) return null
            val candidate = restorations[word] ?: return null
            return candidate.takeIf {
                frequency(it).toLong() >= RESTORE_RATIO.toLong() * frequency(word).coerceAtLeast(1)
            }
        }

        fun warmRestorations() {
            restorations.size
        }

        companion object {
            val EMPTY = FrequencyDictionary(emptyMap())
        }
    }

    private data class RankedCandidate(
        val word: String,
        val frequency: Int,
        val editDistance: Int
    )

    private val lock = Any()

    @Volatile
    private var loaded = false

    private var frenchDictionary: FrequencyDictionary = FrequencyDictionary.EMPTY
    private var englishDictionary: FrequencyDictionary = FrequencyDictionary.EMPTY
    private var misspellings: Map<String, String> = emptyMap()
    private var frenchMisspellings: Map<String, String> = emptyMap()
    private var vectorCandidates: VectorCandidates? = context?.let(::VectorWordIndex)

    private val correctionCache = object : LinkedHashMap<String, String?>(cacheCapacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String?>): Boolean {
            return size > cacheCapacity
        }
    }

    internal constructor(
        frenchFrequencies: Map<String, Int>,
        englishFrequencies: Map<String, Int>,
        mode: AutoCorrectMode = AutoCorrectMode.BILINGUAL,
        maxEditDistance: Int = 2,
        cacheCapacity: Int = 1200,
        misspellings: Map<String, String> = emptyMap(),
        frenchMisspellings: Map<String, String> = emptyMap(),
        vectorCandidates: VectorCandidates? = null
    ) : this(
        context = null,
        mode = mode,
        frenchAssetPath = "",
        englishAssetPath = "",
        maxEditDistance = maxEditDistance,
        cacheCapacity = cacheCapacity,
        misspellingsAssetPath = "",
        frenchMisspellingsAssetPath = ""
    ) {
        synchronized(lock) {
            frenchDictionary = FrequencyDictionary(normalizeFrequencyMap(frenchFrequencies)).also { it.warmRestorations() }
            englishDictionary = FrequencyDictionary(normalizeFrequencyMap(englishFrequencies))
            this.misspellings = misspellings
            this.frenchMisspellings = frenchMisspellings
            this.vectorCandidates = vectorCandidates
            correctionCache.clear()
            loaded = true
        }
    }

    fun preload() {
        ensureLoaded()
        (vectorCandidates as? VectorWordIndex)?.preload()
    }

    /** Drops the native vector connection and memoized corrections; [preload] restores them. */
    fun trimMemory() {
        (vectorCandidates as? VectorWordIndex)?.release()
        synchronized(lock) { correctionCache.clear() }
    }

    /** Frees the word lists; the next [preload] or correction reloads them from assets. No-op without assets to reload from. */
    fun release() {
        if (context == null) return
        synchronized(lock) {
            frenchDictionary = FrequencyDictionary.EMPTY
            englishDictionary = FrequencyDictionary.EMPTY
            misspellings = emptyMap()
            frenchMisspellings = emptyMap()
            correctionCache.clear()
            loaded = false
        }
    }

    fun close() {
        (vectorCandidates as? VectorWordIndex)?.close()
    }

    fun setMode(newMode: AutoCorrectMode) {
        synchronized(lock) {
            if (mode == newMode) {
                return
            }
            mode = newMode
            correctionCache.clear()
        }
    }

    fun setModeFromKeyboardMode(languageMode: KeyboardLanguageMode) {
        val resolved = when (languageMode) {
            KeyboardLanguageMode.FRENCH -> AutoCorrectMode.FRENCH_ONLY
            KeyboardLanguageMode.ENGLISH -> AutoCorrectMode.ENGLISH_ONLY
            KeyboardLanguageMode.BOTH -> AutoCorrectMode.BILINGUAL
            KeyboardLanguageMode.DISABLED -> AutoCorrectMode.BILINGUAL
        }
        setMode(resolved)
    }

    fun correct(word: String, previousWord: String?): String? = correct(word, previousWord, null)

    /** A language-indicating previous word wins; otherwise the sentence's dominant language decides. */
    internal fun correct(
        word: String,
        previousWord: String?,
        touch: TouchCorrection?,
        contextLanguage: KeyboardLanguageMode? = null
    ): String? {
        ensureLoaded()

        val normalizedWord = normalizeWord(word)
        if (normalizedWord.length < MIN_WORD_LENGTH || normalizedWord.length > MAX_WORD_LENGTH) {
            return null
        }

        val activeMode = synchronized(lock) { mode }
        val hint = languageHint(previousWord).takeIf { it != BilingualLanguageHint.UNKNOWN }
            ?: when (contextLanguage) {
                KeyboardLanguageMode.FRENCH -> BilingualLanguageHint.FRENCH
                KeyboardLanguageMode.ENGLISH -> BilingualLanguageHint.ENGLISH
                else -> BilingualLanguageHint.UNKNOWN
            }
        val cacheKey = "$activeMode|$hint|${normalizeWord(previousWord.orEmpty())}|$normalizedWord"

        synchronized(lock) {
            if (touch == null && correctionCache.containsKey(cacheKey)) {
                return correctionCache[cacheKey]
            }
        }

        val suggestion = preCorrect(normalizedWord, activeMode, hint)
            ?: touchSuggestion(normalizedWord, activeMode, hint, touch)
            ?: when (activeMode) {
                AutoCorrectMode.FRENCH_ONLY ->
                    findBestSuggestion(normalizedWord, frenchDictionary, FRENCH_ALPHABET)
                AutoCorrectMode.ENGLISH_ONLY ->
                    findBestSuggestion(normalizedWord, englishDictionary, ENGLISH_ALPHABET)
                AutoCorrectMode.BILINGUAL ->
                    correctBilingual(normalizedWord, hint)
            }
            ?: findVectorSuggestion(normalizedWord, activeMode, hint)

        val result = suggestion?.takeIf { it != normalizedWord }
        if (touch == null && (result != null || (vectorCandidates as? VectorWordIndex)?.isInitialized != false)) synchronized(lock) {
            correctionCache[cacheKey] = result
        }
        return result
    }


    /** Known misspellings, contractions and accent/apostrophe restoration run before edit-distance search. */
    private fun preCorrect(word: String, activeMode: AutoCorrectMode, hint: BilingualLanguageHint): String? {
        val englishFix = misspellings[word]?.takeIf {
            when (activeMode) {
                AutoCorrectMode.ENGLISH_ONLY -> true
                AutoCorrectMode.FRENCH_ONLY -> false
                // A word that is valid French ("dont") must not become English.
                AutoCorrectMode.BILINGUAL -> hint != BilingualLanguageHint.FRENCH && !frenchDictionary.contains(word)
            }
        }
        if (englishFix != null) return englishFix
        val frenchFix = frenchMisspellings[word]?.takeIf {
            when (activeMode) {
                AutoCorrectMode.FRENCH_ONLY -> true
                AutoCorrectMode.ENGLISH_ONLY -> false
                AutoCorrectMode.BILINGUAL -> hint == BilingualLanguageHint.FRENCH ||
                    (hint != BilingualLanguageHint.ENGLISH && !englishDictionary.contains(word))
            }
        }
        if (frenchFix != null) return frenchFix
        val restoreFrench = when (activeMode) {
            AutoCorrectMode.FRENCH_ONLY -> true
            AutoCorrectMode.ENGLISH_ONLY -> false
            AutoCorrectMode.BILINGUAL -> hint == BilingualLanguageHint.FRENCH || !englishDictionary.contains(word)
        }
        return if (restoreFrench) frenchDictionary.restore(word) else null
    }
    private fun touchSuggestion(
        word: String,
        activeMode: AutoCorrectMode,
        hint: BilingualLanguageHint,
        touch: TouchCorrection?
    ): String? {
        if (touch == null || touch.index !in word.indices ||
            frenchDictionary.contains(word) || englishDictionary.contains(word)) return null
        val candidate = word.replaceRange(touch.index, touch.index + 1, touch.alternative.toString())
        val french = frenchDictionary.frequency(candidate)
        val english = englishDictionary.frequency(candidate)
        return when (activeMode) {
            AutoCorrectMode.FRENCH_ONLY -> candidate.takeIf { french > 0 }
            AutoCorrectMode.ENGLISH_ONLY -> candidate.takeIf { english > 0 }
            AutoCorrectMode.BILINGUAL -> candidate.takeIf {
                when (hint) {
                    BilingualLanguageHint.FRENCH -> french > 0
                    BilingualLanguageHint.ENGLISH -> english > 0
                    BilingualLanguageHint.UNKNOWN -> french > 0 || english > 0
                }
            }
        }
    }

    private fun correctBilingual(word: String, hint: BilingualLanguageHint): String? {
        if (frenchDictionary.contains(word) || englishDictionary.contains(word)) {
            return null
        }

        return when (hint) {
            BilingualLanguageHint.FRENCH -> {
                findBestSuggestion(word, frenchDictionary, FRENCH_ALPHABET)
                    ?: findBestSuggestion(word, englishDictionary, ENGLISH_ALPHABET)
            }

            BilingualLanguageHint.ENGLISH -> {
                findBestSuggestion(word, englishDictionary, ENGLISH_ALPHABET)
                    ?: findBestSuggestion(word, frenchDictionary, FRENCH_ALPHABET)
            }

            BilingualLanguageHint.UNKNOWN -> {
                val french = findBestCandidate(word, frenchDictionary, FRENCH_ALPHABET)
                val english = findBestCandidate(word, englishDictionary, ENGLISH_ALPHABET)
                when {
                    french == null -> english?.word
                    english == null -> french.word
                    french.frequency == english.frequency -> {
                        if (french.editDistance <= english.editDistance) french.word else english.word
                    }

                    french.frequency > english.frequency -> french.word
                    else -> english.word
                }
            }
        }?.takeIf { it != word }
    }

    private fun findBestSuggestion(
        word: String,
        dictionary: FrequencyDictionary,
        alphabet: CharArray
    ): String? {
        if (dictionary.contains(word)) {
            return null
        }
        return findBestCandidate(word, dictionary, alphabet)?.word
    }

    private fun findBestCandidate(
        word: String,
        dictionary: FrequencyDictionary,
        alphabet: CharArray
    ): RankedCandidate? {
        if (word.isBlank() || word.length > MAX_WORD_LENGTH) return null
        return dictionary.bestEditOne(word, alphabet)
    }

    private fun findVectorSuggestion(word: String, activeMode: AutoCorrectMode, hint: BilingualLanguageHint): String? {
        val source = vectorCandidates ?: return null
        if (maxEditDistance < 2 || word.length < 6 ||
            frenchDictionary.contains(word) || englishDictionary.contains(word)) return null
        val languages = when (activeMode) {
            AutoCorrectMode.FRENCH_ONLY -> FRENCH_VECTOR_LANGUAGES
            AutoCorrectMode.ENGLISH_ONLY -> ENGLISH_VECTOR_LANGUAGES
            AutoCorrectMode.BILINGUAL -> when (hint) {
                BilingualLanguageHint.FRENCH -> FRENCH_FIRST_VECTOR_LANGUAGES
                BilingualLanguageHint.ENGLISH -> ENGLISH_FIRST_VECTOR_LANGUAGES
                BilingualLanguageHint.UNKNOWN -> FRENCH_FIRST_VECTOR_LANGUAGES
            }
        }
        var best: RankedCandidate? = null
        var bestDistance = Int.MAX_VALUE
        val distanceRows = Array(3) { IntArray(MAX_WORD_LENGTH + 1) }
        for (language in languages) {
            val dictionary = if (language == "fr") frenchDictionary else englishDictionary
            for (match in source.search(word, language)) {
                val candidate = match.word
                val frequency = dictionary.frequency(candidate)
                if (frequency < 500 || kotlin.math.abs(candidate.length - word.length) > 2 ||
                    editDistanceAtMostTwo(word, candidate, distanceRows) > 2) continue
                val ranked = RankedCandidate(candidate, frequency, 2)
                if (match.distance < bestDistance ||
                    (match.distance == bestDistance && isBetterCandidate(ranked, best))) {
                    best = ranked
                    bestDistance = match.distance
                }
            }
            if (best != null && hint != BilingualLanguageHint.UNKNOWN) break
        }
        return best?.word
    }

    private fun editDistanceAtMostTwo(source: String, target: String, rows: Array<IntArray>): Int {
        if (kotlin.math.abs(source.length - target.length) > 2) return 3
        var previousPrevious = rows[0]
        var previous = rows[1]
        var current = rows[2]
        for (j in 0..target.length) previous[j] = j
        for (i in 1..source.length) {
            current[0] = i
            for (j in 1..target.length) {
                val cost = if (source[i - 1] == target[j - 1]) 0 else 1
                var distance = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
                if (i > 1 && j > 1 && source[i - 1] == target[j - 2] && source[i - 2] == target[j - 1]) {
                    distance = minOf(distance, previousPrevious[j - 2] + 1)
                }
                current[j] = distance
            }
            val swap = previousPrevious
            previousPrevious = previous
            previous = current
            current = swap
        }
        return previous[target.length]
    }

    private fun isBetterCandidate(incoming: RankedCandidate, current: RankedCandidate?): Boolean {
        if (current == null) {
            return true
        }
        if (incoming.frequency != current.frequency) {
            return incoming.frequency > current.frequency
        }
        if (incoming.editDistance != current.editDistance) {
            return incoming.editDistance < current.editDistance
        }
        if (incoming.word.length != current.word.length) {
            return incoming.word.length < current.word.length
        }
        return incoming.word < current.word
    }

    private fun languageHint(previousWord: String?): BilingualLanguageHint {
        val normalized = normalizeWord(previousWord.orEmpty())
        if (normalized.isBlank()) {
            return BilingualLanguageHint.UNKNOWN
        }
        if (FRENCH_INDICATORS.contains(normalized)) {
            return BilingualLanguageHint.FRENCH
        }
        if (ENGLISH_INDICATORS.contains(normalized)) {
            return BilingualLanguageHint.ENGLISH
        }
        return BilingualLanguageHint.UNKNOWN
    }

    private fun ensureLoaded() {
        if (loaded) {
            return
        }

        synchronized(lock) {
            if (loaded) {
                return
            }

            frenchDictionary = loadFrequencyDictionary(frenchAssetPath).also { it.warmRestorations() }
            englishDictionary = loadFrequencyDictionary(englishAssetPath)
            misspellings = loadMisspellings(misspellingsAssetPath)
            frenchMisspellings = loadMisspellings(frenchMisspellingsAssetPath)
            correctionCache.clear()
            loaded = true
        }
    }


    private fun loadMisspellings(path: String): Map<String, String> {
        val appContext = context ?: return emptyMap()
        if (path.isEmpty()) return emptyMap()
        return try {
            val map = HashMap<String, String>(512)
            appContext.assets.open(path).bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val parts = line.split('\t')
                    if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                        map[normalizeWord(parts[0])] = parts[1].trim()
                    }
                }
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }
    private fun loadFrequencyDictionary(path: String): FrequencyDictionary {
        val appContext = context ?: return FrequencyDictionary.EMPTY
        return try {
            val map = HashMap<String, Int>(60_000)
            appContext.assets.open(path).bufferedReader().useLines { lines ->
                lines.forEach { rawLine ->
                    val line = rawLine.trim()
                    if (line.isBlank()) {
                        return@forEach
                    }

                    val parts = line.split(WHITESPACE_REGEX)
                    if (parts.isEmpty()) {
                        return@forEach
                    }

                    val (wordPart, frequencyPart) = when {
                        parts.size >= 3 && parts[0].all(Char::isDigit) -> parts[1] to parts[2]
                        parts.size >= 2 -> parts[0] to parts[1]
                        else -> parts[0] to "1"
                    }

                    val word = normalizeWord(wordPart)
                    if (word.length !in MIN_WORD_LENGTH..MAX_WORD_LENGTH || !WORD_PATTERN.matches(word)) {
                        return@forEach
                    }

                    val frequency = frequencyPart
                        .toLongOrNull()
                        ?.coerceAtLeast(1L)
                        ?.coerceAtMost(Int.MAX_VALUE.toLong())
                        ?.toInt()
                        ?: 1
                    val existing = map[word] ?: 0
                    map[word.intern()] = maxOf(existing, frequency)
                }
            }
            FrequencyDictionary(map)
        } catch (_: Exception) {
            FrequencyDictionary.EMPTY
        }
    }


    private fun normalizeWord(value: String): String {
        return value
            .trim()
            .replace('’', '\'')
            .replace('‘', '\'')
            .replace('ʼ', '\'')
            .replace('`', '\'')
            .replace('´', '\'')
            .replace('‛', '\'')
            .replace('＇', '\'')
            .lowercase(Locale.US)
    }

    companion object {
        private const val MIN_WORD_LENGTH = 2
        private const val MAX_WORD_LENGTH = 24
        private const val RESTORE_RATIO = 10

        private val COMBINING_MARKS = Regex("\\p{M}+")

        /** Letters without accents, apostrophes or hyphens: "j'ai" and "jai" share one key. */
        private fun plainKey(word: String): String =
            java.text.Normalizer.normalize(word, java.text.Normalizer.Form.NFD)
                .replace(COMBINING_MARKS, "")
                .replace("œ", "oe").replace("æ", "ae")
                .filter { it != '\'' && it != '-' }

        private val WHITESPACE_REGEX = Regex("\\s+")
        private val WORD_PATTERN = Regex("[a-zàâäæçéèêëîïôöùûüÿœ]+(?:['-][a-zàâäæçéèêëîïôöùûüÿœ]+)*")

        private val ENGLISH_ALPHABET = "abcdefghijklmnopqrstuvwxyz'".toCharArray()
        private val FRENCH_ALPHABET = "abcdefghijklmnopqrstuvwxyzàâäæçéèêëîïôöùûüÿœ'".toCharArray()
        private val FRENCH_VECTOR_LANGUAGES = arrayOf("fr")
        private val ENGLISH_VECTOR_LANGUAGES = arrayOf("en")
        private val FRENCH_FIRST_VECTOR_LANGUAGES = arrayOf("fr", "en")
        private val ENGLISH_FIRST_VECTOR_LANGUAGES = arrayOf("en", "fr")

        private val FRENCH_INDICATORS = setOf(
            "je", "tu", "il", "elle", "nous", "vous", "le", "la", "les", "un", "une", "des",
            "de", "du", "à", "au", "et", "est", "sont"
        )

        private val ENGLISH_INDICATORS = setOf(
            "i", "you", "he", "she", "we", "they", "the", "a", "an", "is", "are", "was", "were",
            "have", "has"
        )

        private fun normalizeFrequencyMap(raw: Map<String, Int>): Map<String, Int> {
            if (raw.isEmpty()) {
                return emptyMap()
            }

            val normalized = HashMap<String, Int>(raw.size)
            raw.forEach { (wordRaw, freqRaw) ->
                val word = wordRaw.trim()
                    .replace('’', '\'')
                    .replace('‘', '\'')
                    .replace('ʼ', '\'')
                    .replace('`', '\'')
                    .replace('´', '\'')
                    .replace('‛', '\'')
                    .replace('＇', '\'')
                    .lowercase(Locale.US)
                if (word.length !in MIN_WORD_LENGTH..MAX_WORD_LENGTH || !WORD_PATTERN.matches(word)) {
                    return@forEach
                }
                val frequency = freqRaw.coerceAtLeast(1)
                val existing = normalized[word] ?: 0
                normalized[word] = maxOf(existing, frequency)
            }
            return normalized
        }
    }
}
