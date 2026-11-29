package com.nboard.ime

import android.content.Context
import org.json.JSONArray

private const val MAX_RECENT_APPS = 40

/** Most recently used first, without duplicates, bounded. */
internal fun noteRecentApp(recents: List<String>, packageName: String): List<String> =
    (listOf(packageName) + recents.filter { it != packageName }).take(MAX_RECENT_APPS)

/** Apps where the user turned autocorrect off; the keyboard's own settings screens are never listed. */
internal object AppCorrections {
    private const val KEY_OFF = "per_app_corrections_off"
    private const val KEY_RECENT = "per_app_recent_packages"

    private fun prefs(context: Context) =
        context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE)

    fun disabled(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_OFF, null)?.toSet().orEmpty()

    fun recent(context: Context): List<String> = runCatching {
        val array = JSONArray(prefs(context).getString(KEY_RECENT, null) ?: return emptyList())
        (0 until array.length()).map(array::getString)
    }.getOrDefault(emptyList())

    fun setCorrections(context: Context, packageName: String, enabled: Boolean) {
        val next = if (enabled) disabled(context) - packageName else disabled(context) + packageName
        prefs(context).edit().putStringSet(KEY_OFF, next).apply()
    }

    fun note(context: Context, packageName: String?) {
        if (packageName.isNullOrBlank() || packageName == context.packageName) return
        val current = recent(context)
        if (current.firstOrNull() == packageName) return
        prefs(context).edit().putString(KEY_RECENT, JSONArray(noteRecentApp(current, packageName)).toString()).apply()
    }
}
