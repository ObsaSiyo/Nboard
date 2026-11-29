package com.nboard.ime

import android.inputmethodservice.InputMethodService
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

private const val MIN_BOTTOM_GAP_DP = 8

/**
 * Keeps the bottom key row clear of the navigation bar or gesture handle. The spacer follows the
 * inset the window actually reports, so 3-button, gesture, and edge-to-edge (Android 15+/Nothing OS)
 * navigation all fit without a fixed guess.
 */
internal fun bindKeyboardBottomInset(service: InputMethodService, root: View) {
    val spacer = root.findViewById<View>(R.id.bottomInsetSpacer) ?: return
    val density = service.resources.displayMetrics.density
    val minimum = (MIN_BOTTOM_GAP_DP * density).toInt()
    fun apply(viewInset: Int) {
        val window = service.window.window
        // Part of the bar WindowManager did not already exclude from this window; never counted twice.
        val unfitted = window?.let { keyboardGeometryViewport(service, it).bottomInset } ?: 0
        val height = maxOf(viewInset, unfitted, minimum)
        val params = spacer.layoutParams
        if (params.height != height) {
            params.height = height
            spacer.layoutParams = params
        }
    }
    ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout()
        )
        apply(bars.bottom)
        insets
    }
    apply(0)
    root.requestApplyInsets()
}

/**
 * The IME window draws behind the navigation bar. Without this, Android 15+ paints a grey contrast
 * scrim over the keyboard background and picks light icons on a light keyboard.
 */
internal fun styleKeyboardNavigationBar(service: InputMethodService, uiContext: android.content.Context, root: View) {
    val window = service.window.window ?: return
    window.navigationBarColor = android.graphics.Color.TRANSPARENT
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
        window.isNavigationBarContrastEnforced = false
    }
    val background = NboardUi.color(uiContext, R.attr.colorKeyboardBg)
    androidx.core.view.WindowCompat.getInsetsController(window, root).isAppearanceLightNavigationBars =
        androidx.core.graphics.ColorUtils.calculateLuminance(background) > 0.5
}
