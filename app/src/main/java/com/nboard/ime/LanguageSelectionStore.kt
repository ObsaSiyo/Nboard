package com.nboard.ime

import android.content.Context

private const val SELECTED_LANGUAGE_KEY = "offline_language_selected_model"

/** Only the public model ID is stored; preedit and editor context remain transient. */
internal fun loadSelectedLanguage(context: Context): String =
    context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE)
        .getString(SELECTED_LANGUAGE_KEY, "")
        ?.takeIf { it.isEmpty() || it.matches(Regex("[a-z]{2,12}")) }
        .orEmpty()

internal fun saveSelectedLanguage(context: Context, id: String) {
    require(id.isEmpty() || id.matches(Regex("[a-z]{2,12}")))
    check(context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE)
        .edit().putString(SELECTED_LANGUAGE_KEY, id).commit()) {
        "Could not save selected language"
    }
}
