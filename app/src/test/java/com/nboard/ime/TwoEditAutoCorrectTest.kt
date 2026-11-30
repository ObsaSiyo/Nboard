package com.nboard.ime

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TwoEditAutoCorrectTest {
    private val assets = File("src/main/assets/dictionaries")
    private fun frequencies(name: String) = File(assets, name).readLines().associate { line ->
        val separator = line.lastIndexOf(' ')
        line.substring(0, separator) to line.substring(separator + 1).toLong().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    @Test fun realEnglishAndFrenchTwoEditTyposAreCorrectedWithoutRewritingWords() {
        val en = frequencies("english_50k.txt")
        val fr = frequencies("french_50k.txt")
        val english = AutoCorrect(fr, en, AutoCorrect.AutoCorrectMode.ENGLISH_ONLY)
        val french = AutoCorrect(fr, en, AutoCorrect.AutoCorrectMode.FRENCH_ONLY)

        assertEquals("different", english.correct("difernt", null))
        assertEquals("connaissance", french.correct("conaisance", null))
        assertNotEquals("different", french.correct("difernt", null))
        assertNotEquals("connaissance", english.correct("conaisance", null))
        assertNull(english.correct("different", null))
        assertNull(french.correct("connaissance", null))
        assertNull(english.correct("xxxxxxzzzz", null))
    }

    @Test fun twoEditCorrectionRecoversMostSyntheticTypos() {
        val en = frequencies("english_50k.txt")
        val engine = AutoCorrect(emptyMap(), en, AutoCorrect.AutoCorrectMode.ENGLISH_ONLY)
        val random = java.util.Random(5)
        val alpha = "abcdefghijklmnopqrstuvwxyz"
        val words = en.entries.sortedByDescending { it.value }.map { it.key }
            .filter { it.length in 7..12 && it.all { c -> c in 'a'..'z' } }.take(800)
        var total = 0
        var right = 0
        for (w in words) {
            var s = w
            repeat(2) {
                val c = s.toCharArray()
                s = when (random.nextInt(4)) {
                    0 -> { val i = 1 + random.nextInt(s.length - 2); s.removeRange(i, i + 1) }
                    1 -> { val i = random.nextInt(c.size - 1); val t = c[i]; c[i] = c[i + 1]; c[i + 1] = t; String(c) }
                    2 -> { c[1 + random.nextInt(c.size - 1)] = alpha[random.nextInt(26)]; String(c) }
                    else -> { val i = 1 + random.nextInt(s.length - 1); s.substring(0, i) + alpha[random.nextInt(26)] + s.substring(i) }
                }
            }
            if (s in en || s.length < 6) continue
            total++
            if (engine.correct(s, null) == w) right++
        }
        println("Two-edit recovery $right/$total")
        // Measured 85% at introduction; the removed vector index recovered about 60% on a comparable set.
        assertTrue("Two-edit recovery fell to $right/$total", right.toDouble() / total >= 0.75)
    }
}
