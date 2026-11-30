package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {
    @Test
    fun forkNumbersAndMinorVersionsCompare() {
        assertTrue(isNewerRelease("v1.6.0-fork.2", "1.6.0-fork.1"))
        assertTrue(isNewerRelease("v1.7.0", "1.6.0-fork.9"))
        assertFalse(isNewerRelease("v1.6.0-fork.1", "1.6.0-fork.1"))
        assertFalse(isNewerRelease("v1.5.9", "1.6.0-fork.1"))
    }

    @Test
    fun unparsableVersionsNeverTriggerAnUpdate() {
        assertNull(parseReleaseVersion("nightly"))
        assertFalse(isNewerRelease("latest", "1.6.0-fork.1"))
        assertEquals(listOf(1, 6, 0, 1), parseReleaseVersion("v1.6.0-fork.1"))
    }
}
