package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyHeightTest {
    @Test
    fun systemTextEnlargesKeysButNeverShrinksOrRunsAway() {
        assertEquals(1f, keyHeightScale(0.85f, 100), 0.001f)
        assertEquals(1.3f, keyHeightScale(1.3f, 100), 0.001f)
        assertEquals(1.5f, keyHeightScale(2.0f, 100), 0.001f)
    }

    @Test
    fun userSizeMultipliesOnTop() {
        assertEquals(0.85f, keyHeightScale(1f, 85), 0.001f)
        assertEquals(1.5f * 1.3f, keyHeightScale(1.5f, 130), 0.001f)
    }
}
