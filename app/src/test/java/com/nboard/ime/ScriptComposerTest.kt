package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScriptComposerTest {
    /** Types jamo and returns everything committed plus the live composing text. */
    private fun type(composer: HangulComposer, keys: String): String {
        val committed = StringBuilder()
        keys.forEach { committed.append(composer.feed(it).commit) }
        return committed.toString() + composer.composing
    }

    @Test
    fun syllablesComposeAndSplitAtBoundaries() {
        assertEquals("한", type(HangulComposer(), "ㅎㅏㄴ"))
        assertEquals("한글", type(HangulComposer(), "ㅎㅏㄴㄱㅡㄹ"))
        assertEquals("하나", type(HangulComposer(), "ㅎㅏㄴㅏ"))
        assertEquals("읽", type(HangulComposer(), "ㅇㅣㄹㄱ"))
        assertEquals("일가", type(HangulComposer(), "ㅇㅣㄹㄱㅏ"))
    }

    @Test
    fun compoundVowelsAndStandaloneJamo() {
        assertEquals("과", type(HangulComposer(), "ㄱㅗㅏ"))
        assertEquals("ㅋㅋ", type(HangulComposer(), "ㅋㅋ"))
        assertEquals("ㅏ", type(HangulComposer(), "ㅏ"))
    }

    @Test
    fun backspaceUndoesOneKeyAtATime() {
        val c = HangulComposer()
        "ㅇㅣㄹㄱ".forEach { c.feed(it) }
        assertEquals("일", c.backspace())
        assertEquals("이", c.backspace())
        assertEquals("ㅇ", c.backspace())
        assertEquals("", c.backspace())
        assertNull(c.backspace())
    }

    @Test
    fun devanagariTransliteratesWords() {
        assertEquals("नमस्ते", transliterateDevanagari("namaste"))
        assertEquals("भारत", transliterateDevanagari("bhaarat"))
        assertEquals("है", transliterateDevanagari("hai"))
        assertEquals("दोस्त", transliterateDevanagari("dost"))
        assertEquals("का", transliterateDevanagari("kaa"))
    }

    @Test
    fun devanagariComposerBackspacesLatinKeys() {
        val c = DevanagariComposer()
        "kaa".forEach { c.feed(it) }
        assertEquals("क", c.backspace())
        assertEquals("क", c.backspace())
        assertEquals("", c.backspace())
        assertNull(c.backspace())
    }

    @Test
    fun composersExistOnlyForTheirPacks() {
        assertEquals(true, scriptComposerFor("community.korean.dubeolsik") is HangulComposer)
        assertEquals(true, scriptComposerFor("community.hindi.transliteration") is DevanagariComposer)
        assertNull(scriptComposerFor("builtin.qwerty.gboard"))
    }

    @Test
    fun arabicTransliterationFollowsChatAlphabetConventions() {
        assertEquals("سلام", transliterateArabic("salaam"))
        assertEquals("مرحبا", transliterateArabic("marHaba"))
        assertEquals("شكرا", transliterateArabic("shukra"))
        assertEquals("كتاب", transliterateArabic("kitaab"))
        assertEquals(true, scriptComposerFor("community.arabic.transliteration") is ArabicComposer)
    }
}
