package com.nboard.ime

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import kotlin.math.abs

internal enum class TwoFingerSwipe { LEFT, RIGHT }

/**
 * Recognizes two fingers travelling the same way, mostly horizontally. Rollover typing never does
 * this: thumbs land on keys and lift, they do not both slide [minTravel] together.
 */
internal class TwoFingerSwipeDetector(private val minTravel: Float) {
    private val startX = FloatArray(2)
    private val startY = FloatArray(2)
    private val ids = IntArray(2) { -1 }
    private var tracked = 0
    private var fired = false

    fun reset() {
        tracked = 0
        fired = false
        ids.fill(-1)
    }

    fun pointerDown(id: Int, x: Float, y: Float) {
        if (tracked >= 2 || fired) return
        ids[tracked] = id
        startX[tracked] = x
        startY[tracked] = y
        tracked++
    }

    /** [positions] maps pointer id to its current (x, y); returns the swipe once, when it completes. */
    fun move(positions: (Int) -> Pair<Float, Float>?): TwoFingerSwipe? {
        if (fired || tracked < 2) return null
        val a = positions(ids[0]) ?: return null
        val b = positions(ids[1]) ?: return null
        val dxA = a.first - startX[0]
        val dxB = b.first - startX[1]
        val dyA = a.second - startY[0]
        val dyB = b.second - startY[1]
        val sameDirection = dxA * dxB > 0
        val travelled = minOf(abs(dxA), abs(dxB)) >= minTravel
        val horizontal = abs(dyA) < abs(dxA) * MAX_SLOPE && abs(dyB) < abs(dxB) * MAX_SLOPE
        if (!sameDirection || !travelled || !horizontal) return null
        fired = true
        return if (dxA < 0) TwoFingerSwipe.LEFT else TwoFingerSwipe.RIGHT
    }

    private companion object { const val MAX_SLOPE = 0.6f }
}

/** Intercepts a qualifying two-finger swipe, cancelling the keys underneath it. */
internal class TwoFingerSwipeLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {
    var onSwipe: ((TwoFingerSwipe) -> Unit)? = null
    /** Gestures that begin on this view (the spacebar trackpad) keep their own two-finger meaning. */
    var excluded: View? = null
    private val detector = TwoFingerSwipeDetector(48f * resources.displayMetrics.density)
    private var consuming = false
    private var excludedGesture = false

    /** The spacebar lives outside this layout, so compare in screen coordinates rather than assuming ancestry. */
    private fun isInside(view: View, event: MotionEvent, index: Int): Boolean {
        val target = IntArray(2)
        val own = IntArray(2)
        view.getLocationOnScreen(target)
        getLocationOnScreen(own)
        val x = own[0] + event.getX(index).toInt()
        val y = own[1] + event.getY(index).toInt()
        return x in target[0] until target[0] + view.width && y in target[1] until target[1] + view.height
    }

    private fun observe(event: MotionEvent): TwoFingerSwipe? {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                detector.reset()
                consuming = false
                excludedGesture = excluded?.let { isInside(it, event, 0) } == true
                detector.pointerDown(event.getPointerId(0), event.x, event.y)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val index = event.actionIndex
                if (excluded?.let { isInside(it, event, index) } == true) excludedGesture = true
                detector.pointerDown(event.getPointerId(index), event.getX(index), event.getY(index))
            }
            MotionEvent.ACTION_MOVE -> if (!excludedGesture) return detector.move { id ->
                event.findPointerIndex(id).takeIf { it >= 0 }?.let { event.getX(it) to event.getY(it) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> detector.reset()
        }
        return null
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        val swipe = observe(event)
        if (swipe != null) {
            consuming = true
            onSwipe?.invoke(swipe)
        }
        return consuming
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (consuming && (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL)) {
            consuming = false
            detector.reset()
        }
        return consuming || super.onTouchEvent(event)
    }
}
