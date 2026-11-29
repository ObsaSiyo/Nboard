package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PersonalDictionaryTest {
    private val data = DictionaryData(
        words = mapOf("nboard" to 3, "keyboard" to 9),
        bigrams = mapOf("my|nboard" to 2, "my|keyboard" to 1),
        trigrams = mapOf("use|my|nboard" to 1, "a|b|keyboard" to 1)
    )

    @Test
    fun normalizesLikeTheKeyboardAndRejectsJunk() {
        assertEquals("don't", normalizePersonalWord("  Don’t "))
        assertNull(normalizePersonalWord("a"))
        assertNull(normalizePersonalWord("two words"))
        assertNull(normalizePersonalWord("abc123"))
    }

    @Test
    fun removingAWordDropsItsPairsAndTriples() {
        val result = removePersonalWord(data, "nboard")
        assertEquals(setOf("keyboard"), result.words.keys)
        assertEquals(setOf("my|keyboard"), result.bigrams.keys)
        assertEquals(setOf("a|b|keyboard"), result.trigrams.keys)
    }

    @Test
    fun addedWordsOutrankTrimAndRenameMovesCount() {
        val added = addPersonalWord(data, "zorp")
        assertEquals(PERSONAL_WORD_COUNT, added.words["zorp"])
        val renamed = renamePersonalWord(added, "nboard", "nboards")
        assertNull(renamed.words["nboard"])
        assertEquals(PERSONAL_WORD_COUNT, renamed.words["nboards"])
        assertEquals(setOf("my|keyboard"), renamed.bigrams.keys)
    }

    @Test
    fun importKeepsHigherCountsAndExistingReplacements() {
        val current = data.copy(replacements = mapOf("omw" to "on my way"))
        val imported = DictionaryData(words = mapOf("keyboard" to 2, "new" to 4), replacements = mapOf("omw" to "x", "brb" to "be right back"))
        val merged = mergeImportedDictionary(current, imported)
        assertEquals(9, merged.words["keyboard"])
        assertEquals(4, merged.words["new"])
        assertEquals("on my way", merged.replacements["omw"])
        assertEquals("be right back", merged.replacements["brb"])
    }

    @Test
    fun searchFiltersAndSortsByCount() {
        assertEquals(listOf("keyboard"), personalWords(data, "KEY").map { it.first })
        assertEquals(listOf("keyboard", "nboard"), personalWords(data, "").map { it.first })
    }
}
