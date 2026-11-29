package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class EmojiExtrasTest {
    @Test
    fun tonesApplyToPeopleAndHandsOnly() {
        assertEquals("👍🏽", applySkinTone("👍", SkinTone.MEDIUM))
        assertEquals("😀", applySkinTone("😀", SkinTone.DARK))
        assertEquals("👍", applySkinTone("👍", SkinTone.DEFAULT))
    }

    @Test
    fun existingTonesAndVariationSelectorsAreRespected() {
        assertEquals("👍🏿", applySkinTone("👍🏿", SkinTone.LIGHT))
        assertEquals("✌🏻\uFE0F".replace("\uFE0F", ""), applySkinTone("✌", SkinTone.LIGHT))
        assertEquals("☝🏼", applySkinTone("☝\uFE0F", SkinTone.MEDIUM_LIGHT))
    }

    @Test
    fun zwjSequencesToneEachPerson() {
        assertEquals("👩🏽\u200D💻", applySkinTone("👩\u200D💻", SkinTone.MEDIUM))
    }

    @Test
    fun kaomojiMatchByKeyword() {
        assertEquals(true, matchingKaomoji("shrug").contains("¯\\_(ツ)_/¯"))
        assertEquals(emptyList<String>(), matchingKaomoji(""))
        assertEquals(kaomojiCatalog.size, matchingKaomoji("kaomoji").size)
    }
}
