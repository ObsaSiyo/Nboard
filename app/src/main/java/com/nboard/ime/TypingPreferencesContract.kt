package com.nboard.ime

/** Preference behavior is independent of Android activities and its persistence backend. */
internal interface TypingPreferencesStore {
    fun load(): TypingFeatures
    fun save(features: TypingFeatures)
    fun voiceEnabled(): Boolean
    fun setVoiceEnabled(enabled: Boolean)
    fun resetLearnedDictionary(): Boolean
}

internal enum class ReplacementValidation { VALID, INVALID_SHORTCUT, EMPTY_PHRASE, DUPLICATE_SHORTCUT }

internal fun validateTextReplacement(
    shortcut: String,
    phrase: String,
    previousShortcut: String?,
    replacements: Map<String, String>
): ReplacementValidation = when {
    shortcut.isEmpty() || shortcut.any { it.isWhitespace() } -> ReplacementValidation.INVALID_SHORTCUT
    phrase.isEmpty() -> ReplacementValidation.EMPTY_PHRASE
    shortcut != previousShortcut && replacements.containsKey(shortcut) -> ReplacementValidation.DUPLICATE_SHORTCUT
    else -> ReplacementValidation.VALID
}
