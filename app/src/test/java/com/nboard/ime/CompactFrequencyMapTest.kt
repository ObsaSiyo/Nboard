package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompactFrequencyMapTest {
    @Test fun matchesAHashMapForPresentAndAbsentKeys() {
        val source = HashMap<String, Int>()
        // Many keys with colliding low bits force long probe chains.
        for (i in 0 until 5000) source["w$i"] = i + 1
        val compact = CompactFrequencyMap(source)
        assertEquals(source.size, compact.size)
        source.forEach { (word, frequency) ->
            assertEquals(frequency, compact[word])
            assertTrue(compact.containsKey(word))
        }
        assertEquals(0, compact["missing"])
        assertFalse(compact.containsKey("missing"))
    }

    @Test fun iteratesEveryEntryExactlyOnce() {
        val source = mapOf("a" to 3, "bb" to 2, "ccc" to 1)
        val seen = HashMap<String, Int>()
        CompactFrequencyMap(source).forEachEntry { word, frequency -> assertEquals(null, seen.put(word, frequency)) }
        assertEquals(source, seen)
    }

    @Test fun emptyMapAnswersAbsentWithoutLooping() {
        val empty = CompactFrequencyMap(emptyMap())
        assertEquals(0, empty["x"])
        assertFalse(empty.containsKey("x"))
    }
}
