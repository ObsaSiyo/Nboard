package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TypingRulesTest {
    @Test fun replacementRequiresWordBoundaryAndDelimiter() {
        val shortcuts = mapOf("brb" to "be right back")
        assertEquals("brb" to "be right back", TypingRules.replacement("I'll brb", ' ', shortcuts))
        assertNull(TypingRules.replacement("abrb", ' ', shortcuts))
        assertNull(TypingRules.replacement("brb", 'x', shortcuts))
    }

    @Test fun doubleSpaceNeedsTimingWordAndCursorBoundary() {
        assertTrue(TypingRules.doubleSpace("hello ", null, false, 1200, 900, true))
        assertFalse(TypingRules.doubleSpace("hello ", 'w', false, 1200, 900, true))
        assertFalse(TypingRules.doubleSpace("hello ", null, true, 1200, 900, true))
        assertFalse(TypingRules.doubleSpace("hello ", null, false, 1700, 900, true))
        assertFalse(TypingRules.doubleSpace("hello ", null, false, 1200, 900, false))
        assertFalse(TypingRules.doubleSpace("hello. ", null, false, 1200, 900, true))
    }

    @Test fun smartPunctuationUsesNeighboringContext() {
        assertEquals("‘", TypingRules.punctuation('\'', "", 'h'))
        assertEquals("’", TypingRules.punctuation('\'', "can", 't'))
        assertEquals("“", TypingRules.punctuation('"', "hello ", 'w'))
        assertEquals("”", TypingRules.punctuation('"', "hello", null))
        assertEquals("—", TypingRules.punctuation('-', "word-", null))
        assertNull(TypingRules.punctuation('-', "word", null))
    }

    @Test fun sessionResetClearsTransientRulesButRetainsResetGeneration() {
        val session = TypingSessionState().apply {
            observedResetGeneration = 3
            lastSpaceAtMs = 100
            lastSpaceEditorSessionId = 5
            pendingReplacement = TextReplacementUndo("brb", "be right back", " ")
        }
        session.reset()
        assertEquals(3L, session.observedResetGeneration)
        assertEquals(0L, session.lastSpaceAtMs)
        assertNull(session.pendingReplacement)
    }
}
