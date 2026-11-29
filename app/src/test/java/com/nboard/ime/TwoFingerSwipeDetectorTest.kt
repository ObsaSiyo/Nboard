package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TwoFingerSwipeDetectorTest {
    private fun detector() = TwoFingerSwipeDetector(100f).also {
        it.pointerDown(0, 500f, 300f)
        it.pointerDown(1, 600f, 310f)
    }

    private fun TwoFingerSwipeDetector.to(ax: Float, ay: Float, bx: Float, by: Float) =
        move { id -> if (id == 0) ax to ay else bx to by }

    @Test
    fun bothFingersSlidingLeftUndoes() {
        val d = detector()
        assertNull(d.to(450f, 300f, 550f, 310f))
        assertEquals(TwoFingerSwipe.LEFT, d.to(380f, 310f, 480f, 320f))
    }

    @Test
    fun bothFingersSlidingRightRedoesOnlyOnce() {
        val d = detector()
        assertEquals(TwoFingerSwipe.RIGHT, d.to(620f, 300f, 720f, 305f))
        assertNull(d.to(800f, 300f, 900f, 305f))
    }

    @Test
    fun rolloverTapsOpposingOrVerticalMovesAreIgnored() {
        assertNull(detector().to(505f, 302f, 598f, 312f))
        assertNull(detector().to(380f, 300f, 700f, 310f))
        assertNull(detector().to(400f, 500f, 500f, 510f))
    }

    @Test
    fun oneFingerNeverTriggers() {
        val d = TwoFingerSwipeDetector(100f)
        d.pointerDown(0, 500f, 300f)
        assertNull(d.move { 100f to 300f })
    }
}
