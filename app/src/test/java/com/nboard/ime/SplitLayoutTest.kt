package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitLayoutTest {
    @Test
    fun autoSplitsOnlyOnWideScreens() {
        assertFalse(splitActive(SplitMode.AUTO, 411))
        assertTrue(splitActive(SplitMode.AUTO, 840))
        assertTrue(splitActive(SplitMode.ON, 360))
        assertFalse(splitActive(SplitMode.OFF, 1200))
    }

    @Test
    fun gapSitsInTheMiddleOfLetterRows() {
        assertEquals(4, splitGapAfter(10))
        assertEquals(3, splitGapAfter(9))
        assertEquals(2, splitGapAfter(7))
        assertNull(splitGapAfter(4))
    }
}
