package com.nboard.ime

import java.io.File
import java.util.PriorityQueue
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VectorAutoCorrectTest {
    private val assets = File("src/main/assets/dictionaries")
    private fun frequencies(name: String) = File(assets, name).readLines().associate { line ->
        val separator = line.lastIndexOf(' ')
        line.substring(0, separator) to line.substring(separator + 1).toInt()
    }

    // Executes the same 512-bit Hamming top-32 search over real words without Android native code on the JVM.
    private class RealDictionarySearch(private val english: Set<String>, private val french: Set<String>) : VectorCandidates {
        override fun search(word: String, language: String): List<VectorCandidate> {
            val query = CharacterVector.encode(word)
            val nearest = PriorityQueue<VectorCandidate>(compareByDescending<VectorCandidate> { it.distance })
            for (candidate in if (language == "fr") french else english) {
                if (kotlin.math.abs(candidate.length - word.length) > 2) continue
                val bits = CharacterVector.encode(candidate)
                var distance = 0
                for (i in query.indices) distance += Integer.bitCount((query[i].toInt() xor bits[i].toInt()) and 255)
                if (nearest.size < 32) nearest.add(VectorCandidate(candidate, distance))
                else if (distance < nearest.peek().distance) {
                    nearest.remove()
                    nearest.add(VectorCandidate(candidate, distance))
                }
            }
            return nearest.sortedBy { it.distance }
        }
    }

    @Test fun portableUtf8FeaturesAgreeWithIndexGenerator() {
        val expected = "40028000001008000010000000010000002000000000400000000000002000000000000000010000000001000000400800000000000000000000000000000004"
        assertArrayEquals(expected.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), CharacterVector.encode("école"))
    }

    @Test fun realEnglishAndFrenchTwoEditTyposGainCorrectionsWithoutRewritingWords() {
        val en = frequencies("english_50k.txt")
        val fr = frequencies("french_50k.txt")
        val source = RealDictionarySearch(en.keys, fr.keys)
        val english = AutoCorrect(fr, en, AutoCorrect.AutoCorrectMode.ENGLISH_ONLY, vectorCandidates = source)
        val french = AutoCorrect(fr, en, AutoCorrect.AutoCorrectMode.FRENCH_ONLY, vectorCandidates = source)
        val baseline = AutoCorrect(fr, en, AutoCorrect.AutoCorrectMode.ENGLISH_ONLY)

        assertTrue(source.search("difernt", "en").any { it.word == "different" })
        assertTrue(source.search("conaisance", "fr").any { it.word == "connaissance" })
        assertNotEquals("different", baseline.correct("difernt", null))
        assertEquals("different", english.correct("difernt", null))
        assertEquals("connaissance", french.correct("conaisance", null))
        assertNotEquals("different", french.correct("difernt", null))
        assertNotEquals("connaissance", english.correct("conaisance", null))
        assertNull(english.correct("different", null))
        assertNull(french.correct("connaissance", null))
        assertNull(english.correct("xxxxxxzzzz", null))
    }
}
