package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class LexiconFoldTest {
    @Test fun plainLowercaseAsciiIsReturnedUnchanged() {
        val word = "hello-world's"
        assertSame(word, foldWord(word))
    }

    @Test fun accentsCaseAndApostropheVariantsStillFold() {
        assertEquals("cafe", foldWord("Café"))
        assertEquals("l'ete", foldWord("l’été"))
        assertEquals("it's", foldWord("it`s"))
        assertEquals("abc", foldWord("ABC"))
    }

    @Test fun lexiconKnowsAccentedAndPlainSpellingsAndKeepsAllBuckets() {
        val lexicon = buildLexicon(listOf("café", "cafe", "été", "tree"))
        assertEquals("café", lexicon.foldedToWord[foldWord("café")])
        assertEquals("ete", foldWord("été"))
        assertEquals("été", lexicon.foldedToWord["ete"])
        assertNull(lexicon.foldedToWord["tre"])
        assertEquals(listOf("cafe", "café"), lexicon.byFirst['c'])
        assertEquals(listOf("été"), lexicon.byFirst['e'])
        assertEquals(listOf("cafe", "café"), lexicon.byPrefix2["ca"])
    }
}
