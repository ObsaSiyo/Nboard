package com.nboard.ime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyProximityTest {
    @Test fun adjacentOnEitherLayoutCounts() {
        assertTrue(KeyProximity.adjacent('q', 'w'))
        assertTrue(KeyProximity.adjacent('s', 'd'))
        assertTrue(KeyProximity.adjacent('a', 'z')) // neighbours on AZERTY row 1
        assertTrue(KeyProximity.adjacent('A', 's')) // case-insensitive
        assertTrue(KeyProximity.adjacent('g', 'b') && KeyProximity.adjacent('b', 'g'))
    }

    @Test fun distantAndUnknownKeysAreNotAdjacent() {
        assertFalse(KeyProximity.adjacent('q', 'p'))
        assertFalse(KeyProximity.adjacent('a', 'a'))
        assertFalse(KeyProximity.adjacent('é', 'e'))
    }
}
