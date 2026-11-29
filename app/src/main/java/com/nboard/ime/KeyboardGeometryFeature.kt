package com.nboard.ime

import kotlin.math.roundToInt

internal enum class KeyboardGeometryMode { DOCKED, FLOATING }

/** Coordinates are physical pixels within the IME window, excluding the system-bar safe area. */
internal data class KeyboardViewport(
    val width: Int,
    val height: Int,
    val bottomInset: Int = 0,
    val density: Float = 1f,
    val topInset: Int = 0
) {
    val usableHeight: Int get() = (height - bottomInset).coerceAtLeast(0)
}

internal data class KeyboardRectangle(val x: Int, val y: Int, val width: Int, val height: Int)

/** Relative coordinates survive rotation and display-size changes; no editor content is stored. */
internal data class SavedKeyboardGeometry(
    val xFraction: Float,
    val yFraction: Float,
    val widthFraction: Float,
    val heightFraction: Float,
    val floating: Boolean
)

internal data class KeyboardGeometryState(
    val mode: KeyboardGeometryMode = KeyboardGeometryMode.DOCKED,
    val viewport: KeyboardViewport = KeyboardViewport(0, 0),
    val rectangle: KeyboardRectangle = KeyboardRectangle(0, 0, 0, 0),
    val visible: Boolean = false,
    val contentExpanded: Boolean = false,
    val pendingSaved: SavedKeyboardGeometry? = null
)

internal fun initialKeyboardGeometryState(): KeyboardGeometryState = KeyboardGeometryState()

internal sealed interface KeyboardGeometryAction {
    data class ViewportChanged(val viewport: KeyboardViewport) : KeyboardGeometryAction
    data class Restored(val saved: SavedKeyboardGeometry?) : KeyboardGeometryAction
    data class VisibilityChanged(val visible: Boolean) : KeyboardGeometryAction
    data class ContentExpanded(val expanded: Boolean) : KeyboardGeometryAction
    data class FloatKeyboard(val preferredWidth: Int, val preferredHeight: Int) : KeyboardGeometryAction
    data class Dragged(val dx: Int, val dy: Int) : KeyboardGeometryAction
    data class Resized(val dw: Int, val dh: Int) : KeyboardGeometryAction
    data object GestureFinished : KeyboardGeometryAction
    data object Dock : KeyboardGeometryAction
}

internal sealed interface KeyboardGeometryEffect {
    data class Save(val geometry: SavedKeyboardGeometry) : KeyboardGeometryEffect
}

private fun viewportRect(viewport: KeyboardViewport, rect: KeyboardRectangle): KeyboardRectangle {
    val availableWidth = viewport.width.coerceAtLeast(0)
    val availableHeight = viewport.usableHeight
    val density = viewport.density.takeIf { it.isFinite() && it > 0f } ?: 1f
    val width = rect.width.coerceIn(minOf(availableWidth, (240f * density).roundToInt()), availableWidth)
    val usableBelowTop = (availableHeight - viewport.topInset.coerceAtLeast(0)).coerceAtLeast(0)
    val height = rect.height.coerceIn(minOf(usableBelowTop, (200f * density).roundToInt()), usableBelowTop)
    return KeyboardRectangle(
        rect.x.coerceIn(0, availableWidth - width),
        rect.y.coerceIn(viewport.topInset.coerceIn(0, availableHeight - height), availableHeight - height),
        width, height
    )
}

/** Expansion changes only the presentation; the drag/resize and persisted rectangle stay independent. */
internal fun keyboardGeometryDisplayRectangle(state: KeyboardGeometryState): KeyboardRectangle =
    if (state.mode == KeyboardGeometryMode.FLOATING && state.contentExpanded) {
        val v = state.viewport
        val top = v.topInset.coerceIn(0, v.usableHeight)
        KeyboardRectangle(0, top, v.width.coerceAtLeast(0), v.usableHeight - top)
    } else state.rectangle

internal fun savedKeyboardGeometry(state: KeyboardGeometryState): SavedKeyboardGeometry {
    val v = state.viewport
    val r = state.rectangle
    return SavedKeyboardGeometry(
        r.x.toFloat() / v.width.coerceAtLeast(1),
        r.y.toFloat() / v.usableHeight.coerceAtLeast(1),
        r.width.toFloat() / v.width.coerceAtLeast(1),
        r.height.toFloat() / v.usableHeight.coerceAtLeast(1),
        state.mode == KeyboardGeometryMode.FLOATING
    )
}

private fun normalized(value: Float): Float = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

private fun restoreRect(saved: SavedKeyboardGeometry, v: KeyboardViewport) = viewportRect(v,
    KeyboardRectangle(
        (normalized(saved.xFraction) * v.width).roundToInt(),
        (normalized(saved.yFraction) * v.usableHeight).roundToInt(),
        (normalized(saved.widthFraction) * v.width).roundToInt(),
        (normalized(saved.heightFraction) * v.usableHeight).roundToInt()
    )
)

internal fun reduceKeyboardGeometry(
    state: KeyboardGeometryState,
    action: KeyboardGeometryAction
): FeatureTransition<KeyboardGeometryState, KeyboardGeometryEffect> {
    val next = when (action) {
        is KeyboardGeometryAction.ViewportChanged -> {
            val previous = state.viewport
            val rect = when {
                state.pendingSaved != null -> restoreRect(state.pendingSaved, action.viewport)
                previous.width > 0 && previous.usableHeight > 0 ->
                    restoreRect(savedKeyboardGeometry(state), action.viewport)
                state.rectangle.width > 0 -> viewportRect(action.viewport, state.rectangle)
                else -> state.rectangle
            }
            state.copy(viewport = action.viewport, rectangle = rect, pendingSaved = null)
        }
        is KeyboardGeometryAction.Restored -> action.saved?.let {
            state.copy(mode = if (it.floating) KeyboardGeometryMode.FLOATING else KeyboardGeometryMode.DOCKED,
                rectangle = if (state.viewport.width > 0) restoreRect(it, state.viewport) else state.rectangle,
                pendingSaved = if (state.viewport.width > 0) null else it)
        } ?: state
        is KeyboardGeometryAction.VisibilityChanged -> state.copy(visible = action.visible)
        is KeyboardGeometryAction.ContentExpanded -> state.copy(contentExpanded = action.expanded)
        is KeyboardGeometryAction.FloatKeyboard -> {
            val v = state.viewport
            if (v.width == 0 || v.usableHeight == 0) state else {
                val rect = viewportRect(v, KeyboardRectangle(
                    (v.width - action.preferredWidth) / 2,
                    v.usableHeight - action.preferredHeight - (16f * v.density).roundToInt(),
                    action.preferredWidth, action.preferredHeight
                ))
                state.copy(mode = KeyboardGeometryMode.FLOATING,
                    rectangle = if (state.rectangle.width > 0 && state.mode == KeyboardGeometryMode.DOCKED &&
                        state.rectangle.width < v.width) state.rectangle else rect)
            }
        }
        is KeyboardGeometryAction.Dragged -> if (state.mode == KeyboardGeometryMode.FLOATING)
            state.copy(rectangle = viewportRect(state.viewport, state.rectangle.copy(
                x = state.rectangle.x + action.dx, y = state.rectangle.y + action.dy))) else state
        is KeyboardGeometryAction.Resized -> if (state.mode == KeyboardGeometryMode.FLOATING)
            state.copy(rectangle = viewportRect(state.viewport, state.rectangle.copy(
                width = state.rectangle.width + action.dw, height = state.rectangle.height + action.dh))) else state
        KeyboardGeometryAction.Dock -> state.copy(mode = KeyboardGeometryMode.DOCKED)
        KeyboardGeometryAction.GestureFinished -> state
    }
    val save = action == KeyboardGeometryAction.Dock || action == KeyboardGeometryAction.GestureFinished ||
        action is KeyboardGeometryAction.FloatKeyboard
    return FeatureTransition(next, if (save && next != state) listOf(KeyboardGeometryEffect.Save(savedKeyboardGeometry(next)))
        else if (action == KeyboardGeometryAction.GestureFinished && next.mode == KeyboardGeometryMode.FLOATING)
            listOf(KeyboardGeometryEffect.Save(savedKeyboardGeometry(next))) else emptyList())
}

internal data class KeyboardGeometryPorts(val save: (SavedKeyboardGeometry) -> Unit)

internal suspend fun runKeyboardGeometryEffect(
    effect: KeyboardGeometryEffect,
    ports: KeyboardGeometryPorts
): KeyboardGeometryAction? {
    when (effect) {
        is KeyboardGeometryEffect.Save -> ports.save(effect.geometry)
    }
    return null
}
