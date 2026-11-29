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
        "aujourdhui" to "aujourd'hui", "parceque" to "parce", "vraimant" to "vraiment", "exemple" to "exemple"
    )

    private fun accuracy(engine: AutoCorrect, cases: List<Pair<String, String>>): Pair<Double, List<String>> {
        val misses = cases.filter { (typo, expected) -> (engine.correct(typo, null) ?: typo) != expected }
            .map { (typo, expected) -> "$typo→${engine.correct(typo, null)} (want $expected)" }
        return (cases.size - misses.size).toDouble() / cases.size to misses
    }

    @Test
    fun commonEnglishTyposAreCorrected() {
        val engine = AutoCorrect(frenchFrequencies = emptyMap(), englishFrequencies = clamp(englishUnigrams),
            mode = AutoCorrect.AutoCorrectMode.ENGLISH_ONLY)
        val (score, misses) = accuracy(engine, englishTypos)
        println("English typo accuracy ${"%.2f".format(score)} misses=$misses")
        assertTrue("English accuracy $score, misses=$misses", score >= BASELINE_ENGLISH)
    }

    @Test
    fun commonFrenchTyposAreCorrected() {
        val engine = AutoCorrect(frenchFrequencies = clamp(frenchUnigrams), englishFrequencies = emptyMap(),
            mode = AutoCorrect.AutoCorrectMode.FRENCH_ONLY)
        val (score, misses) = accuracy(engine, frenchTypos)
        println("French typo accuracy ${"%.2f".format(score)} misses=$misses")
        assertTrue("French accuracy $score, misses=$misses", score >= BASELINE_FRENCH)
    }

    @Test
    fun frequentCorrectWordsAreNeverChanged() {
        val engine = AutoCorrect(frenchFrequencies = clamp(frenchUnigrams), englishFrequencies = clamp(englishUnigrams),
            mode = AutoCorrect.AutoCorrectMode.BILINGUAL)
        val changed = (englishUnigrams.entries.sortedByDescending { it.value }.take(3_000).map { it.key } +
            frenchUnigrams.entries.sortedByDescending { it.value }.take(3_000).map { it.key })
            .filter { Regex("[a-zà-ÿœ]{2,}('[a-zà-ÿ]+)?").matches(it) }
            .filter { engine.correct(it, null) != null }
        assertTrue("Correct words were rewritten: ${changed.take(20)}", changed.isEmpty())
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
        // Measured baselines; raise them as the engine improves, never lower them to hide a regression.
        // English misses today: the 50k list contains common misspellings (seperate, occured, helo, ...) as words.
        // French misses today: accent restoration (apres, deja, tres, ecole, ...) is not handled.
        const val BASELINE_ENGLISH = 0.67
        const val BASELINE_FRENCH = 0.40
        const val BASELINE_NEXT_WORD = 0.94
    }
}
