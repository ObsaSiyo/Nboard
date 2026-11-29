package com.nboard.ime

import android.animation.ValueAnimator
import android.view.View
import android.view.animation.DecelerateInterpolator

/** Presentation-only timing. Input, hold, and repeat deadlines are intentionally independent. */
internal object KeyboardMotion {
    const val KEY_PRESS_MS = 55L
    const val KEY_RELEASE_MS = 70L
    const val PANEL_ENTER_MS = 120L
    const val PANEL_EXIT_MS = 90L
    const val PANEL_OFFSET_DP = 4
    const val SWIPE_TRAIL_EXIT_MS = 170L

    val easing = DecelerateInterpolator()

    fun animationsEnabled(): Boolean = ValueAnimator.areAnimatorsEnabled()

    fun press(view: View) {
        view.animate().cancel()
        if (!animationsEnabled()) {
            view.scaleX = KEY_PRESS_SCALE
            view.scaleY = KEY_PRESS_SCALE
            return
        }
        view.animate().scaleX(KEY_PRESS_SCALE).scaleY(KEY_PRESS_SCALE)
            .setInterpolator(easing).setDuration(KEY_PRESS_MS).start()
    }

    fun release(view: View) {
        view.animate().cancel()
        if (!animationsEnabled()) {
            view.scaleX = 1f
            view.scaleY = 1f
            return
        }
        view.animate().scaleX(1f).scaleY(1f)
            .setInterpolator(easing).setDuration(KEY_RELEASE_MS).start()
    }

    fun setPanelVisible(
        view: View,
        visible: Boolean,
        offsetPx: Float,
        animate: Boolean = animationsEnabled()
    ) {
        // Cancel even when alpha is 1: an in-flight hide can still own a pending end-action.
        view.animate().cancel()
        if (!animate) {
            view.visibility = if (visible) View.VISIBLE else View.GONE
            view.alpha = 1f
            view.translationY = 0f
            return
        }
        if (visible) {
            if (view.visibility == View.VISIBLE) {
                view.alpha = 1f
                view.translationY = 0f
                return
            }
            view.alpha = 0f
            view.translationY = offsetPx
            view.visibility = View.VISIBLE
            view.animate().alpha(1f).translationY(0f)
                .setInterpolator(easing).setDuration(PANEL_ENTER_MS).start()
        } else {
            if (view.visibility != View.VISIBLE) {
                view.alpha = 1f
                view.translationY = 0f
                return
            }
            view.animate().alpha(0f).translationY(offsetPx)
                .setInterpolator(easing).setDuration(PANEL_EXIT_MS)
                .withEndAction {
                    view.visibility = View.GONE
                    view.alpha = 1f
                    view.translationY = 0f
                }.start()
        }
    }

}
