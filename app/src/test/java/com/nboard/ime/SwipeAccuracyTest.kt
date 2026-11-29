package com.nboard.ime

import java.io.File
import java.text.Normalizer
import kotlin.math.ln
import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Test

/** Deterministic noisy-finger simulation over the bundled English frequency list. */
class SwipeAccuracyTest {
    private val rows = listOf("qwertyuiop" to 0f, "asdfghjkl" to 0.25f, "zxcvbnm" to 0.75f)
    private val centers: Map<Char, SwipePoint> = buildMap {
        rows.forEachIndexed { rowIndex, (letters, offset) ->
            letters.forEachIndexed { index, char -> put(char, SwipePoint(index + offset, rowIndex * 1.25f)) }
        }
    }

    private fun noisySwipe(word: String, random: Random, sigma: Float = 0.22f): List<SwipePoint> {
        val waypoints = word.fold(ArrayList<Char>()) { acc, char -> acc.also { if (it.lastOrNull() != char) it.add(char) } }
            .map { char ->
                val center = centers.getValue(char)
                SwipePoint(center.x + gaussian(random) * sigma, center.y + gaussian(random) * sigma)
            }
        val dense = ArrayList<SwipePoint>()
        for (index in 1 until waypoints.size) {
            for (step in 0 until 8) {
                val t = step / 8f
                dense.add(SwipePoint(
                    waypoints[index - 1].x + (waypoints[index].x - waypoints[index - 1].x) * t,
                    waypoints[index - 1].y + (waypoints[index].y - waypoints[index - 1].y) * t
                ))
            }
        }
        dense.add(waypoints.last())
        // Real fingers cut corners: smooth interior samples while keeping the endpoints.
        return dense.mapIndexed { index, point ->
            if (index == 0 || index == dense.lastIndex) point else SwipePoint(
                (dense[index - 1].x + point.x + dense[index + 1].x) / 3f,
                (dense[index - 1].y + point.y + dense[index + 1].y) / 3f
            )
        }
    }

    private fun gaussian(random: Random): Float {
        val u = random.nextDouble().coerceAtLeast(1e-9)
        val v = random.nextDouble()
        return (kotlin.math.sqrt(-2.0 * ln(u)) * kotlin.math.cos(2.0 * Math.PI * v)).toFloat()
    }

    private fun lexicon(name: String): List<Pair<String, Long>> {
        val directory = File(System.getProperty("user.dir") ?: ".")
        val file = sequenceOf(
            directory.resolve("app/src/main/assets/dictionaries/$name"),
            directory.resolve("src/main/assets/dictionaries/$name")
        ).first(File::isFile)
        return file.useLines { lines ->
            lines.mapNotNull { line ->
                val parts = line.split(' ')
                if (parts.size == 2 && parts[0].length >= 2 && parts[0].all(Char::isLetter)) parts[0] to parts[1].toLong() else null
            }.toList()
        }
    }

    private fun fold(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    private fun accuracy(name: String, sigma: Float): Double {
        val words = lexicon(name)
        val predictor = BigramPredictor(
            frenchUnigrams = if (name.startsWith("french")) words.toMap() else emptyMap(),
            englishUnigrams = if (name.startsWith("english")) words.toMap() else emptyMap(),
            frenchBigrams = emptyMap(),
            englishBigrams = emptyMap()
        )
        val random = Random(7)
        var total = 0
        var correct = 0
        for ((target, _) in words.drop(20).take(1_500)) {
            val folded = fold(target)
            if (folded.length !in 3..9 || folded.toSet().size < 3 || !folded.all { it in 'a'..'z' }) continue
            val trace = noisySwipe(folded, random, sigma)
            val prior = predictor.swipeCandidates(folded[0], SWIPE_FREQUENT_SCAN_LIMIT) { fold(it.toString()).first() }
            val byFolded = prior.keys.associateBy(::fold)
            val best = rankSwipeGeometryCandidates(trace, byFolded.keys, centers, 1f)
                .minByOrNull { it.score - SWIPE_FREQUENCY_PRIOR_WEIGHT * prior.getValue(byFolded.getValue(it.word)) }
            total++
            if (best?.word == folded) correct++
        }
        return correct.toDouble() / total
    }

    @Test
    fun englishSwipesAreDecodedReliablyAcrossFingerNoise() {
        val careful = accuracy("english_50k.txt", 0.22f)
        val sloppy = accuracy("english_50k.txt", 0.35f)
        println("SWIPE_ACCURACY english careful=$careful sloppy=$sloppy")
        assertTrue("careful $careful", careful >= 0.95)
        assertTrue("sloppy $sloppy", sloppy >= 0.88)
    }

    @Test
    fun accentedFrenchSwipesUseFoldedKeysAndFrequencyPrior() {
        val careful = accuracy("french_50k.txt", 0.22f)
        println("SWIPE_ACCURACY french careful=$careful")
        assertTrue("french $careful", careful >= 0.89)
    }
}
