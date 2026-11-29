package com.nboard.ime

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StickerTagsTest {
    @Test
    fun findsTrailingEmojiSequences() {
        assertEquals("😀", trailingEmoji("so funny 😀"))
        assertEquals("👍🏽", trailingEmoji("ok 👍🏽"))
        assertEquals("👨\u200D💻", trailingEmoji("dev 👨\u200D💻"))
        assertEquals("❤\uFE0F", trailingEmoji("love ❤\uFE0F"))
        assertEquals("🇫🇷", trailingEmoji("allez 🇫🇷"))
        assertNull(trailingEmoji("😀 then text"))
        assertNull(trailingEmoji("plain"))
        assertNull(trailingEmoji(""))
    }

    @Test
    fun matchingIgnoresSkinToneAndVariationSelectors() {
        val a = File("a.png")
        val b = File("b.png")
        val tags = mapOf("a.png" to setOf("👍"), "b.png" to setOf("❤"))
        assertEquals(listOf(a), stickersTaggedWith(tags, "👍🏽", listOf(a, b)))
        assertEquals(listOf(b), stickersTaggedWith(tags, "❤\uFE0F", listOf(a, b)))
        assertEquals(emptyList<File>(), stickersTaggedWith(tags, "😀", listOf(a, b)))
    }

    @Test
    fun deletedStickersAreNeverSuggested() {
        val tags = mapOf("gone.png" to setOf("😀"))
        assertEquals(emptyList<File>(), stickersTaggedWith(tags, "😀", emptyList()))
    }
}
