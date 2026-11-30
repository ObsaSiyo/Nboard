package com.nboard.ime

import android.content.Context
import android.content.res.Resources

/** Accent palettes layered over any base theme; DEFAULT keeps the theme's own red. */
internal enum class AccentTheme(val label: String, val overlay: Int?) {
    DEFAULT("Default", null),
    OCEAN("Ocean", R.style.ThemeOverlay_Nboard_Accent_Ocean),
    FOREST("Forest", R.style.ThemeOverlay_Nboard_Accent_Forest),
    VIOLET("Violet", R.style.ThemeOverlay_Nboard_Accent_Violet),
    AMBER("Amber", R.style.ThemeOverlay_Nboard_Accent_Amber),
    GRAPHITE("Graphite", R.style.ThemeOverlay_Nboard_Accent_Graphite)
}

internal object AccentSetting {
    private const val KEY = "accent_theme"
    fun load(context: Context): AccentTheme =
        runCatching { AccentTheme.valueOf(context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE).getString(KEY, null) ?: "") }
            .getOrDefault(AccentTheme.DEFAULT)

    fun save(context: Context, accent: AccentTheme) {
        context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE).edit().putString(KEY, accent.name).apply()
    }

    fun apply(context: Context, theme: Resources.Theme) {
        load(context).overlay?.let { theme.applyStyle(it, true) }
    }
}
