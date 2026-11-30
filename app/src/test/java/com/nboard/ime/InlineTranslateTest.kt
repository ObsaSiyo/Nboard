package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InlineTranslateTest {
    @Test
    fun selectionWinsOtherwiseCurrentLineIsUsed() {
        assertEquals("bonjour", inlineTranslateSource("bonjour", "ignored"))
        assertEquals("how are you", inlineTranslateSource("", "earlier line\nhow are you"))
        assertNull(inlineTranslateSource(null, "done\n   "))
    }

    @Test
    fun englishAndFrenchSwap() {
        assertEquals("en" to "fr", inlineTranslateTags(KeyboardLanguageMode.ENGLISH))
        assertEquals("fr" to "en", inlineTranslateTags(KeyboardLanguageMode.FRENCH))
        assertNull(inlineTranslateTags(null))
    }
}
