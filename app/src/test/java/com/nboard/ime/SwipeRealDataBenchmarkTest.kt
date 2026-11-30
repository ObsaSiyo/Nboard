package com.nboard.ime

import java.io.File
import java.text.Normalizer
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Decodes real human swipes from the MIT-licensed FUTO swipe dataset (https://huggingface.co/datasets/futo-org/swipe.futo.org).
 * Set NBOARD_SWIPE_TSV to a file of `word<TAB>row pitch<TAB>x,y;x,y;...` rows in key units (see tools/swipe-benchmark/prepare.py).
 * Skipped when the variable is unset, so the regular unit-test run never needs the download.
 */
class SwipeRealDataBenchmarkTest {
    // FUTO's QWERTY: rows start at 0, 0.5 and 1.5 key widths; the row pitch depends on the contributor's screen.
    private val centersByPitch = java.util.concurrent.ConcurrentHashMap<Int, Map<Char, SwipePoint>>()
    private fun centers(pitch: Float): Map<Char, SwipePoint> = centersByPitch.getOrPut((pitch * 100).toInt()) {
        buildMap {
            listOf("qwertyuiop" to 0f, "asdfghjkl" to 0.5f, "zxcvbnm" to 1.5f).forEachIndexed { row, (letters, offset) ->
                letters.forEachIndexed { index, char -> put(char, SwipePoint(index + offset, row * pitch)) }
            }
        }
    }

    private fun fold(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    private fun lexicon(): Map<String, Long> {
        val directory = File(System.getProperty("user.dir") ?: ".")
        val file = sequenceOf(
            directory.resolve("app/src/main/assets/dictionaries/english_50k.txt"),
            directory.resolve("src/main/assets/dictionaries/english_50k.txt")
        ).first(File::isFile)
        return file.useLines { lines ->
            lines.mapNotNull { line ->
                val parts = line.split(' ')
                if (parts.size == 2 && parts[0].length >= 2 && parts[0].all(Char::isLetter)) parts[0] to parts[1].toLong() else null
            }.toMap()
        }
    }

    private fun nearestKey(point: SwipePoint, centers: Map<Char, SwipePoint>) = centers.minByOrNull { (_, c) ->
        (c.x - point.x) * (c.x - point.x) + (c.y - point.y) * (c.y - point.y)
    }!!.key

    private class Swipe(val target: String, val pitch: Float, val trace: List<SwipePoint>)

    private fun evaluate(
        swipes: List<Swipe>, predictor: BigramPredictor,
        weights: SwipeScoreWeights, priorWeight: Float, startRadius: Float = SWIPE_START_RADIUS
    ): Pair<Double, Double> {
        val perFirst = java.util.concurrent.ConcurrentHashMap<Char, Pair<Map<String, Float>, Map<String, String>>>()
        val hits = swipes.parallelStream().map { swipe ->
            val centers = centers(swipe.pitch)
            val letters = swipeStartLetters(swipe.trace.first(), centers, 1f, startRadius)
            val prior = HashMap<String, Float>(); val byFolded = HashMap<String, String>()
            for (letter in letters) {
                val (p, b) = perFirst.getOrPut(letter) {
                    val p = predictor.swipeCandidates(letter, SWIPE_FREQUENT_SCAN_LIMIT) { fold(it.toString()).first() }
                    p to p.keys.associateBy(::fold)
                }
                prior.putAll(p); byFolded.putAll(b)
            }
            val ranked = rankSwipeGeometryCandidates(swipe.trace, byFolded.keys, centers, 1f, weights = weights)
                .sortedBy { it.score - priorWeight * (prior[byFolded[it.word]] ?: 0f) }
            (if (ranked.firstOrNull()?.word == swipe.target) 1 else 0) to (if (ranked.take(3).any { it.word == swipe.target }) 1 else 0)
        }.toList()
        return hits.sumOf { it.first }.toDouble() / swipes.size to hits.sumOf { it.second }.toDouble() / swipes.size
    }

    @Test
    fun realHumanSwipesAreDecoded() {
        val path = System.getenv("NBOARD_SWIPE_TSV")
        assumeTrue("NBOARD_SWIPE_TSV not set", path != null && File(path).isFile)
        val words = lexicon()
        val predictor = BigramPredictor(
            frenchUnigrams = emptyMap(), englishUnigrams = words,
            frenchBigrams = emptyMap(), englishBigrams = emptyMap()
        )
        val limit = System.getenv("NBOARD_SWIPE_LIMIT")?.toIntOrNull() ?: 1200
        val all = File(path!!).useLines { lines ->
            lines.mapNotNull { line ->
                val (word, pitch, raw) = line.split('\t')
                val trace = raw.split(';').map { it.split(',').let { p -> SwipePoint(p[0].toFloat(), p[1].toFloat()) } }
                Swipe(fold(word), pitch.toFloat(), trace).takeIf { it.target in words && trace.size >= 2 }
            }.toList()
        }
        // Disjoint halves: tune on the first, report on the second so the number is not fitted to itself.
        val tune = all.take(limit)
        val held = all.drop(limit).take(limit)
        val sweep = System.getenv("NBOARD_SWIPE_SWEEP") == "1"
        val base = SwipeScoreWeights()
        val prior = SWIPE_FREQUENCY_PRIOR_WEIGHT
        val configs = listOf("default" to (base to prior))
        // The service only commits a geometry match that clears these gates (otherwise it falls back to token matching).
        var accepted = 0; var acceptedRight = 0
        for (swipe in held) {
            val centers = centers(swipe.pitch)
            val prior2 = HashMap<String, Float>(); val byFolded2 = HashMap<String, String>()
            for (letter in swipeStartLetters(swipe.trace.first(), centers, 1f)) {
                val p = predictor.swipeCandidates(letter, SWIPE_FREQUENT_SCAN_LIMIT) { fold(it.toString()).first() }
                prior2.putAll(p); p.keys.forEach { byFolded2[fold(it)] = it }
            }
            val ranked = rankSwipeGeometryCandidates(swipe.trace, byFolded2.keys, centers, 1f)
                .map { it to it.score - prior * (prior2[byFolded2[it.word]] ?: 0f) }.sortedBy { it.second }.take(2)
            val best = ranked.firstOrNull() ?: continue
            val margin = (ranked.getOrNull(1)?.second ?: Float.POSITIVE_INFINITY) - best.second
            if (best.first.score <= SWIPE_GEOMETRY_CONFIDENT_SCORE ||
                (best.first.score <= SWIPE_GEOMETRY_FALLBACK_SCORE && margin >= SWIPE_GEOMETRY_MIN_MARGIN)) {
                accepted++; if (best.first.word == swipe.target) acceptedRight++
            }
        }
        println("SWIPE_REAL gate accepted=%.4f acceptedCorrect=%.4f".format(accepted.toDouble() / held.size, acceptedRight.toDouble() / maxOf(accepted, 1)))
        // Where do the misses come from: wrong first key, target never offered, rejected by the endpoint test, or simply out-ranked?
        var wrongFirst = 0; var notOffered = 0; var rejected = 0; var outranked = 0; var ok = 0
        val examples = ArrayList<String>()
        for (swipe in held) {
            val centers = centers(swipe.pitch)
            val first = nearestKey(swipe.trace.first(), centers)
            if (first != swipe.target[0]) { wrongFirst++; continue }
            val prior = predictor.swipeCandidates(first, SWIPE_FREQUENT_SCAN_LIMIT) { fold(it.toString()).first() }
            val byFolded = prior.keys.associateBy(::fold)
            if (swipe.target !in byFolded) { notOffered++; continue }
            val ranked = rankSwipeGeometryCandidates(swipe.trace, byFolded.keys, centers, 1f)
                .sortedBy { it.score - SWIPE_FREQUENCY_PRIOR_WEIGHT * (prior[byFolded[it.word]] ?: 0f) }
            when {
                ranked.none { it.word == swipe.target } -> rejected++
                ranked.first().word == swipe.target -> ok++
                else -> { outranked++; if (examples.size < 25) examples.add("${swipe.target}->${ranked.first().word}") }
            }
        }
        println("SWIPE_REAL misses wrongFirstKey=$wrongFirst notOffered=$notOffered endpointRejected=$rejected outranked=$outranked ok=$ok of ${held.size}")
        println("SWIPE_REAL examples $examples")
        var report = 0.0
        for ((name, config) in configs) {
            val started = System.nanoTime()
            val (t1, t3) = evaluate(tune, predictor, config.first, config.second)
            val (h1, h3) = if (name == "default" || sweep) evaluate(held, predictor, config.first, config.second) else 0.0 to 0.0
            if (name == "default") report = h1
            println("SWIPE_REAL %-12s tune top1=%.4f top3=%.4f | held top1=%.4f top3=%.4f | %d ms".format(
                name, t1, t3, h1, h3, (System.nanoTime() - started) / 1_000_000))
        }
        assertTrue("decoded nothing", all.isNotEmpty() && report > 0.0)
    }
}
