package com.nboard.ime

import android.os.SystemClock
import android.view.inputmethod.InputConnection
import java.text.BreakIterator
import java.util.Locale

internal fun NboardImeService.reloadTypingFeatureSettings() {
    typingFeatures = KeyboardModeSettings.loadTypingFeatures(this)
    typingSession.maxShortcutLength = typingFeatures.textReplacements.keys.maxOfOrNull { it.length } ?: 0
    syncLearningResetGeneration()
    typingSession.reset()
}

internal fun NboardImeService.syncLearningResetGeneration() {
    val generation = KeyboardModeSettings.learningResetGeneration(this)
    val previous = typingSession.observedResetGeneration
    if (previous != null && generation != previous) {
        learnedWordFrequency.clear()
        learnedBigramFrequency.clear()
        learnedTrigramFrequency.clear()
        rejectedCorrections.clear()
        learningDirtyUpdates = 0
        pendingAutoCorrection = null
        predictionRenderCache = null
    }
    typingSession.observedResetGeneration = generation
}

private fun NboardImeService.cancelDictationBeforeManualInput() {
    if (isVoiceListening || isVoiceStopping || voiceHasActiveComposition) {
        stopVoiceInput(forceCancel = true)
    }
}

private fun NboardImeService.tryUndoTextReplacement(inputConnection: InputConnection): Boolean {
    val undo = typingSession.pendingReplacement ?: return false
    typingSession.pendingReplacement = null
    if (!allowsEditorCorrection() || !inputConnection.getSelectedText(0).isNullOrEmpty()) return false
    val committed = undo.replacement + undo.delimiter
    if (inputConnection.getTextBeforeCursor(committed.length, 0)?.toString() != committed) return false
    inputConnection.beginBatchEdit()
    try {
        inputConnection.deleteSurroundingText(committed.length, 0)
        inputConnection.commitText(undo.original + undo.delimiter, 1)
    } finally {
        inputConnection.endBatchEdit()
    }
    return true
}

internal fun NboardImeService.isShiftActive(): Boolean {
    return manualShiftMode != ShiftMode.OFF || isAutoShiftEnabled
}

internal fun NboardImeService.handleShiftTap() {
    val now = System.currentTimeMillis()
    val isDoubleTap = lastShiftTapAtMs != 0L && (now - lastShiftTapAtMs) <= SHIFT_DOUBLE_TAP_TIMEOUT_MS

    when {
        manualShiftMode == ShiftMode.CAPS_LOCK -> {
            manualShiftMode = ShiftMode.OFF
            lastShiftTapAtMs = 0L
            refreshAutoShiftFromContext()
        }

        manualShiftMode == ShiftMode.OFF && isAutoShiftEnabled -> {
            if (isDoubleTap) {
                manualShiftMode = ShiftMode.CAPS_LOCK
                isAutoShiftEnabled = false
                lastShiftTapAtMs = 0L
            } else {
                isAutoShiftEnabled = false
                manualShiftMode = ShiftMode.OFF
                lastShiftTapAtMs = now
            }
        }

        isDoubleTap -> {
            manualShiftMode = ShiftMode.CAPS_LOCK
            isAutoShiftEnabled = false
            lastShiftTapAtMs = 0L
        }

        manualShiftMode == ShiftMode.ONE_SHOT -> {
            manualShiftMode = ShiftMode.OFF
            lastShiftTapAtMs = now
            refreshAutoShiftFromContext()
        }

        else -> {
            manualShiftMode = ShiftMode.ONE_SHOT
            isAutoShiftEnabled = false
            lastShiftTapAtMs = now
        }
    }
}

internal fun NboardImeService.consumeOneShotShiftIfNeeded(committedText: String): Boolean {
    if (manualShiftMode == ShiftMode.ONE_SHOT && committedText.any { it.isLetter() }) {
        manualShiftMode = ShiftMode.OFF
        lastShiftTapAtMs = 0L
        return true
    }
    return false
}

/** Fetches the text before the cursor at most once, and only if some render in the pass actually needs it. */
internal class EditorContextProbe(private val connection: InputConnection?) {
    val before: String? by lazy(LazyThreadSafetyMode.NONE) {
        connection?.getTextBeforeCursor(maxOf(PREDICTION_CONTEXT_WINDOW, AUTO_SHIFT_CONTEXT_WINDOW), 0)?.toString()
    }
}

internal fun NboardImeService.refreshAutoShiftFromContext(probe: EditorContextProbe? = null) {
    if (featureTextInput != null || manualShiftMode != ShiftMode.OFF || isNumbersMode || isEmojiMode || isClipboardOpen || isAiMode) {
        isAutoShiftEnabled = false
        return
    }
    if (!autoCapitalizeAfterPunctuationEnabled || !smartTypingBehavior.shouldAutoSpaceAndCapitalize()) {
        isAutoShiftEnabled = false
        return
    }

    val textBeforeCursor = probe?.before?.takeLast(AUTO_SHIFT_CONTEXT_WINDOW)
        ?: currentInputConnection
            ?.getTextBeforeCursor(AUTO_SHIFT_CONTEXT_WINDOW, 0)
            ?.toString()
            .orEmpty()

    val trimmed = textBeforeCursor.trimEnd()
    if (trimmed.isEmpty()) {
        isAutoShiftEnabled = true
        return
    }
    val lastChar = trimmed.last()
    if (lastChar == '\n') {
        isAutoShiftEnabled = true
        return
    }
    val previousChar = trimmed.getOrNull(trimmed.lastIndex - 1)
    val last2Chars = if (trimmed.length >= 3) {
        trimmed.substring(trimmed.length - 3, trimmed.length - 1)
    } else {
        null
    }
    isAutoShiftEnabled = smartTypingBehavior.shouldAutoSpaceAfterChar(
        char = lastChar,
        previousChar = previousChar,
        last2Chars = last2Chars,
        nextChar = null
    )
}

internal fun NboardImeService.refreshAutoShiftFromContextAndRerender(forceRerender: Boolean = false) {
    val probe = EditorContextProbe(currentInputConnection)
    val previous = isAutoShiftEnabled
    refreshAutoShiftFromContext(probe)
    if ((forceRerender || previous != isAutoShiftEnabled) && !isNumbersMode && !isEmojiMode && !isClipboardOpen) {
        renderKeyRows()
    }
    if (isPredictionRowInitialized()) {
        renderPredictionRow(probe)
        renderPhraseSuggestion(probe)
        setVisibleAnimated(predictionRow, shouldShowPredictionRow() && hasPredictionSuggestions)
    }
}

internal fun NboardImeService.commitSwipeWord(word: String) {
    cancelDictationBeforeManualInput()
    featureTextInput?.let { feature ->
        val committed = when (manualShiftMode) {
            ShiftMode.CAPS_LOCK -> word.uppercase(Locale.US)
            ShiftMode.ONE_SHOT -> word.replaceFirstChar { it.uppercase(Locale.US) }
            else -> word
        }
        feature.commitText("$committed ", 1)
        if (consumeOneShotShiftIfNeeded(committed)) renderKeyRows()
        return
    }
    typingSession.reset()
    val inputConnection = currentInputConnection ?: return
    val beforeCursor = inputConnection
        .getTextBeforeCursor(PREDICTION_CONTEXT_WINDOW, 0)
        ?.toString()
        .orEmpty()
    val sentenceContext = extractPredictionSentenceContext(beforeCursor)
    val (previousWord2, previousWord1) = extractPreviousWordsForPrediction(sentenceContext, "")

    val normalizedWord = normalizeWord(word)
    val commitWord = when {
        manualShiftMode == ShiftMode.CAPS_LOCK -> normalizedWord.uppercase(Locale.US)
        isShiftActive() -> normalizedWord.replaceFirstChar { it.uppercase(Locale.US) }
        else -> normalizedWord
    }

    inputConnection.beginBatchEdit()
    try {
        inputConnection.commitText(commitWord, 1)
        inputConnection.commitText(" ", 1)
    } finally {
        inputConnection.endBatchEdit()
    }

    recordLearnedTransition(previousWord1, normalizedWord, boost = 2)
    recordLearnedTrigram(previousWord2, previousWord1, normalizedWord, boost = 2)
    learnPredictionFromContext(inputConnection)
    pendingAutoCorrection = null
    typingSession.clearTouchWord()
    val consumedOneShot = consumeOneShotShiftIfNeeded(commitWord)
    refreshAutoShiftFromContextAndRerender(consumedOneShot)
}

internal fun NboardImeService.deleteOneCharacter() {
    typingSession.clearTouchWord()
    featureTextInput?.let { feature ->
        if (!feature.getSelectedText(0).isNullOrEmpty()) feature.commitText("", 1)
        else feature.deleteSurroundingTextInCodePoints(1, 0)
        return
    }
    cancelDictationBeforeManualInput()
    typingSession.lastSpaceAtMs = 0L
    typingSession.lastSpaceEditorSessionId = -1L
    pendingAutoInsertedSentenceSpace = false
    if (backspaceScriptComposition()) return
    if (isAiPromptInputActive()) {
        val editable = aiPromptInput.text
        val start = aiPromptInput.selectionStart
        val end = aiPromptInput.selectionEnd
        if (!editable.isNullOrEmpty() && start >= 0 && end >= 0 && start != end) {
            val min = minOf(start, end)
            val max = maxOf(start, end)
            editable.delete(min, max)
        } else if (!editable.isNullOrEmpty()) {
            editable.delete(editable.length - 1, editable.length)
        }
        return
    }
    if (isEmojiSearchInputActive()) {
        val editable = emojiSearchInput.text
        val start = emojiSearchInput.selectionStart
        val end = emojiSearchInput.selectionEnd
        if (!editable.isNullOrEmpty() && start >= 0 && end >= 0 && start != end) {
            val min = minOf(start, end)
            val max = maxOf(start, end)
            editable.delete(min, max)
        } else if (!editable.isNullOrEmpty()) {
            editable.delete(editable.length - 1, editable.length)
        }
        return
    }
    if (!isAiMode && !isClipboardOpen && !isEmojiMode && allowsEditorPrediction() &&
        languageInput?.backspace() == true
    ) return
    if (!isAiPromptInputActive() && !isEmojiSearchInputActive()) {
        val inputConnection = currentInputConnection
        if (inputConnection != null && tryUndoTextReplacement(inputConnection)) {
            pendingAutoCorrection = null
            refreshAutoShiftFromContextAndRerender()
            return
        }
    }
    if (tryRevertLastAutoCorrection()) {
        refreshAutoShiftFromContextAndRerender()
        return
    }
    val inputConnection = currentInputConnection ?: return
    val selectedText = inputConnection.getSelectedText(0)
    if (!selectedText.isNullOrEmpty()) {
        inputConnection.commitText("", 1)
    } else {
        deletePreviousGrapheme(inputConnection)
    }
    pendingAutoCorrection = null
    typingSession.pendingReplacement = null
    refreshAutoShiftFromContextAndRerender()
}

internal fun NboardImeService.deletePreviousGrapheme(inputConnection: InputConnection) {
    val beforeCursor = inputConnection
        .getTextBeforeCursor(GRAPHEME_DELETE_CONTEXT_WINDOW, 0)
        ?.toString()
        .orEmpty()
    if (beforeCursor.isEmpty()) {
        return
    }

    val charsToDelete = previousGraphemeSize(beforeCursor)
    inputConnection.deleteSurroundingText(charsToDelete, 0)
}

internal fun NboardImeService.previousGraphemeSize(text: String): Int {
    if (text.isEmpty()) {
        return 1
    }
    return try {
        val breaker = BreakIterator.getCharacterInstance(Locale.getDefault())
        breaker.setText(text)
        val end = breaker.last()
        val start = breaker.previous()
        when {
            end == BreakIterator.DONE -> 1
            start == BreakIterator.DONE -> end.coerceAtLeast(1)
            else -> (end - start).coerceAtLeast(1)
        }
    } catch (_: Throwable) {
        val codePoint = text.codePointBefore(text.length)
        Character.charCount(codePoint).coerceAtLeast(1)
    }
}

internal fun NboardImeService.commitKeyText(text: String) {
    cancelDictationBeforeManualInput()
    featureTextInput?.let { feature ->
        feature.commitText(text, 1)
        if (consumeOneShotShiftIfNeeded(text)) renderKeyRows()
        return
    }
    if (isAiPromptInputActive()) {
        appendPromptText(text)
        return
    }
    if (isEmojiSearchInputActive()) {
        appendEmojiSearchText(text)
        return
    }
    if (composeScriptKey(text)) return
    if (!isAiMode && !isClipboardOpen && !isEmojiMode && allowsEditorPrediction() &&
        languageInput?.type(text) == true
    ) {
        typingSession.pendingReplacement = null
        pendingAutoCorrection = null
        typingSession.lastSpaceAtMs = 0L
        pendingAutoInsertedSentenceSpace = false
        if (consumeOneShotShiftIfNeeded(text)) renderKeyRows()
        return
    }

    typingSession.pendingReplacement = null
    val inputConnection = currentInputConnection ?: return
    val committedChar = text.singleOrNull()
    if (committedChar != null &&
        committedChar in SMART_TYPING_SENTENCE_ENDERS &&
        pendingAutoInsertedSentenceSpace
    ) {
        val beforeCursor = inputConnection.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        val hasSelection = !inputConnection.getSelectedText(0).isNullOrEmpty()
        if (!hasSelection &&
            beforeCursor.length >= 2 &&
            beforeCursor.last() == ' ' &&
            beforeCursor[beforeCursor.lastIndex - 1] in SMART_TYPING_SENTENCE_ENDERS
        ) {
            inputConnection.deleteSurroundingText(1, 0)
        }
    }
    pendingAutoInsertedSentenceSpace = false

    val replacementPossible = committedChar != null &&
        committedChar in " \n.,!?;:" && typingSession.maxShortcutLength > 0
    val beforeCursorWindow = if (replacementPossible) {
        maxOf(3, typingSession.maxShortcutLength + 1)
    } else 3
    val beforeCursorText = inputConnection.getTextBeforeCursor(beforeCursorWindow, 0)?.toString().orEmpty()
    val previousChar = beforeCursorText.lastOrNull()
    val last2Chars = beforeCursorText.takeLast(2).takeIf { it.length == 2 }
    val nextChar = inputConnection.getTextAfterCursor(1, 0)?.toString()?.firstOrNull()
    val hasSelection = !inputConnection.getSelectedText(0).isNullOrEmpty()
    val safeTyping = !isAiMode && !isClipboardOpen && !isEmojiMode && allowsEditorCorrection()
    val now = if (text == " ") SystemClock.uptimeMillis() else 0L
    val doubleSpace = safeTyping && typingFeatures.doubleSpacePeriod && text == " " &&
        TypingRules.doubleSpace(beforeCursorText, nextChar, hasSelection,
            now, typingSession.lastSpaceAtMs, typingSession.lastSpaceEditorSessionId == editorSessionId)
    typingSession.lastSpaceAtMs = if (safeTyping && text == " " && !hasSelection && !doubleSpace) now else 0L
    typingSession.lastSpaceEditorSessionId = editorSessionId
    val replacement = if (safeTyping && !hasSelection && replacementPossible) {
        TypingRules.replacement(beforeCursorText, committedChar!!, typingFeatures.textReplacements)
    } else null
    val smartText = if (safeTyping && typingFeatures.smartPunctuation && !hasSelection && committedChar != null) {
        TypingRules.punctuation(committedChar, beforeCursorText, nextChar)
    } else null
    var autoCorrection: AutoCorrectionResult? = null
    var committedSuffix = text
    inputConnection.beginBatchEdit()
    try {
        when {
            doubleSpace -> {
                inputConnection.deleteSurroundingText(1, 0)
                inputConnection.commitText(". ", 1)
                pendingAutoInsertedSentenceSpace = false
            }
            replacement != null -> {
                inputConnection.deleteSurroundingText(replacement.first.length, 0)
                inputConnection.commitText(replacement.second + text, 1)
                typingSession.pendingReplacement = TextReplacementUndo(replacement.first, replacement.second, text)
            }
            else -> {
                if (text.length == 1 && AUTOCORRECT_TRIGGER_DELIMITERS.contains(text[0])) {
                    autoCorrection = applyAutoCorrectionBeforeDelimiter(inputConnection)
                }
                if (smartText == "—") inputConnection.deleteSurroundingText(1, 0)
                inputConnection.commitText(smartText ?: text, 1)
                if (committedChar != null && !hasSelection && !doubleSpace &&
                    autoSpaceAfterPunctuationEnabled &&
                    smartTypingBehavior.shouldAutoSpaceAfterChar(
                        char = committedChar, previousChar = previousChar,
                        last2Chars = last2Chars, nextChar = nextChar
                    )
                ) {
                    inputConnection.commitText(" ", 1)
                    committedSuffix += " "
                    pendingAutoInsertedSentenceSpace = true
                }
            }
        }
        if (text.length == 1 && AUTOCORRECT_TRIGGER_DELIMITERS.contains(text[0])) {
            learnPredictionFromContext(inputConnection)
        }
    } finally {
        inputConnection.endBatchEdit()
    }
    pendingAutoCorrection = if (autoCorrection != null) {
        AutoCorrectionUndo(
            originalWord = autoCorrection.originalWord,
            correctedWord = autoCorrection.correctedWord,
            committedSuffix = committedSuffix
        )
    } else null
    if (committedChar == null || !committedChar.isLetter()) typingSession.clearTouchWord()
    val consumedOneShot = consumeOneShotShiftIfNeeded(if (replacement != null) replacement.second else text)
    refreshAutoShiftFromContextAndRerender(consumedOneShot)
}

internal fun NboardImeService.appendPromptText(text: String) {
    if (!isAiPromptInputInitialized()) {
        return
    }
    val editable = aiPromptInput.text ?: return
    editable.append(text)
    aiPromptInput.setSelection(editable.length)
}

internal fun NboardImeService.appendEmojiSearchText(text: String) {
    val editable = emojiSearchInput.text ?: return
    editable.append(text)
    emojiSearchInput.setSelection(editable.length)
}

/** Two-finger swipe left undoes, right redoes; a just-made autocorrection is undone first. */
internal fun NboardImeService.performTwoFingerSwipe(swipe: TwoFingerSwipe) {
    val connection = currentInputConnection ?: return
    if (!allowsEditorCorrection() || isAiPromptInputActive() || isEmojiSearchInputActive()) return
    val handled = if (swipe == TwoFingerSwipe.LEFT) {
        tryUndoTextReplacement(connection) ||
            connection.performContextMenuAction(android.R.id.undo)
    } else {
        connection.performContextMenuAction(android.R.id.redo)
    }
    if (handled) {
        pendingAutoCorrection = null
        refreshAutoShiftFromContextAndRerender()
    }
}
