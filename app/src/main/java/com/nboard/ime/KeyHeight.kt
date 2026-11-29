package com.nboard.ime

import android.content.Context
import kotlin.math.roundToInt

/** Large system text may enlarge keys up to 1.5x; the user's own size choice multiplies on top. */
internal fun keyHeightScale(fontScale: Float, percent: Int, landscape: Boolean = false): Float =
    fontScale.coerceIn(1f, 1.5f) * percent / 100f * if (landscape) LANDSCAPE_KEY_FACTOR else 1f

/** Landscape phones have ~340dp of height; shorter keys leave room for the editor. */
internal const val LANDSCAPE_KEY_FACTOR = 0.8f

/** Wide, tall windows (tablets, unfolded foldables) keep the app visible instead of an extract field. */
internal fun fullscreenKeyboard(landscape: Boolean, screenHeightDp: Int, editorWantsFullscreen: Boolean): Boolean =
    editorWantsFullscreen && !(landscape && screenHeightDp >= 480)

internal object KeyHeightSetting {
    const val DEFAULT_PERCENT = 100
    val choices = listOf("Compact" to 85, "Default" to 100, "Tall" to 115, "Extra tall" to 130)
    private const val KEY = "key_height_percent"

    fun load(context: Context): Int =
        context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY, DEFAULT_PERCENT).takeIf { value -> choices.any { it.second == value } } ?: DEFAULT_PERCENT

    fun save(context: Context, percent: Int) {
        require(choices.any { it.second == percent })
        context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY, percent).apply()
    }
}

internal fun NboardImeService.keyHeightPx(baseDp: Int): Int =
    (dp(baseDp) * keyHeightScale(
        resources.configuration.fontScale, keyHeightPercent,
        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    )).roundToInt()

/** Bottom-row keys are declared in XML at KEY_HEIGHT_DP; rescale them to the current setting. */
internal fun NboardImeService.applyBottomRowKeyHeight() {
    val height = keyHeightPx(KEY_HEIGHT_DP)
    for (index in 0 until bottomRow.childCount) {
        val child = bottomRow.getChildAt(index)
        val params = child.layoutParams ?: continue
        if (params.height > 0 && params.height != height) {
            params.height = height
            child.layoutParams = params
        }
    }
}
