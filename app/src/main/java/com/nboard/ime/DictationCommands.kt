package com.nboard.ime

import java.util.Locale

internal sealed interface DictationResult {
    data class Text(val value: String) : DictationResult
    data class Select(val phrase: String) : DictationResult
    data class Delete(val phrase: String) : DictationResult
    data object DeleteLastWord : DictationResult
    data object Undo : DictationResult
    data object Redo : DictationResult
    data object Stop : DictationResult
}

/** Recognition results are interpreted as actions only after the recognizer marks them final. */
internal object DictationCommands {
    private val english = mapOf(
        "question mark" to "?", "exclamation mark" to "!", "new line" to "\n",
        "period" to ".", "full stop" to ".", "comma" to ",", "semicolon" to ";",
        "colon" to ":", "smiley emoji" to "😊", "heart emoji" to "❤️"
    )
    private val french = mapOf(
        "point d'interrogation" to "?", "point d’exclamation" to "!", "point d'exclamation" to "!",
        "point virgule" to ";", "deux points" to ":", "nouvelle ligne" to "\n",
        "point" to ".", "virgule" to ",", "emoji sourire" to "😊", "emoji coeur" to "❤️"
    )
    private fun pattern(replacements: Map<String, String>) =
        Regex("(?iu)(?<![\\p{L}\\p{N}])(?:${replacements.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }})(?![\\p{L}\\p{N}])")
    private val englishPattern = pattern(english)
    private val frenchPattern = pattern(french)
    private val punctuationSpace = Regex("[ \\t]+([.,!?;:])")
    private val newlineSpace = Regex("[ \\t]*\\n[ \\t]*")
    private val lastWord = Regex("[\\p{L}\\p{N}’'-]+$")
    fun parse(transcript: String, languageTag: String, final: Boolean, allowCommands: Boolean): DictationResult {
        val spoken = transcript.trim()
        if (!final) return DictationResult.Text(spoken)
        val language = Locale.forLanguageTag(languageTag).language
        if (language != "en" && language != "fr") return DictationResult.Text(spoken)
        val french = language == "fr"
        val command = spoken.lowercase(Locale.ROOT).trimEnd('.', '!', '?', ' ')
        if (!allowCommands) return DictationResult.Text(format(spoken, french))
        val select = if (french) "sélectionne " else "select phrase "
        val delete = if (french) "supprime " else "delete phrase "
        if (command.startsWith(select) && command.length > select.length) {
            return DictationResult.Select(spoken.substring(select.length).trimEnd('.', '!', '?', ' '))
        }
        if (command.startsWith(delete) && command.length > delete.length) {
            return DictationResult.Delete(spoken.substring(delete.length).trimEnd('.', '!', '?', ' '))
        }
        return when (command) {
            "delete last word", "delete the last word", "supprime le dernier mot" -> DictationResult.DeleteLastWord
            "undo", "annuler" -> DictationResult.Undo
            "redo", "rétablir" -> DictationResult.Redo
            "stop dictation", "arrête la dictée", "arrêter la dictée" -> DictationResult.Stop
            else -> DictationResult.Text(format(spoken, french))
        }
    }

    fun format(spoken: String, french: Boolean): String {
        val replacements = if (french) this.french else english
        val pattern = if (french) frenchPattern else englishPattern
        return pattern.replace(spoken) { match -> replacements[match.value.lowercase(Locale.ROOT)] ?: match.value }
            .replace(punctuationSpace, "$1")
            .replace(newlineSpace, "\n")
    }

    /** A phrase must be immediately before the caret, with a word boundary. */
    fun suffixToEdit(beforeCursor: String, phrase: String): Int? {
        if (phrase.isBlank() || phrase.length > beforeCursor.length ||
            !beforeCursor.endsWith(phrase, ignoreCase = true)) return null
        val start = beforeCursor.length - phrase.length
        if (start > 0 && beforeCursor[start - 1].isLetterOrDigit() && phrase[0].isLetterOrDigit()) return null
        return phrase.length
    }

    fun lastWordLength(beforeCursor: String): Int? {
        val trimmed = beforeCursor.trimEnd()
        val word = lastWord.find(trimmed) ?: return null
        return beforeCursor.length - word.range.first
    }
}
