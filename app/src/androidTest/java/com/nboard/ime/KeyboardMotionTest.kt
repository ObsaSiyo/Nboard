package com.nboard.ime

import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeyboardMotionTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test
    fun rapidHideThenShow_cancelsPendingHideEndAction() {
        val view = View(instrumentation.targetContext)
        instrumentation.runOnMainSync {
            view.visibility = View.VISIBLE
            KeyboardMotion.setPanelVisible(view, false, 4f, animate = true)
            KeyboardMotion.setPanelVisible(view, true, 4f, animate = true)
        }
        Thread.sleep(KeyboardMotion.PANEL_EXIT_MS + 100L)
        instrumentation.runOnMainSync {
            assertEquals(View.VISIBLE, view.visibility)
            assertEquals(1f, view.alpha, 0f)
            assertEquals(0f, view.translationY, 0f)
        }
    }

    @Test
    fun disabledMotion_settlesPanelAndKeyImmediately() {
        val view = View(instrumentation.targetContext)
        instrumentation.runOnMainSync {
            view.visibility = View.VISIBLE
            KeyboardMotion.setPanelVisible(view, false, 4f, animate = true)
            KeyboardMotion.setPanelVisible(view, false, 4f, animate = false)
            assertEquals(View.GONE, view.visibility)
            assertEquals(1f, view.alpha, 0f)
            assertEquals(0f, view.translationY, 0f)

            KeyboardMotion.setPanelVisible(view, true, 4f, animate = false)
            assertEquals(View.VISIBLE, view.visibility)
            assertEquals(1f, view.alpha, 0f)
            assertEquals(0f, view.translationY, 0f)
        }
    }
}
