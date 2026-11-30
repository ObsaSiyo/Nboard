package com.nboard.ime

import android.content.SharedPreferences

/** Preferences the keyboard writes while typing; they never change how it looks or lays out. */
private val TYPING_DATA_KEYS = setOf(
    KEY_LEARNED_WORD_COUNTS_JSON, KEY_LEARNED_BIGRAM_COUNTS_JSON, KEY_LEARNED_TRIGRAM_COUNTS_JSON,
    KEY_EMOJI_COUNTS_JSON, KEY_EMOJI_RECENTS_JSON, KEY_AUTOCORRECT_REJECTED_JSON,
    "per_app_recent_packages", "per_app_corrections_off", "typing_learning_reset_generation",
    "dictionary_sync_baseline_v1"
)

/** Unknown and cleared keys count as relevant, so a new setting is never silently ignored. */
internal fun isUiRelevantPreference(key: String?): Boolean = key == null || key !in TYPING_DATA_KEYS

/**
 * Remembers whether a setting that affects appearance or behaviour changed since the keyboard last applied
 * them, so focusing a field can skip rebuilding themes, typefaces and icons when nothing did.
 */
internal class SettingsChangeTracker {
    @Volatile private var stale = true

    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (isUiRelevantPreference(key)) stale = true
    }

    fun markStale() { stale = true }

    /** True once per change; the caller is expected to apply the new settings. */
    fun consume(): Boolean {
        val wasStale = stale
        stale = false
        return wasStale
    }
}
