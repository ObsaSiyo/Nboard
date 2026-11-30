package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random

class CompactTrieTest {
    private val alphabet = "abcdefghijklmnopqrstuvwxyzàâäæçéèêëîïôöùûüÿœ'".toCharArray()

    private fun dictionary(file: String, limit: Int): Map<String, Int> {
        val map = LinkedHashMap<String, Int>()
        File("src/main/assets/dictionaries/$file").useLines { lines ->
            lines.take(limit).forEach { line ->
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size >= 2) map[parts[0].lowercase()] = parts[1].toLong().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            }
        }
        return map
    }

    /** The generate-every-variant approach the trie replaces, kept here as the specification. */
    private fun referenceBest(word: String, dict: Map<String, Int>): String? {
        val edits = LinkedHashSet<String>()
        for (i in word.indices) word.removeRange(i, i + 1).takeIf { it.length >= 2 }?.let(edits::add)
        for (i in 0 until word.length - 1) {
            if (word[i] == word[i + 1]) continue
            val c = word.toCharArray(); c[i] = word[i + 1]; c[i + 1] = word[i]; edits.add(String(c))
        }
        for (i in word.indices) for (l in alphabet) if (l != word[i]) {
            val c = word.toCharArray(); c[i] = l; edits.add(String(c))
        }
        for (i in 0..word.length) for (l in alphabet) edits.add(word.substring(0, i) + l + word.substring(i))
        return edits.filter { (dict[it] ?: 0) > 0 && it.length <= 24 }
            .minWithOrNull(compareBy<String>({ -(dict[it] ?: 0) }, { it.length }, { it }))
    }

    private fun trieBest(trie: CompactTrie, word: String): String? {
        var bestNode = -1; var bestFreq = 0; var bestLen = 0
        trie.forEachEditOne(word, 2, 24, { it in alphabet }) { node, freq, len, _, _, _ ->
            val better = bestNode < 0 || freq > bestFreq || (freq == bestFreq && (len < bestLen ||
                (len == bestLen && node != bestNode && trie.wordAt(node) < trie.wordAt(bestNode))))
            if (better) { bestNode = node; bestFreq = freq; bestLen = len }
        }
        return if (bestNode < 0) null else trie.wordAt(bestNode)
    }

    @Test fun lookupAndEnumerationMatchTheSource() {
        val dict = mapOf("a" to 1, "ab" to 5, "abc" to 2, "b" to 9, "été" to 4)
        val trie = CompactTrie.build(dict)
        assertEquals(dict.size, trie.size)
        dict.forEach { (w, f) -> assertEquals(f, trie.frequency(w)) }
        assertEquals(0, trie.frequency("abcd"))
        assertFalse(trie.contains(""))
        val seen = HashMap<String, Int>()
        trie.forEachWord { w, f -> seen[w] = f }
        assertEquals(dict, seen)
        assertTrue(CompactTrie.EMPTY.size == 0 && !CompactTrie.EMPTY.contains("a"))
    }

    @Test fun bestOneEditCorrectionMatchesGeneratingEveryVariant() {
        val dict = dictionary("english_50k.txt", 20_000) + dictionary("french_50k.txt", 20_000)
        val trie = CompactTrie.build(dict)
        val random = Random(7)
        val words = dict.keys.toList()
        var checked = 0
        repeat(1500) {
            var w = words[random.nextInt(words.size)]
            if (w.length < 3) return@repeat
            val c = w.toCharArray()
            when (random.nextInt(4)) {
                0 -> w = w.removeRange(1, 2)
                1 -> { val i = random.nextInt(w.length - 1); val t = c[i]; c[i] = c[i + 1]; c[i + 1] = t; w = String(c) }
                2 -> { c[random.nextInt(c.size)] = alphabet[random.nextInt(alphabet.size)]; w = String(c) }
                else -> w = w.substring(0, 1) + alphabet[random.nextInt(alphabet.size)] + w.substring(1)
            }
            if (w.length < 2 || w.length > 23) return@repeat
            assertEquals("for '$w'", referenceBest(w, dict), trieBest(trie, w))
            checked++
        }
        assertTrue(checked > 1000)
    }

    /** Optimal string alignment distance: insert, delete, replace and adjacent swap each cost one. */
    private fun osa(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }

    @Test fun withinSearchFindsExactlyTheWordsWithinTheDistance() {
        val dict = dictionary("english_50k.txt", 20_000)
        val trie = CompactTrie.build(dict)
        val random = Random(21)
        val words = dict.keys.toList()
        repeat(120) {
            var w = words[random.nextInt(words.size)]
            repeat(random.nextInt(3)) {
                val c = w.toCharArray()
                if (c.size < 3) return@repeat
                when (random.nextInt(3)) {
                    0 -> w = w.removeRange(1, 2)
                    1 -> { val i = random.nextInt(c.size - 1); val t = c[i]; c[i] = c[i + 1]; c[i + 1] = t; w = String(c) }
                    else -> { c[random.nextInt(c.size)] = alphabet[random.nextInt(26)]; w = String(c) }
                }
            }
            val expected = dict.keys.filter { osa(w, it) <= 2 }.associateWith { osa(w, it) }
            val found = HashMap<String, Int>()
            trie.forEachWithin(w, 2) { node, _, _, distance -> found[trie.wordAt(node)] = distance }
            assertEquals("for '$w'", expected, found)
        }
    }
}
