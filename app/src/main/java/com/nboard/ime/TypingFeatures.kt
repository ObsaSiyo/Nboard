package com.nboard.ime

import java.util.Locale

enum class OneHandMode { CENTER, LEFT, RIGHT }

data class TypingFeatures(
    val textReplacements: Map<String, String> = emptyMap(),
    val doubleSpacePeriod: Boolean = true,
    val smartPunctuation: Boolean = true,
    val keyboardSounds: Boolean = false,
    val oneHandMode: OneHandMode = OneHandMode.CENTER,
    val phraseSuggestions: Boolean = true,
    val dictationLanguageTag: String = Locale.getDefault().toLanguageTag()
)

internal data class TextReplacementUndo(
    val original: String,
    val replacement: String,
    val delimiter: String
)

internal class TypingSessionState {
    var lastSpaceAtMs = 0L
    var lastSpaceEditorSessionId = -1L
    var pendingReplacement: TextReplacementUndo? = null
    var observedResetGeneration: Long? = null
    var maxShortcutLength = 0

    fun reset() {
        lastSpaceAtMs = 0L
        lastSpaceEditorSessionId = -1L
        pendingReplacement = null
    }
}

internal object TypingRules {
    const val DOUBLE_SPACE_WINDOW_MS = 500L

    fun replacement(beforeCursor: String, delimiter: Char, replacements: Map<String, String>): Pair<String, String>? {
        if (delimiter != ' ' && delimiter != '\n' && delimiter != '.' && delimiter != ',' &&
            delimiter != '!' && delimiter != '?' && delimiter != ';' && delimiter != ':') return null
        val match = replacements.entries.firstOrNull { (shortcut, phrase) ->
            phrase.isNotEmpty() && shortcut.isNotEmpty() && beforeCursor.endsWith(shortcut) &&
                (beforeCursor.length == shortcut.length || !beforeCursor[beforeCursor.length - shortcut.length - 1].isLetterOrDigit())
        } ?: return null
        return match.key to match.value
    }

    fun doubleSpace(beforeCursor: String, nextChar: Char?, hasSelection: Boolean,
                    nowMs: Long, lastSpaceAtMs: Long, sameEditor: Boolean): Boolean =
        sameEditor && lastSpaceAtMs > 0 && nowMs >= lastSpaceAtMs &&
            nowMs - lastSpaceAtMs <= DOUBLE_SPACE_WINDOW_MS && !hasSelection &&
            beforeCursor.length >= 2 && beforeCursor.last() == ' ' &&
            beforeCursor[beforeCursor.lastIndex - 1].isLetterOrDigit() &&
            (nextChar == null || nextChar.isWhitespace())

    fun punctuation(character: Char, beforeCursor: String, nextChar: Char?): String? = when (character) {
        '\'' -> if (beforeCursor.lastOrNull()?.isLetterOrDigit() == true && nextChar?.isLetterOrDigit() == true) "’"
            else if (beforeCursor.lastOrNull()?.isLetterOrDigit() == true) "’" else "‘"
        '"' -> {
            val preceding = beforeCursor.lastOrNull()
            if (preceding?.isLetterOrDigit() == true || preceding == ')' || preceding == ']' ||
                preceding == '}' || preceding == '!' || preceding == '?' || preceding == '.' ||
                preceding == ',') "”" else "“"
        }
        '-' -> if (beforeCursor.endsWith('-')) "—" else null
        else -> null
    }
}
