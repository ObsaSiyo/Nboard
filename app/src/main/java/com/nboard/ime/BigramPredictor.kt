package com.nboard.ime

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import kotlin.math.ln
import java.util.LinkedHashMap
import java.util.Locale

private enum class BigramLanguageHint {
    FRENCH,
    ENGLISH,
    UNKNOWN
}

class BigramPredictor(
    private val context: Context?,
    private var mode: PredictionMode = PredictionMode.BILINGUAL,
    private val frenchUnigramAssetPath: String = "dictionaries/french_50k.txt",
    private val englishUnigramAssetPath: String = "dictionaries/english_50k.txt",
    private val frenchBigramAssetPath: String = "dictionaries/french_bigrams.txt",
    private val englishBigramAssetPath: String = "dictionaries/english_bigrams.txt",
    private val cacheCapacity: Int = 600
) {
    enum class PredictionMode {
        FRENCH_ONLY,
        ENGLISH_ONLY,
        BILINGUAL
    }

    private data class FrequencyEntry(
        val word: String,
        val frequency: Long
    )

    private data class LanguageModel(
        val unigrams: Map<String, Long>,
        val topUnigrams: List<FrequencyEntry>,
        val topUnigramsByFirst: Map<Char, List<FrequencyEntry>>,
        val bigramsByPrevious: Map<String, List<FrequencyEntry>>,
        val mappedBigrams: MappedBigramDictionary? = null
    ) {
        fun topUnigramMatches(prefix: String, limit: Int): List<FrequencyEntry> {
            val normalizedPrefix = normalizeToken(prefix)
            val source = if (normalizedPrefix.isBlank()) {
                topUnigrams
            } else {
                topUnigramsByFirst[normalizedPrefix.first()].orEmpty()
            }

            if (source.isEmpty()) {
                return emptyList()
            }

            val results = ArrayList<FrequencyEntry>(limit)
            source.forEach { entry ->
                if (results.size >= limit) {
                    return@forEach
                }
                if (normalizedPrefix.isBlank() || entry.word.startsWith(normalizedPrefix)) {
                    results.add(entry)
                }
            }
            return results
        }

        /** Most frequent words whose folded first letter is [first], with a 0..1 log-frequency prior. */
        fun swipeCandidates(first: Char, limit: Int, foldChar: (Char) -> Char, into: MutableMap<String, Float>) {
            val top = topUnigrams.firstOrNull()?.frequency ?: return
            val scale = ln(1.0 + top)
            val matches = topUnigramsByFirst.entries
                .filter { foldChar(it.key) == first }
                .flatMap { it.value.take(limit) }
                .sortedByDescending { it.frequency }
                .take(limit)
            matches.forEach { entry ->
                val prior = (ln(1.0 + entry.frequency) / scale).toFloat()
                if (prior > (into[entry.word] ?: 0f)) into[entry.word] = prior
            }
        }

        fun hasContext(previous: String): Boolean =
            mappedBigrams?.hasContext(previous) ?: bigramsByPrevious.containsKey(previous)

        fun topBigramMatches(previousWord: String, prefix: String, limit: Int): List<FrequencyEntry> {
            val previous = normalizeToken(previousWord)
            if (previous.isBlank()) {
                return emptyList()
            }

            mappedBigrams?.let { mapped ->
                return mapped.topMatches(previous, normalizeToken(prefix), limit)
                    .map { FrequencyEntry(it.first, it.second) }
            }
            val normalizedPrefix = normalizeToken(prefix)
            val source = bigramsByPrevious[previous].orEmpty()
            if (source.isEmpty()) {
                return emptyList()
            }

            val results = ArrayList<FrequencyEntry>(limit)
            source.forEach { entry ->
                if (results.size >= limit) {
                    return@forEach
                }
                if (normalizedPrefix.isBlank() || entry.word.startsWith(normalizedPrefix)) {
                    results.add(entry)
                }
            }
            return results
        }

        companion object {
            fun empty() = LanguageModel(
                unigrams = emptyMap(),
                topUnigrams = emptyList(),
                topUnigramsByFirst = emptyMap(),
                bigramsByPrevious = emptyMap()
            )
        }
    }

    private val lock = Any()

    @Volatile
    private var loaded = false

    private var frenchModel = LanguageModel.empty()
    private var englishModel = LanguageModel.empty()
    @Volatile private var contextCorrector: ((String) -> String?)? = null

    private val predictionCache = object : LinkedHashMap<String, List<String>>(cacheCapacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>): Boolean {
            return size > cacheCapacity
        }
    }

    internal constructor(
        frenchUnigrams: Map<String, Long>,
        englishUnigrams: Map<String, Long>,
        frenchBigrams: Map<String, Map<String, Long>>,
        englishBigrams: Map<String, Map<String, Long>>,
        mode: PredictionMode = PredictionMode.BILINGUAL,
        cacheCapacity: Int = 600
    ) : this(
        context = null,
        mode = mode,
        frenchUnigramAssetPath = "",
        englishUnigramAssetPath = "",
        frenchBigramAssetPath = "",
        englishBigramAssetPath = "",
        cacheCapacity = cacheCapacity
    ) {
        synchronized(lock) {
            frenchModel = buildLanguageModel(normalizeFrequencyMap(frenchUnigrams), normalizeBigramMap(frenchBigrams))
            englishModel = buildLanguageModel(normalizeFrequencyMap(englishUnigrams), normalizeBigramMap(englishBigrams))
            predictionCache.clear()
            loaded = true
        }
    }

    fun preload() {
        ensureLoaded()
    }

    /** Frees both language models; the next [preload] or prediction reloads them from assets. No-op without assets. */
    fun release() {
        if (context == null) return
        synchronized(lock) {
            frenchModel = LanguageModel.empty()
            englishModel = LanguageModel.empty()
            predictionCache.clear()
            loaded = false
        }
    }

    fun setContextCorrector(corrector: (String) -> String?) {
        contextCorrector = corrector
        invalidateCachedPredictions()
    }

    fun invalidateCachedPredictions() {
        synchronized(lock) { predictionCache.clear() }
    }

    /** Frequency-ranked swipe vocabulary for the active prediction languages; word -> 0..1 prior. */
    fun swipeCandidates(first: Char, limit: Int, foldChar: (Char) -> Char): Map<String, Float> {
        ensureLoaded()
        val result = HashMap<String, Float>()
        when (synchronized(lock) { mode }) {
            PredictionMode.FRENCH_ONLY -> frenchModel.swipeCandidates(first, limit, foldChar, result)
            PredictionMode.ENGLISH_ONLY -> englishModel.swipeCandidates(first, limit, foldChar, result)
            PredictionMode.BILINGUAL -> {
                frenchModel.swipeCandidates(first, limit, foldChar, result)
                englishModel.swipeCandidates(first, limit, foldChar, result)
            }
        }
        return result
    }

    fun setMode(newMode: PredictionMode) {
        synchronized(lock) {
            if (mode == newMode) {
                return
            }
            mode = newMode
            predictionCache.clear()
        }
    }

    fun setModeFromKeyboardMode(languageMode: KeyboardLanguageMode) {
        val resolved = when (languageMode) {
            KeyboardLanguageMode.FRENCH -> PredictionMode.FRENCH_ONLY
            KeyboardLanguageMode.ENGLISH -> PredictionMode.ENGLISH_ONLY
            KeyboardLanguageMode.BOTH -> PredictionMode.BILINGUAL
            KeyboardLanguageMode.DISABLED -> PredictionMode.BILINGUAL
        }
        setMode(resolved)
    }

    fun predictWords(currentInput: String, previousWord: String?): List<String> {
        ensureLoaded()

        val prefix = normalizeToken(currentInput)
        if (prefix.length > MAX_INPUT_LENGTH) {
            return emptyList()
        }

        val normalizedPrevious = normalizeToken(previousWord.orEmpty())
        val activeMode = synchronized(lock) { mode }
        val context = if (normalizedPrevious.length >= 6 &&
            !frenchModel.hasContext(normalizedPrevious) &&
            !englishModel.hasContext(normalizedPrevious)) {
            contextCorrector?.invoke(normalizedPrevious)?.let(::normalizeToken)?.takeIf { corrected ->
                when (activeMode) {
                    PredictionMode.FRENCH_ONLY -> frenchModel.hasContext(corrected)
                    PredictionMode.ENGLISH_ONLY -> englishModel.hasContext(corrected)
                    PredictionMode.BILINGUAL -> frenchModel.hasContext(corrected) || englishModel.hasContext(corrected)
                }
            } ?: normalizedPrevious
        } else normalizedPrevious
        val hint = languageHint(context)
        val cacheKey = "$activeMode|$hint|$normalizedPrevious|$prefix"

        synchronized(lock) {
            predictionCache[cacheKey]?.let { return it }
        }

        val predictions = when (activeMode) {
            PredictionMode.FRENCH_ONLY -> predictSingleLanguage(
                model = frenchModel,
                prefix = prefix,
                previousWord = context
            )

            PredictionMode.ENGLISH_ONLY -> predictSingleLanguage(
                model = englishModel,
                prefix = prefix,
                previousWord = context
            )

            PredictionMode.BILINGUAL -> predictBilingual(
                prefix = prefix,
                previousWord = context,
                hint = hint
            )
        }

        synchronized(lock) {
            predictionCache[cacheKey] = predictions
        }
        return predictions
    }

    private fun predictBilingual(
        prefix: String,
        previousWord: String,
        hint: BigramLanguageHint
    ): List<String> {
        return when (hint) {
            BigramLanguageHint.FRENCH -> {
                mergePredictionLists(
                    primary = predictSingleLanguage(frenchModel, prefix, previousWord),
                    secondary = predictSingleLanguage(englishModel, prefix, previousWord),
                    limit = MAX_PREDICTIONS
                )
            }

            BigramLanguageHint.ENGLISH -> {
                mergePredictionLists(
                    primary = predictSingleLanguage(englishModel, prefix, previousWord),
                    secondary = predictSingleLanguage(frenchModel, prefix, previousWord),
                    limit = MAX_PREDICTIONS
                )
            }

            BigramLanguageHint.UNKNOWN -> {
                val combinedBigram = if (previousWord.isBlank()) emptyList() else mergeByFrequency(
                    frenchModel.topBigramMatches(previousWord, prefix, MAX_LANGUAGE_CANDIDATES),
                    englishModel.topBigramMatches(previousWord, prefix, MAX_LANGUAGE_CANDIDATES),
                    MAX_PREDICTIONS
                )
                if (combinedBigram.size == MAX_PREDICTIONS) return combinedBigram
                val unigrams = mergeByFrequency(
                    frenchModel.topUnigramMatches(prefix, MAX_LANGUAGE_CANDIDATES),
                    englishModel.topUnigramMatches(prefix, MAX_LANGUAGE_CANDIDATES),
                    MAX_PREDICTIONS
                )
                mergePredictionLists(combinedBigram, unigrams, MAX_PREDICTIONS)
            }
        }
    }

    private fun predictSingleLanguage(
        model: LanguageModel,
        prefix: String,
        previousWord: String
    ): List<String> {
        if (model.unigrams.isEmpty()) {
            return emptyList()
        }

        val bigramMatches = if (previousWord.isBlank()) {
            emptyList()
        } else {
            model.topBigramMatches(previousWord, prefix, MAX_LANGUAGE_CANDIDATES)
        }

        val predictions = ArrayList<String>(MAX_PREDICTIONS)
        for (entry in bigramMatches) {
            if (predictions.size == MAX_PREDICTIONS) break
            if (entry.word != prefix && entry.word.startsWith(prefix) && entry.word !in predictions) {
                predictions.add(entry.word)
            }
        }
        if (predictions.size < MAX_PREDICTIONS) {
            for (entry in model.topUnigramMatches(prefix, MAX_LANGUAGE_CANDIDATES)) {
                if (predictions.size == MAX_PREDICTIONS) break
                if (entry.word != prefix && entry.word !in predictions) predictions.add(entry.word)
            }
        }
        return predictions
    }

    private fun mergeByFrequency(
        first: List<FrequencyEntry>,
        second: List<FrequencyEntry>,
        limit: Int
    ): List<String> {
        if (first.isEmpty() && second.isEmpty()) {
            return emptyList()
        }

        val merged = HashMap<String, Long>(first.size + second.size)
        first.forEach { entry ->
            val existing = merged[entry.word]
            if (existing == null || entry.frequency > existing) {
                merged[entry.word] = entry.frequency
            }
        }
        second.forEach { entry ->
            val existing = merged[entry.word]
            if (existing == null || entry.frequency > existing) {
                merged[entry.word] = entry.frequency
            }
        }

        return merged.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Long>> { it.value }
                    .thenBy { it.key.length }
                    .thenBy { it.key }
            )
            .map { it.key }
            .take(limit)
    }

    private fun mergePredictionLists(primary: List<String>, secondary: List<String>, limit: Int): List<String> {
        val merged = ArrayList<String>(limit)
        primary.forEach { word ->
            if (merged.size < limit && merged.none { it.equals(word, ignoreCase = true) }) {
                merged.add(word)
            }
        }
        secondary.forEach { word ->
            if (merged.size < limit && merged.none { it.equals(word, ignoreCase = true) }) {
                merged.add(word)
            }
        }
        return merged
    }

    private fun ensureLoaded() {
        if (loaded) {
            return
        }
        synchronized(lock) {
            if (loaded) {
                return
            }

            val assets = context?.assets
            if (assets == null) {
                frenchModel = LanguageModel.empty()
                englishModel = LanguageModel.empty()
                loaded = true
                return
            }

            val frenchUnigrams = loadFrequencyAsset(frenchUnigramAssetPath)
            val englishUnigrams = loadFrequencyAsset(englishUnigramAssetPath)
            val frenchBigrams = loadMappedBigramAsset(frenchBigramAssetPath)
            val englishBigrams = loadMappedBigramAsset(englishBigramAssetPath)

            frenchModel = buildLanguageModel(
                frenchUnigrams,
                if (frenchBigrams == null) loadBigramAsset(frenchBigramAssetPath) else emptyMap(),
                frenchBigrams
            )
            englishModel = buildLanguageModel(
                englishUnigrams,
                if (englishBigrams == null) loadBigramAsset(englishBigramAssetPath) else emptyMap(),
                englishBigrams
            )
            loaded = true
        }
    }

    private fun buildLanguageModel(
        unigramFrequencies: Map<String, Long>,
        bigramFrequencies: Map<String, Map<String, Long>>,
        mappedBigrams: MappedBigramDictionary? = null
    ): LanguageModel {
        if (unigramFrequencies.isEmpty() && bigramFrequencies.isEmpty() && mappedBigrams == null) {
            return LanguageModel.empty()
        }

        val topUnigrams = unigramFrequencies
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Long>> { it.value }
                    .thenBy { it.key.length }
                    .thenBy { it.key }
            )
            .map { FrequencyEntry(it.key, it.value) }

        val byFirst = HashMap<Char, MutableList<FrequencyEntry>>()
        topUnigrams.forEach { entry ->
            val first = entry.word.firstOrNull() ?: return@forEach
            byFirst.getOrPut(first) { mutableListOf() }.add(entry)
        }

        val sortedBigrams = HashMap<String, List<FrequencyEntry>>(bigramFrequencies.size)
        bigramFrequencies.forEach { (previous, nextMap) ->
            val sorted = nextMap.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, Long>> { it.value }
                        .thenBy { it.key.length }
                        .thenBy { it.key }
                )
                .map { FrequencyEntry(it.key, it.value) }
            if (sorted.isNotEmpty()) {
                sortedBigrams[previous] = sorted
            }
        }

        return LanguageModel(
            unigrams = unigramFrequencies,
            topUnigrams = topUnigrams,
            topUnigramsByFirst = byFirst.mapValues { it.value.toList() },
            bigramsByPrevious = sortedBigrams,
            mappedBigrams = mappedBigrams
        )
    }

    private fun loadFrequencyAsset(path: String): Map<String, Long> {
        if (path.isBlank()) {
            return emptyMap()
        }

        return runCatching {
            context?.assets?.open(path)?.bufferedReader()?.useLines { lines ->
                val frequencies = HashMap<String, Long>()
                lines.forEach { line ->
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) {
                        return@forEach
                    }
                    val parts = trimmed.split(WHITESPACE_REGEX)
                    if (parts.size < 2) {
                        return@forEach
                    }
                    val word = normalizeToken(parts[0])
                    val frequency = parts[1].toLongOrNull() ?: return@forEach
                    if (word.length in 1..MAX_WORD_LENGTH && frequency > 0L) {
                        frequencies[word.intern()] = maxOf(frequencies[word] ?: 0L, frequency)
                    }
                }
                frequencies
            } ?: emptyMap()
        }.getOrElse { emptyMap() }
    }

    private fun loadMappedBigramAsset(path: String): MappedBigramDictionary? {
        if (path.isBlank()) return null
        val appContext = context ?: return null
        return try {
            val target = synchronized(EXTRACTION_LOCK) {
                val directory = File(appContext.noBackupFilesDir, "bigram-dictionaries")
                if (!directory.isDirectory && !directory.mkdirs()) {
                    throw java.io.IOException("Cannot create bigram directory: $directory")
                }
                // Bump this version when packaged dictionary contents change.
                val file = File(directory, "${path.substringAfterLast('/')}.$BIGRAM_FILE_VERSION")
                if (!file.isFile || file.length() == 0L) {
                    val temporary = File.createTempFile("bigram-", ".tmp", directory)
                    try {
                        appContext.assets.open(path).use { input ->
                            FileOutputStream(temporary).use { output ->
                                input.copyTo(output)
                                output.fd.sync()
                            }
                        }
                        if (!temporary.renameTo(file)) {
                            throw java.io.IOException("Cannot install bigram dictionary: $file")
                        }
                    } finally {
                        temporary.delete()
                    }
                }
                file
            }
            RandomAccessFile(target, "r").use { file ->
                file.channel.use { channel ->
                    if (channel.size() > Int.MAX_VALUE || channel.size() == 0L) {
                        throw java.io.IOException("Invalid bigram dictionary size: $target")
                    }
                    MappedBigramDictionary(channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size()))
                }
            }
        } catch (failure: Exception) {
            Log.w(TAG, "Mapping $path failed; falling back to parsed dictionary", failure)
            null
        }
    }

    private fun loadBigramAsset(path: String): Map<String, Map<String, Long>> {
        if (path.isBlank()) {
            return emptyMap()
        }

        return runCatching {
            context?.assets?.open(path)?.bufferedReader()?.useLines { lines ->
                val bigrams = HashMap<String, MutableMap<String, Long>>()
                lines.forEach { line ->
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) {
                        return@forEach
                    }
                    val parts = trimmed.split(WHITESPACE_REGEX)
                    if (parts.size < 3) {
                        return@forEach
                    }
                    val previous = normalizeToken(parts[0])
                    val current = normalizeToken(parts[1])
                    val frequency = parts[2].toLongOrNull() ?: return@forEach
                    if (previous.length !in 1..MAX_WORD_LENGTH || current.length !in 1..MAX_WORD_LENGTH || frequency <= 0L) {
                        return@forEach
                    }
                    val currentMap = bigrams.getOrPut(previous) { HashMap() }
                    val existing = currentMap[current] ?: 0L
                    if (frequency > existing) {
                        currentMap[current] = frequency
                    }
                }
                bigrams.mapValues { it.value.toMap() }
            } ?: emptyMap()
        }.getOrElse { failure ->
            Log.e(TAG, "Loading fallback bigram dictionary $path failed", failure)
            emptyMap()
        }
    }

    private fun languageHint(previousWord: String): BigramLanguageHint {
        if (previousWord.isBlank()) {
            return BigramLanguageHint.UNKNOWN
        }

        return when {
            FRENCH_INDICATORS.contains(previousWord) -> BigramLanguageHint.FRENCH
            ENGLISH_INDICATORS.contains(previousWord) -> BigramLanguageHint.ENGLISH
            else -> BigramLanguageHint.UNKNOWN
        }
    }

    companion object {
        private const val MAX_PREDICTIONS = 3
        private const val MAX_LANGUAGE_CANDIDATES = 120
        private const val MAX_WORD_LENGTH = 32
        private val EXTRACTION_LOCK = Any()
        private const val MAX_INPUT_LENGTH = 24
        private const val TAG = "BigramPredictor"
        private const val BIGRAM_FILE_VERSION = "v1"
        private val WHITESPACE_REGEX = Regex("\\s+")

        private val FRENCH_INDICATORS = setOf(
            "je", "tu", "il", "elle", "nous", "vous", "le", "la", "les", "un", "une", "des",
            "de", "du", "à", "au", "et", "est", "sont"
        )
        private val ENGLISH_INDICATORS = setOf(
            "i", "you", "he", "she", "we", "they", "the", "a", "an", "is", "are", "was", "were",
            "have", "has"
        )

        private fun normalizeToken(raw: String): String {
            return raw.lowercase(Locale.US)
                .replace('’', '\'')
                .replace('‘', '\'')
                .replace('ʼ', '\'')
                .replace('`', '\'')
                .replace('´', '\'')
                .replace('‛', '\'')
                .replace('＇', '\'')
        }

        private fun normalizeFrequencyMap(source: Map<String, Long>): Map<String, Long> {
            val normalized = HashMap<String, Long>(source.size)
            source.forEach { (word, frequency) ->
                val token = normalizeToken(word)
                if (token.length in 1..MAX_WORD_LENGTH && frequency > 0L) {
                    val existing = normalized[token] ?: 0L
                    if (frequency > existing) {
                        normalized[token] = frequency
                    }
                }
            }
            return normalized
        }

        private fun normalizeBigramMap(source: Map<String, Map<String, Long>>): Map<String, Map<String, Long>> {
            if (source.isEmpty()) {
                return emptyMap()
            }

            val normalized = HashMap<String, MutableMap<String, Long>>()
            source.forEach { (previous, currentMap) ->
                val normalizedPrevious = normalizeToken(previous)
                if (normalizedPrevious.length !in 1..MAX_WORD_LENGTH) {
                    return@forEach
                }

                val map = normalized.getOrPut(normalizedPrevious) { HashMap() }
                currentMap.forEach { (current, frequency) ->
                    val normalizedCurrent = normalizeToken(current)
                    if (normalizedCurrent.length !in 1..MAX_WORD_LENGTH || frequency <= 0L) {
                        return@forEach
                    }
                    val existing = map[normalizedCurrent] ?: 0L
                    if (frequency > existing) {
                        map[normalizedCurrent] = frequency
                    }
                }
            }
            return normalized.mapValues { it.value.toMap() }
        }
    }
}
