package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class AppCorrectionsTest {
    @Test
    fun recentAppsAreMostRecentFirstWithoutDuplicates() {
        assertEquals(listOf("c", "a", "b"), noteRecentApp(listOf("a", "b", "c"), "c"))
        assertEquals(listOf("a"), noteRecentApp(emptyList(), "a"))
    }

    @Test
    fun recentAppsAreBounded() {
        val many = (1..100).map { "app$it" }
        assertEquals(40, noteRecentApp(many, "new").size)
        assertEquals("new", noteRecentApp(many, "new").first())
    }
}
