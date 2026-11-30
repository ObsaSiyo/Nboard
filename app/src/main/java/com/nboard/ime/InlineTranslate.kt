package com.nboard.ime

import kotlinx.coroutines.launch

private const val INLINE_TRANSLATE_LIMIT = 500

/** The span to translate: the selection, else the text of the current line before the cursor. */
internal fun inlineTranslateSource(selected: CharSequence?, beforeCursor: CharSequence?): String? {
    selected?.toString()?.takeIf { it.isNotBlank() }?.let { return it.take(INLINE_TRANSLATE_LIMIT) }
    val line = beforeCursor?.toString().orEmpty().substringAfterLast('\n')
    return line.takeIf { it.isNotBlank() }?.takeLast(INLINE_TRANSLATE_LIMIT)
}

/** English and French are swapped; null when the language cannot be told. */
internal fun inlineTranslateTags(language: KeyboardLanguageMode?): Pair<String, String>? = when (language) {
    KeyboardLanguageMode.ENGLISH -> "en" to "fr"
    KeyboardLanguageMode.FRENCH -> "fr" to "en"
    else -> null
}

/** One tap: translate the message being written between English and French, on device, in place. */
internal fun NboardImeService.translateInline() {
    val connection = currentInputConnection ?: return
    if (!allowsEditorCorrection()) return
    val selected = connection.getSelectedText(0)
    val before = connection.getTextBeforeCursor(INLINE_TRANSLATE_LIMIT + 200, 0)
    val source = inlineTranslateSource(selected, before) ?: run { toast("Nothing to translate"); return }
    val (from, to) = inlineTranslateTags(detectContextLanguage(source)) ?: run {
        toast("Could not tell if this is English or French"); return
    }
    val session = editorSessionId
    serviceScope.launch {
        val translated = runCatching { translateLocally(from, to, source) }.getOrNull()
        if (translated.isNullOrBlank()) {
            toast("Download the English and French models in the Translate tool first")
            return@launch
        }
        val live = currentInputConnection
        if (session != editorSessionId || live == null) return@launch
        val stillSelected = !selected.isNullOrEmpty() && live.getSelectedText(0)?.toString() == selected.toString()
        val stillTyped = selected.isNullOrEmpty() && live.getTextBeforeCursor(source.length, 0)?.toString() == source
        if (!stillSelected && !stillTyped) { toast("Text changed; translation skipped"); return@launch }
        live.beginBatchEdit()
        try {
            if (stillTyped) live.deleteSurroundingText(source.length, 0)
            live.commitText(translated, 1)
        } finally {
            live.endBatchEdit()
        }
        pendingAutoCorrection = null
        refreshAutoShiftFromContextAndRerender()
    }
}
