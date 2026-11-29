package com.nboard.ime

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Quality guard rails over the real bundled dictionaries. Thresholds sit just under the current
 * measured baseline, so an engine change that makes typing worse fails here before it ships.
 */
class TypingQualityTest {
    private val dictionaries = File("src/main/assets/dictionaries")

    private fun unigrams(name: String): Map<String, Long> = HashMap<String, Long>().also { out ->
        File(dictionaries, name).forEachLine { line ->
            val parts = line.split(' ')
            if (parts.size == 2) parts[1].toLongOrNull()?.let { out[parts[0]] = it }
        }
    }

    private fun bigrams(name: String): Map<String, Map<String, Long>> =
        HashMap<String, MutableMap<String, Long>>().also { out ->
            File(dictionaries, name).forEachLine { line ->
                val parts = line.split(' ')
                if (parts.size == 3) parts[2].toLongOrNull()?.let {
                    out.getOrPut(parts[0]) { HashMap() }[parts[1]] = it
                }
            }
        }

    private val misspellings: Map<String, String> by lazy {
        File(dictionaries, "common_misspellings.txt").readLines().map { it.split('\t') }
            .filter { it.size == 2 }.associate { it[0] to it[1] }
    }

    private val frenchMisspellings: Map<String, String> by lazy {
        File(dictionaries, "common_misspellings_fr.txt").readLines().map { it.split('\t') }
            .filter { it.size == 2 }.associate { it[0] to it[1] }
    }

    private val cleanEnglishWords by lazy { File(dictionaries, "en_words.txt").readLines().toSet() }

    private fun plain(word: String) = java.text.Normalizer.normalize(word, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace("'", "").replace("-", "")

    private val englishUnigrams by lazy { unigrams("english_50k.txt") }
    private val frenchUnigrams by lazy { unigrams("french_50k.txt") }

    private fun clamp(source: Map<String, Long>) = source.mapValues { it.value.coerceAtMost(Int.MAX_VALUE.toLong()).toInt() }

    private val englishTypos = listOf(
        "teh" to "the", "adn" to "and", "taht" to "that", "wiht" to "with", "recieve" to "receive",
        "seperate" to "separate", "definately" to "definitely", "occured" to "occurred", "untill" to "until",
        "wich" to "which", "becuase" to "because", "thier" to "their", "freind" to "friend", "beleive" to "believe",
        "wierd" to "weird", "tommorow" to "tomorrow", "accomodate" to "accommodate", "goverment" to "government",
        "enviroment" to "environment", "hepl" to "help", "helo" to "hello", "wrold" to "world", "realy" to "really",
        "diffrent" to "different", "intresting" to "interesting", "beautifull" to "beautiful", "writting" to "writing",
        "comming" to "coming", "begining" to "beginning", "adress" to "address", "finaly" to "finally",
        "peice" to "piece", "thansk" to "thanks", "pleae" to "please", "shoud" to "should", "woudl" to "would",
        "abotu" to "about", "anohter" to "another", "peopel" to "people", "bussiness" to "business"
    )

    private val frenchTypos = listOf(
        "bonjur" to "bonjour", "mersi" to "merci", "toujour" to "toujours", "pourqoi" to "pourquoi",
        "beacoup" to "beaucoup", "mainenant" to "maintenant", "apres" to "après", "deja" to "déjà",
        "tres" to "très", "francais" to "français", "ecole" to "école", "probleme" to "problème",
        "different" to "différent", "interessant" to "intéressant", "eglise" to "église", "etre" to "être",
        "aujourdhui" to "aujourd'hui", "jai" to "j'ai", "vraimant" to "vraiment", "exemple" to "exemple"
    )

    private fun accuracy(engine: AutoCorrect, cases: List<Pair<String, String>>): Pair<Double, List<String>> {
        val misses = cases.filter { (typo, expected) -> (engine.correct(typo, null) ?: typo) != expected }
            .map { (typo, expected) -> "$typo→${engine.correct(typo, null)} (want $expected)" }
        return (cases.size - misses.size).toDouble() / cases.size to misses
    }

    @Test
    fun commonEnglishTyposAreCorrected() {
        val engine = AutoCorrect(frenchFrequencies = emptyMap(), englishFrequencies = clamp(englishUnigrams),
            mode = AutoCorrect.AutoCorrectMode.ENGLISH_ONLY, misspellings = misspellings)
        val (score, misses) = accuracy(engine, englishTypos)
        println("English typo accuracy ${"%.2f".format(score)} misses=$misses")
        assertTrue("English accuracy $score, misses=$misses", score >= BASELINE_ENGLISH)
    }

    @Test
    fun commonFrenchTyposAreCorrected() {
        val engine = AutoCorrect(frenchFrequencies = clamp(frenchUnigrams), englishFrequencies = emptyMap(),
            mode = AutoCorrect.AutoCorrectMode.FRENCH_ONLY, frenchMisspellings = frenchMisspellings)
        val (score, misses) = accuracy(engine, frenchTypos)
        println("French typo accuracy ${"%.2f".format(score)} misses=$misses")
        assertTrue("French accuracy $score, misses=$misses", score >= BASELINE_FRENCH)
    }

    @Test
    fun frequentCorrectWordsAreNeverChanged() {
        val engine = AutoCorrect(frenchFrequencies = clamp(frenchUnigrams), englishFrequencies = clamp(englishUnigrams),
            mode = AutoCorrect.AutoCorrectMode.BILINGUAL, misspellings = misspellings,
            frenchMisspellings = frenchMisspellings)
        val changed = (englishUnigrams.entries.sortedByDescending { it.value }.take(3_000).map { it.key } +
            frenchUnigrams.entries.sortedByDescending { it.value }.take(3_000).map { it.key })
            .filter { Regex("[a-zà-ÿœ]{2,}('[a-zà-ÿ]+)?").matches(it) }
            .filter { it !in misspellings && it !in frenchMisspellings } // intentional, covered by list tests
            .filter { engine.correct(it, null) != null }
        // Dictionary artifacts typed without accents ("etre", "etait") may be restored, but never a word the
        // user typed with accents, and never into something that is not the same word.
        val wrong = changed.filter { typed -> plain(typed) != typed || plain(engine.correct(typed, null)!!) != typed }
        assertTrue("Correct words were rewritten: ${wrong.take(20)}", wrong.isEmpty())
        assertTrue("Too many accent restorations: ${changed.size}", changed.size <= 60)
    }

    @Test
    fun misspellingListOnlyContainsNonWordsAndContractionFixes() {
        val unsafe = misspellings.filter { (typo, fix) ->
            // A real, common word must never be listed unless the fix is a contraction ("dont" -> "don't").
            val common = (englishUnigrams[typo] ?: 0L) > 5_000L || (frenchUnigrams[typo] ?: 0L) > 50_000L
            common && !fix.contains('\'')
        }
        assertTrue("Common words listed as misspellings: ${unsafe.keys}", unsafe.isEmpty())
        val unknownFixes = misspellings.values.filter { fix ->
            fix.split(' ').any { it !in englishUnigrams && it !in cleanEnglishWords && !it.contains('\'') }
        }
        assertTrue("Fixes that are not dictionary words: $unknownFixes", unknownFixes.isEmpty())
    }

    @Test
    fun frenchWordsAreNotTurnedIntoEnglishContractions() {
        val engine = AutoCorrect(frenchFrequencies = clamp(frenchUnigrams), englishFrequencies = clamp(englishUnigrams),
            mode = AutoCorrect.AutoCorrectMode.BILINGUAL, misspellings = misspellings,
            frenchMisspellings = frenchMisspellings)
        assertTrue(engine.correct("dont", null) == null)
        assertTrue(engine.correct("dont", "je") == null)
        assertTrue(engine.correct("didnt", "i") == "didn't")
        assertTrue(engine.correct("nest", null) == null)
        assertTrue(engine.correct("jen", null) == null)
        assertTrue(engine.correct("nest", "the") == null)
        assertTrue(engine.correct("nest", "je") == "n'est")
        assertTrue(engine.correct("jen", "je") == "j'en")
    }

    @Test
    fun nextWordPredictionFindsObviousContinuations() {
        val predictor = BigramPredictor(frenchUnigrams = frenchUnigrams, englishUnigrams = englishUnigrams,
            frenchBigrams = bigrams("french_bigrams.txt"), englishBigrams = bigrams("english_bigrams.txt"),
            mode = BigramPredictor.PredictionMode.ENGLISH_ONLY)
        val cases = listOf("of" to "the", "in" to "the", "to" to "the", "on" to "the", "at" to "the", "for" to "the",
            "with" to "the", "is" to "a", "it" to "is", "i" to "have", "do" to "not", "can" to "be", "will" to "be",
            "thank" to "you", "how" to "are", "what" to "is", "going" to "to", "want" to "to", "have" to "a")
        val misses = cases.filter { (previous, expected) -> expected !in predictor.predictWords("", previous) }
        val score = (cases.size - misses.size).toDouble() / cases.size
        println("English next-word hit rate ${"%.2f".format(score)} misses=$misses")
        assertTrue("Next-word hit rate $score, misses=$misses", score >= BASELINE_NEXT_WORD)
    }

    @Test
    fun prefixCompletionRanksCommonWordsFirst() {
        val predictor = BigramPredictor(frenchUnigrams = frenchUnigrams, englishUnigrams = englishUnigrams,
            frenchBigrams = emptyMap(), englishBigrams = emptyMap(),
            mode = BigramPredictor.PredictionMode.ENGLISH_ONLY)
        val cases = listOf("th" to "the", "wh" to "what", "yo" to "you", "ab" to "about", "mo" to "more")
        val misses = cases.filter { (prefix, expected) -> expected !in predictor.predictWords(prefix, null) }
        assertTrue("Prefix completions missing: $misses", misses.isEmpty())
    }

    private companion object {
        // Keep thresholds below measured results while still catching meaningful regressions.
        const val BASELINE_ENGLISH = 0.95
        const val BASELINE_FRENCH = 0.90
        const val BASELINE_NEXT_WORD = 0.94
    }
}
