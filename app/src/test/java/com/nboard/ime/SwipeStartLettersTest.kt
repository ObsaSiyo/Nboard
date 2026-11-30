package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeStartLettersTest {
    private val keys = mapOf('q' to SwipePoint(0f, 0f), 'w' to SwipePoint(1f, 0f), 'a' to SwipePoint(0.5f, 1.3f), 's' to SwipePoint(1.5f, 1.3f))

    @Test fun fingerBetweenKeysOffersBothNeighboursNearestFirst() {
        val letters = swipeStartLetters(SwipePoint(0.55f, 0f), keys, 1f)
        assertEquals(listOf('w', 'q'), letters)
    }

    @Test fun keysFartherThanTheRadiusAreExcludedButTheNearestAlwaysStays() {
        assertEquals(listOf('q'), swipeStartLetters(SwipePoint(-0.1f, 0f), keys, 1f, radius = 0.5f))
        assertTrue('s' !in swipeStartLetters(SwipePoint(0f, 0f), keys, 1f))
        assertEquals(listOf('s'), swipeStartLetters(SwipePoint(5f, 5f), keys, 1f))
    }
}
