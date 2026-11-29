package com.nboard.ime

import android.content.Context

internal enum class SplitMode(val label: String) { OFF("Off"), AUTO("Automatic (tablets and foldables)"), ON("Always") }

internal const val SPLIT_AUTO_MIN_WIDTH_DP = 600
internal const val SPLIT_GAP_WEIGHT = 1.4f

internal fun splitActive(mode: SplitMode, screenWidthDp: Int): Boolean =
    mode == SplitMode.ON || (mode == SplitMode.AUTO && screenWidthDp >= SPLIT_AUTO_MIN_WIDTH_DP)

/** Index after which the centre gap goes in a row of [count] keys, or null when the row is too short to split. */
internal fun splitGapAfter(count: Int): Int? = if (count >= 6) count / 2 - 1 else null

internal object SplitSetting {
    private const val KEY = "split_keyboard_mode"
    fun load(context: Context): SplitMode =
        runCatching { SplitMode.valueOf(context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE).getString(KEY, null) ?: "") }
            .getOrDefault(SplitMode.OFF)

    fun save(context: Context, mode: SplitMode) {
        context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE).edit().putString(KEY, mode.name).apply()
    }
}
