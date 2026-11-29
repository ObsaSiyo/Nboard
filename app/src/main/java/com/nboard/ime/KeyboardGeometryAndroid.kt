package com.nboard.ime

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.math.roundToInt

/** The original keyboard view stays attached, so all key listeners, panels and editor input keep working. */
internal data class KeyboardGeometryBinding(
    val window: Window,
    val host: FrameLayout,
    val surface: FrameLayout,
    val dockedView: View,
    val handle: View,
    val state: () -> KeyboardGeometryState,
    val originalWindowBackground: Drawable?,
    val originalKeyboardBackground: Drawable?,
    val originalWindowWidth: Int,
    val originalWindowHeight: Int,
    val originalWindowFlags: Int,
    val typingView: View? = null,
    val restoreControl: View? = null,
    val dockedPlacement: IntArray = IntArray(3),
    val wasFloating: BooleanArray = BooleanArray(1),
    val transparentBackground: Drawable = ColorDrawable(Color.TRANSPARENT),
    val inputFrame: View? = null,
    val originalInputFrameHeight: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
    val originalHostHeight: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
    val location: IntArray = IntArray(2)
)

internal fun attachKeyboardGeometry(
    context: Context,
    window: Window,
    dockedView: View,
    handle: View,
    state: () -> KeyboardGeometryState
): KeyboardGeometryBinding {
    require(dockedView.parent == null && handle.parent == null)
    val host = FrameLayout(context)
    val surface = FrameLayout(context)
    surface.addView(dockedView, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    surface.addView(handle, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, (48 * context.resources.displayMetrics.density).roundToInt()))
    host.addView(surface, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    val attributes = window.attributes
    val oneHandFrame = dockedView as? FrameLayout
    val typingView = oneHandFrame?.findViewById<View>(R.id.keyboardRoot)
    val restoreControl = oneHandFrame?.getChildAt(1)
    val binding = KeyboardGeometryBinding(window, host, surface, dockedView, handle, state,
        window.decorView.background, dockedView.background, attributes.width, attributes.height, attributes.flags,
        typingView, restoreControl)
    // Recompute the transform whenever a tool panel, prediction row or the key layout changes height.
    dockedView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        if (state().mode == KeyboardGeometryMode.FLOATING) scaleFloatingKeyboard(binding)
    }
    typingView?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        if (state().mode == KeyboardGeometryMode.FLOATING) remeasureFloatingKeyboard(binding)
    }
    applyKeyboardGeometry(binding, state())
    return binding
}
/** Call after InputMethodService has attached the returned host to its input frame. */
internal fun bindKeyboardGeometryInputFrame(binding: KeyboardGeometryBinding): KeyboardGeometryBinding {
    val frame = binding.host.parent as? View ?: return binding
    return binding.copy(inputFrame = frame, originalInputFrameHeight = frame.layoutParams.height,
        originalHostHeight = binding.host.layoutParams.height)
}


private fun remeasureFloatingKeyboard(binding: KeyboardGeometryBinding) {
    val width = keyboardGeometryDisplayRectangle(binding.state()).width
    if (width <= 0) return
    binding.dockedView.measure(
        View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
    val height = binding.dockedView.measuredHeight
    val params = binding.dockedView.layoutParams as FrameLayout.LayoutParams
    if (height > 0 && params.height != height) {
        params.height = height
        binding.dockedView.layoutParams = params
    }
    scaleFloatingKeyboard(binding)
}

private fun scaleFloatingKeyboard(binding: KeyboardGeometryBinding) {
    val geometry = binding.state()
    if (geometry.mode != KeyboardGeometryMode.FLOATING) return
    val keyHeight = binding.dockedView.height
    if (keyHeight <= 0) return
    val handleHeight = binding.handle.layoutParams.height
    val remaining = (keyboardGeometryDisplayRectangle(geometry).height - handleHeight).coerceAtLeast(1)
    binding.dockedView.pivotY = 0f
    val scale = remaining.toFloat() / keyHeight
    binding.dockedView.scaleY = if (geometry.contentExpanded) minOf(1f, scale) else scale
}

/** Apply from the composition's state observer, including after viewport and visibility changes. */
internal fun applyKeyboardGeometry(binding: KeyboardGeometryBinding, state: KeyboardGeometryState) {
    val display = keyboardGeometryDisplayRectangle(state)
    val floating = state.visible && state.mode == KeyboardGeometryMode.FLOATING &&
        display.width > 0 && display.height > 0
    val params = binding.surface.layoutParams as FrameLayout.LayoutParams
    val desiredHeight = if (floating) ViewGroup.LayoutParams.MATCH_PARENT else binding.originalHostHeight
    binding.host.layoutParams?.let { if (it.height != desiredHeight) {
        it.height = desiredHeight
        binding.host.layoutParams = it
    } }
    binding.inputFrame?.layoutParams?.let {
        val frameHeight = if (floating) ViewGroup.LayoutParams.MATCH_PARENT else binding.originalInputFrameHeight
        if (it.height != frameHeight) {
            it.height = frameHeight
            binding.inputFrame.layoutParams = it
        }
    }
    if (floating) {
        val attributes = binding.window.attributes
        if (attributes.width != ViewGroup.LayoutParams.MATCH_PARENT ||
            attributes.height != ViewGroup.LayoutParams.MATCH_PARENT)
            binding.window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        if (attributes.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL == 0)
            binding.window.setFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        if (binding.window.decorView.background !== binding.transparentBackground)
            binding.window.decorView.background = binding.transparentBackground
        if (!binding.wasFloating[0]) {
            val current = binding.typingView?.layoutParams as? FrameLayout.LayoutParams
            binding.dockedPlacement[0] = current?.width ?: ViewGroup.LayoutParams.MATCH_PARENT
            binding.dockedPlacement[1] = current?.gravity ?: android.view.Gravity.START
            binding.dockedPlacement[2] = binding.restoreControl?.visibility ?: View.GONE
            binding.wasFloating[0] = true
        }
        if (binding.dockedView.background !== binding.transparentBackground)
            binding.dockedView.background = binding.transparentBackground
        binding.typingView?.let { keyboard ->
            val layout = keyboard.layoutParams as? FrameLayout.LayoutParams
            if (layout != null && (layout.width != ViewGroup.LayoutParams.MATCH_PARENT ||
                layout.gravity != android.view.Gravity.START)) {
                layout.width = ViewGroup.LayoutParams.MATCH_PARENT
                layout.gravity = android.view.Gravity.START
                keyboard.layoutParams = layout
            }
        }
        binding.restoreControl?.visibility = View.GONE
        val widthChanged = params.width != display.width
        if (widthChanged || params.height != display.height ||
            params.leftMargin != display.x || params.topMargin != display.y) {
            params.width = display.width
            params.height = display.height
            params.leftMargin = display.x
            params.topMargin = display.y
            binding.surface.layoutParams = params
        }
        val keyboardParams = binding.dockedView.layoutParams as FrameLayout.LayoutParams
        if (keyboardParams.topMargin != binding.handle.layoutParams.height) {
            keyboardParams.topMargin = binding.handle.layoutParams.height
            binding.dockedView.layoutParams = keyboardParams
        }
        binding.handle.visibility = View.VISIBLE
        if (widthChanged || keyboardParams.height == ViewGroup.LayoutParams.WRAP_CONTENT)
            remeasureFloatingKeyboard(binding)
        else scaleFloatingKeyboard(binding)
    } else {
        val attributes = binding.window.attributes
        if (attributes.width != binding.originalWindowWidth || attributes.height != binding.originalWindowHeight)
            binding.window.setLayout(binding.originalWindowWidth, binding.originalWindowHeight)
        if ((attributes.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL) !=
            (binding.originalWindowFlags and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL))
            binding.window.setFlags(binding.originalWindowFlags and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        if (binding.window.decorView.background !== binding.originalWindowBackground)
            binding.window.decorView.background = binding.originalWindowBackground
        if (binding.dockedView.background !== binding.originalKeyboardBackground)
            binding.dockedView.background = binding.originalKeyboardBackground
        if (binding.wasFloating[0]) {
            binding.typingView?.let { keyboard ->
                val layout = keyboard.layoutParams as? FrameLayout.LayoutParams
                if (layout != null) {
                    layout.width = binding.dockedPlacement[0]
                    layout.gravity = binding.dockedPlacement[1]
                    keyboard.layoutParams = layout
                }
            }
            binding.restoreControl?.visibility = binding.dockedPlacement[2]
            binding.wasFloating[0] = false
        }
        if (params.width != ViewGroup.LayoutParams.MATCH_PARENT ||
            params.height != ViewGroup.LayoutParams.WRAP_CONTENT || params.leftMargin != 0 || params.topMargin != 0) {
            params.width = ViewGroup.LayoutParams.MATCH_PARENT
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT
            params.leftMargin = 0
            params.topMargin = 0
            binding.surface.layoutParams = params
        }
        val keyboardParams = binding.dockedView.layoutParams as FrameLayout.LayoutParams
        if (keyboardParams.topMargin != 0 || keyboardParams.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
            keyboardParams.topMargin = 0
            keyboardParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
            binding.dockedView.layoutParams = keyboardParams
        }
        if (binding.dockedView.scaleY != 1f) binding.dockedView.scaleY = 1f
        binding.handle.visibility = View.GONE
    }
}

/** Call AFTER super.onComputeInsets. This is the only touchable part of the full-height IME window. */
internal fun applyKeyboardGeometryInsets(
    binding: KeyboardGeometryBinding,
    state: KeyboardGeometryState,
    insets: InputMethodService.Insets
) {
    if (!state.visible || state.mode != KeyboardGeometryMode.FLOATING) return
    binding.surface.getLocationInWindow(binding.location)
    val x = binding.location[0]
    val y = binding.location[1]
    insets.contentTopInsets = binding.window.decorView.height
    insets.visibleTopInsets = binding.window.decorView.height
    insets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
    insets.touchableRegion.set(x, y, x + binding.surface.width, y + binding.surface.height)
}

/** Window dimensions/insets, never keyboard-view dimensions, are the available drag region. */
internal fun keyboardGeometryViewport(context: Context, window: Window): KeyboardViewport {
    val density = context.resources.displayMetrics.density
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val metrics = context.getSystemService(WindowManager::class.java).currentWindowMetrics
        val bars = metrics.windowInsets.getInsetsIgnoringVisibility(
            android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
        val attributes = window.attributes
        val fitted = metrics.windowInsets.getInsetsIgnoringVisibility(attributes.fitInsetsTypes)
        val sides = attributes.fitInsetsSides
        val left = if (sides and android.view.WindowInsets.Side.LEFT != 0) fitted.left else 0
        val right = if (sides and android.view.WindowInsets.Side.RIGHT != 0) fitted.right else 0
        val top = if (sides and android.view.WindowInsets.Side.TOP != 0) fitted.top else 0
        val bottom = if (sides and android.view.WindowInsets.Side.BOTTOM != 0) fitted.bottom else 0
        // Window-local coordinates must not count bars already excluded by WindowManager twice.
        return KeyboardViewport((metrics.bounds.width() - left - right).coerceAtLeast(0),
            (metrics.bounds.height() - top - bottom).coerceAtLeast(0),
            bottomInset = (bars.bottom - bottom).coerceAtLeast(0), density = density,
            topInset = (bars.top - top).coerceAtLeast(0))
    }
    val metrics = context.resources.displayMetrics
    return KeyboardViewport(metrics.widthPixels, metrics.heightPixels, density = density)
}

/** Unencrypted private settings contain geometry only; no editor text or secrets. */
internal fun loadKeyboardGeometry(context: Context): SavedKeyboardGeometry? {
    val prefs = context.getSharedPreferences("keyboard_geometry", Context.MODE_PRIVATE)
    if (!prefs.contains("width")) return null
    return SavedKeyboardGeometry(prefs.getFloat("x", 0f), prefs.getFloat("y", 0f),
        prefs.getFloat("width", 0f), prefs.getFloat("height", 0f), prefs.getBoolean("floating", false))
}

internal fun saveKeyboardGeometry(context: Context, geometry: SavedKeyboardGeometry) {
    context.getSharedPreferences("keyboard_geometry", Context.MODE_PRIVATE).edit()
        .putFloat("x", geometry.xFraction).putFloat("y", geometry.yFraction)
        .putFloat("width", geometry.widthFraction).putFloat("height", geometry.heightFraction)
        .putBoolean("floating", geometry.floating).apply()
}
