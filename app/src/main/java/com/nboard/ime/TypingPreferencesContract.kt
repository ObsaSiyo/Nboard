package com.nboard.ime

/** Preference behavior is independent of Android activities and its persistence backend. */
internal interface TypingPreferencesStore {
    fun load(): TypingFeatures
    fun save(features: TypingFeatures)
    fun voiceEnabled(): Boolean
    fun setVoiceEnabled(enabled: Boolean)
    fun reset(options: Set<ResetOption>): Boolean
}

/** Independent things a user can reset without wiping the rest of the keyboard. */
internal enum class ResetOption(val label: String, val detail: String) {
    LEARNED("Learned words and predictions", "Learned words, word pairs and rejected corrections"),
    REPLACEMENTS("Text replacements", "Every shortcut you added"),
    EMOJI("Emoji recents", "Recently and frequently used emoji"),
    STICKER_TAGS("Sticker emoji tags", "Which emoji suggest which sticker; stickers are kept"),
    TYPING_SETTINGS("Typing settings", "Toggles, haptics, prediction and swipe options return to defaults")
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
