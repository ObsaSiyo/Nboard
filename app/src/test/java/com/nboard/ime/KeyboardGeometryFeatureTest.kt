package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardGeometryFeatureTest {
    private val portrait = KeyboardViewport(1080, 2200, bottomInset = 80, density = 3f, topInset = 60)

    private fun floating(): KeyboardGeometryState {
        val initial = reduceKeyboardGeometry(initialKeyboardGeometryState(),
            KeyboardGeometryAction.ViewportChanged(portrait)).state
        return reduceKeyboardGeometry(initial, KeyboardGeometryAction.FloatKeyboard(810, 900)).state
    }

    private fun assertInside(state: KeyboardGeometryState) {
        val r = state.rectangle
        assertTrue(r.x >= 0 && r.y >= state.viewport.topInset)
        assertTrue(r.width <= state.viewport.width && r.height <= state.viewport.usableHeight)
        assertTrue(r.x + r.width <= state.viewport.width)
        assertTrue(r.y + r.height <= state.viewport.usableHeight)
    }

    @Test fun draggingAndResizingRemainInsideAvailableViewport() {
        val first = floating()
        assertInside(first)
        val left = reduceKeyboardGeometry(first, KeyboardGeometryAction.Dragged(-5000, -5000)).state
        assertEquals(0, left.rectangle.x)
        assertEquals(portrait.topInset, left.rectangle.y)
        val right = reduceKeyboardGeometry(left, KeyboardGeometryAction.Dragged(5000, 5000)).state
        assertInside(right)
        val huge = reduceKeyboardGeometry(right, KeyboardGeometryAction.Resized(9999, 9999)).state
        assertEquals(portrait.width, huge.rectangle.width)
        assertInside(huge)
        val tiny = reduceKeyboardGeometry(huge, KeyboardGeometryAction.Resized(-9999, -9999)).state
        assertEquals(720, tiny.rectangle.width)
        assertEquals(600, tiny.rectangle.height)
        assertInside(tiny)
    }

    @Test fun rotationAndDensityChangesClampAndRestoreProportions() {
        val dragged = reduceKeyboardGeometry(floating(), KeyboardGeometryAction.Dragged(190, -120)).state
        val landscape = KeyboardViewport(2200, 1080, bottomInset = 90, density = 2f, topInset = 55)
        val rotated = reduceKeyboardGeometry(dragged, KeyboardGeometryAction.ViewportChanged(landscape)).state
        assertInside(rotated)
        assertEquals(KeyboardGeometryMode.FLOATING, rotated.mode)
        val restored = reduceKeyboardGeometry(initialKeyboardGeometryState().copy(viewport = landscape),
            KeyboardGeometryAction.Restored(savedKeyboardGeometry(dragged))).state
        assertEquals(rotated.rectangle, restored.rectangle)
        assertInside(reduceKeyboardGeometry(rotated,
            KeyboardGeometryAction.ViewportChanged(KeyboardViewport(320, 400, 45, 3f, 20))).state)
    }

    @Test fun dockingPreservesLastFloatingRectangleAndVisibilityDoesNotPersist() {
        val initial = floating()
        val hidden = reduceKeyboardGeometry(initial, KeyboardGeometryAction.VisibilityChanged(false))
        assertTrue(hidden.effects.isEmpty())
        val docked = reduceKeyboardGeometry(initial, KeyboardGeometryAction.Dock)
        assertEquals(KeyboardGeometryMode.DOCKED, docked.state.mode)
        assertFalse((docked.effects.single() as KeyboardGeometryEffect.Save).geometry.floating)
        assertEquals(initial.rectangle, docked.state.rectangle)
        val returned = reduceKeyboardGeometry(docked.state, KeyboardGeometryAction.FloatKeyboard(600, 600))
        assertEquals(initial.rectangle, returned.state.rectangle)
    }

    @Test fun expandedToolsFillSafeViewportWithoutReplacingSavedFloatingSize() {
        val base = floating()
        val persisted = savedKeyboardGeometry(base)
        val expanded = reduceKeyboardGeometry(base, KeyboardGeometryAction.ContentExpanded(true))
        assertTrue(expanded.effects.isEmpty())
        assertEquals(base.rectangle, expanded.state.rectangle)
        assertEquals(persisted, savedKeyboardGeometry(expanded.state))
        assertEquals(KeyboardRectangle(0, portrait.topInset, portrait.width,
            portrait.usableHeight - portrait.topInset), keyboardGeometryDisplayRectangle(expanded.state))

        val resized = reduceKeyboardGeometry(expanded.state, KeyboardGeometryAction.Resized(-60, 30)).state
        assertEquals(keyboardGeometryDisplayRectangle(expanded.state),
            keyboardGeometryDisplayRectangle(resized))
        val saved = (reduceKeyboardGeometry(resized, KeyboardGeometryAction.GestureFinished)
            .effects.single() as KeyboardGeometryEffect.Save).geometry
        assertEquals(savedKeyboardGeometry(resized), saved)
        val closed = reduceKeyboardGeometry(resized, KeyboardGeometryAction.ContentExpanded(false)).state
        assertEquals(resized.rectangle, keyboardGeometryDisplayRectangle(closed))
        assertEquals(saved, savedKeyboardGeometry(closed))
        assertTrue(keyboardGeometryDisplayRectangle(closed).width < portrait.width)
    }

    @Test fun persistenceRejectsInvalidFractionsAndZeroSizeViewport() {
        val corrupt = SavedKeyboardGeometry(Float.NaN, Float.POSITIVE_INFINITY, -5f, 99f, true)
        val restored = reduceKeyboardGeometry(initialKeyboardGeometryState(),
            KeyboardGeometryAction.Restored(corrupt)).state
        val measured = reduceKeyboardGeometry(restored, KeyboardGeometryAction.ViewportChanged(portrait)).state
        assertInside(measured)
        assertEquals(720, measured.rectangle.width)
        assertEquals(KeyboardGeometryMode.FLOATING, measured.mode)
    }
}
