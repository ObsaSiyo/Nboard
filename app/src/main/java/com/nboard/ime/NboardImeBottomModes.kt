package com.nboard.ime

import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.core.view.isVisible

internal class BackgroundPresentation(val theme: android.content.Context, val resource: Int)

internal class ModeButtonPresentation(
    val resource: Int,
    val selected: Boolean,
    val icon: IconPresentation?
)

internal fun NboardImeService.setKeyBackgroundIfChanged(view: View, resource: Int): Boolean {
    val previous = backgroundPresentations[view]
    if (previous != null && previous.theme === keyboardUiContext && previous.resource == resource) return false
    view.background = uiDrawable(resource)
    backgroundPresentations[view] = BackgroundPresentation(keyboardUiContext, resource)
    return true
}

internal fun NboardImeService.toggleAiMode() {
    if (!isAiAllowedInCurrentContext()) {
        return
    }
    dismissActivePopup()
    isEmojiMode = false
    isClipboardOpen = false
    isAiMode = !isAiMode
    if (isAiMode) {
        inlineInputTarget = InlineInputTarget.NONE
    } else {
        clearInlinePromptFocus()
        aiPromptInput.text?.clear()
        cancelAiGeneration()
    }
    refreshUi()
}

internal fun NboardImeService.toggleEmojiMode() {
    dismissActivePopup()
    isEmojiMode = !isEmojiMode
    if (isEmojiMode) {
        isAiMode = false
        isClipboardOpen = false
        isNumbersMode = false
        isSymbolsSubmenuOpen = false
        isEmojiSearchMode = false
        cancelAiGeneration()
        emojiSearchInput.text?.clear()
        clearInlinePromptFocus()
        renderEmojiGrid()
        renderEmojiSuggestions()
    } else {
        isEmojiSearchMode = false
        emojiSearchInput.text?.clear()
        clearInlinePromptFocus()
    }
    renderKeyRows()
    refreshUi()
}

internal fun NboardImeService.performBottomModeTap(mode: BottomKeyMode) {
    when (mode) {
        BottomKeyMode.AI -> {
            if (isAiAllowedInCurrentContext()) {
                toggleAiMode()
            }
        }
        BottomKeyMode.CLIPBOARD -> toggleClipboardMode()
        BottomKeyMode.EMOJI -> toggleEmojiMode()
        BottomKeyMode.LANGUAGE -> switchQuickLanguageProfile()
        BottomKeyMode.APOSTROPHE -> {
            closeTransientBottomModePanels()
            commitKeyText("'")
        }
    }
}

internal fun NboardImeService.switchQuickLanguageProfile() {
    closeTransientBottomModePanels()
    KeyboardModeSettings.switchLanguageProfile(this)
    activeLayoutPack = LayoutPackManager.resolveActive(this)
    keyboardLanguageMode = KeyboardModeSettings.loadLanguageMode(this)
    predictionRenderCache = null
    hasPredictionSuggestions = false
    pendingAutoCorrection = null
    if (isBigramPredictorInitialized()) {
        bigramPredictor.setModeFromKeyboardMode(keyboardLanguageMode)
    }
    autoCorrectEngine.setModeFromKeyboardMode(keyboardLanguageMode)
    reloadBottomModesFromSettings()
    renderKeyRows()
    refreshUi()
    toast(
        if (KeyboardModeSettings.loadActiveLanguageProfileSlot(this) == LanguageProfileSlot.A) {
            "Language profile A"
        } else {
            "Language profile B"
        }
    )
}

private fun NboardImeService.closeTransientBottomModePanels() {
    dismissActivePopup()
    isAiMode = false
    isClipboardOpen = false
    isEmojiMode = false
    isEmojiSearchMode = false
    isNumbersMode = false
    isSymbolsSubmenuOpen = false
    cancelAiGeneration()
    clearInlinePromptFocus()
}

internal fun NboardImeService.toggleClipboardMode() {
    dismissActivePopup()
    isEmojiMode = false
    isEmojiSearchMode = false
    isAiMode = false
    cancelAiGeneration()
    clearInlinePromptFocus()
    isClipboardOpen = !isClipboardOpen
    renderClipboardItems()
    refreshUi()
}

internal fun NboardImeService.refreshUi() {
    val probe = EditorContextProbe(currentInputConnection)
    toolsController?.updateVisibility()
    refreshInlineAutofillVisibility()
    renderRecentClipboardRow()
    renderPredictionRow(probe)
    renderPhraseSuggestion(probe)
    renderEmojiSuggestions()
    if (isVoiceListening && !isVoiceInputLongPressAvailable()) {
        stopVoiceInput(forceCancel = true)
    }
    val aiAllowed = isAiAllowedInCurrentContext()
    if (!aiAllowed && isAiMode) {
        isAiMode = false
        aiPromptInput.text?.clear()
        clearInlinePromptFocus()
        cancelAiGeneration()
    }

    refreshAutoShiftFromContext(probe)
    refreshGboardPunctuationLabels()
    setVisibleAnimated(aiQuickActionsRow, isAiMode)
    setVisibleAnimated(aiPromptRow, isAiMode)
    setVisibleAnimated(clipboardPanel, isClipboardOpen && !isEmojiMode)
    setVisibleAnimated(emojiPanel, isEmojiMode)
    setVisibleAnimated(recentClipboardRow, shouldShowRecentClipboardRow())
    setVisibleAnimated(predictionRow, shouldShowPredictionRow() && hasPredictionSuggestions)
    setVisibleAnimated(keyRowsContainer, toolsController?.showsTypingKeys != false && !isClipboardOpen &&
        (!isEmojiMode || isEmojiSearchMode))

    val gboardLayout = isGboardLayoutActive()
    setVisibleAnimated(modeSwitchButton, gboardLayout || !isClipboardOpen)
    setVisibleAnimated(leftPunctuationButton, gboardLayout && !isClipboardOpen)
    setVisibleAnimated(aiModeButton, gboardLayout || !isClipboardOpen)
    setVisibleAnimated(rightPunctuationButton, gboardLayout && !isClipboardOpen)
    setVisibleAnimated(clipboardButton, !gboardLayout)
    setVisibleAnimated(actionButton, true)
    applyBottomRowLayoutForClipboard(isClipboardOpen)

    val modeLabel = if (isNumbersMode || isEmojiMode) "ABC" else "123"
    if (modeSwitchButton.text != modeLabel) modeSwitchButton.text = modeLabel
    emojiSearchPill.isVisible = isEmojiMode && isEmojiSearchMode
    emojiSuggestionsScroll.isVisible = isEmojiMode && isEmojiSearchMode
    emojiGridScroll.isVisible = isEmojiMode && !isEmojiSearchMode

    if (gboardLayout) {
        aiModeButton.alpha = if (isEmojiMode || isBottomModeSelected(leftBottomMode)) 1f else 0.84f
    } else if (isEmojiMode) {
        aiModeButton.alpha = 1f
        clipboardButton.alpha = 1f
    } else {
        aiModeButton.alpha = if (isBottomModeSelected(leftBottomMode)) 1f else 0.84f
        clipboardButton.alpha = if (isBottomModeSelected(rightBottomMode)) 1f else 0.84f
    }

    updateBottomModeIcons()
    updateModeSelectionVisuals()

    updateActionButtonVisuals()

    setGenerating(isGenerating)
}

/** The action key's icon and background follow voice, AI, panel and field state. */
internal fun NboardImeService.updateActionButtonVisuals() {
    if (isVoiceListening || isVoiceStopping) {
        setKeyBackgroundIfChanged(actionButton, R.drawable.bg_ai_button)
        setIcon(actionButton, R.drawable.ic_mic_lucide, R.color.ai_text)
    } else if (isAiMode) {
        setKeyBackgroundIfChanged(actionButton, R.drawable.bg_ai_button)
        setIcon(actionButton, R.drawable.ic_circle_arrow_right_lucide, R.color.ai_text)
    } else if (isClipboardOpen || isEmojiMode) {
        setKeyBackgroundIfChanged(actionButton, R.drawable.bg_special_key)
        setIcon(actionButton, R.drawable.ic_move_left_lucide, R.color.key_text)
    } else {
        setKeyBackgroundIfChanged(actionButton, R.drawable.bg_special_key)
        setIcon(actionButton, resolveContextualActionIcon(), R.color.key_text)
    }
}

internal fun NboardImeService.applyBottomRowLayoutForClipboard(clipboardOpen: Boolean) {
    if (isGboardLayoutActive()) {
        updateBottomKeyLayout(modeSwitchButton, 1.18f, marginEndDp = KEY_HORIZONTAL_GAP_DP)
        updateBottomKeyLayout(aiModeButton, 1f, marginEndDp = KEY_HORIZONTAL_GAP_DP)
        updateBottomKeyLayout(leftPunctuationButton, 1f, marginEndDp = KEY_HORIZONTAL_GAP_DP)
        updateBottomKeyLayout(spaceButton, 4.7f, marginEndDp = KEY_HORIZONTAL_GAP_DP)
        updateBottomKeyLayout(rightPunctuationButton, 1f, marginEndDp = KEY_HORIZONTAL_GAP_DP)
        updateBottomKeyLayout(actionButton, 1.75f, marginEndDp = 0)
        return
    }
    updateBottomKeyLayout(modeSwitchButton, 1.2f, marginEndDp = KEY_HORIZONTAL_GAP_DP)
    updateBottomKeyLayout(aiModeButton, 1f, marginEndDp = KEY_HORIZONTAL_GAP_DP)
    updateBottomKeyLayout(spaceButton, if (clipboardOpen) 8.1f else 5.4f, marginEndDp = KEY_HORIZONTAL_GAP_DP)
    updateBottomKeyLayout(clipboardButton, 1f, marginEndDp = KEY_HORIZONTAL_GAP_DP)
    updateBottomKeyLayout(actionButton, if (clipboardOpen) 1.35f else 1.9f, marginEndDp = 0)
}

internal fun NboardImeService.updateBottomKeyLayout(view: View, weight: Float, marginEndDp: Int) {
    val params = view.layoutParams as? LinearLayout.LayoutParams ?: return
    if (params.weight == weight && params.marginEnd == dp(marginEndDp)) {
        return
    }
    params.weight = weight
    params.marginEnd = dp(marginEndDp)
    view.layoutParams = params
}

internal fun NboardImeService.updateBottomModeIcons() {
    setIcon(
        aiModeButton,
        if (isEmojiMode) R.drawable.ic_search_lucide else iconResForBottomMode(leftBottomMode),
        if (isEmojiMode) R.color.ai_text else R.color.key_text
    )
    if (!isGboardLayoutActive()) {
        setIcon(
            clipboardButton,
            if (isEmojiMode) R.drawable.ic_smile_lucide else iconResForBottomMode(rightBottomMode),
            R.color.key_text
        )
    }
}

internal fun NboardImeService.iconResForBottomMode(mode: BottomKeyMode): Int {
    return when (mode) {
        BottomKeyMode.AI -> R.drawable.ic_ai_custom
        BottomKeyMode.CLIPBOARD -> R.drawable.ic_clipboard_lucide
        BottomKeyMode.EMOJI -> R.drawable.ic_smile_lucide
        BottomKeyMode.LANGUAGE -> R.drawable.ic_globe_lucide
        BottomKeyMode.APOSTROPHE -> R.drawable.ic_apostrophe_custom
    }
}

internal fun NboardImeService.updateModeSelectionVisuals() {
    if (isGboardLayoutActive()) {
        val aiSelected = if (isEmojiMode) isEmojiSearchMode else isBottomModeSelected(leftBottomMode)
        styleModeButton(
            button = aiModeButton,
            selected = aiSelected,
            selectedBackgroundRes = if (leftBottomMode == BottomKeyMode.AI) {
                R.drawable.bg_mode_ai_selected
            } else {
                R.drawable.bg_mode_special_selected
            },
            normalBackgroundRes = if (leftBottomMode == BottomKeyMode.AI) {
                R.drawable.bg_ai_button
            } else {
                R.drawable.bg_special_key
            }
        )
        setKeyBackgroundIfChanged(leftPunctuationButton, R.drawable.bg_key)
        setKeyBackgroundIfChanged(rightPunctuationButton, R.drawable.bg_key)
        return
    }

    if (isEmojiMode) {
        styleModeButton(
            button = aiModeButton,
            selected = isEmojiSearchMode,
            selectedBackgroundRes = R.drawable.bg_mode_ai_selected,
            normalBackgroundRes = R.drawable.bg_ai_button
        )
        styleModeButton(
            button = clipboardButton,
            selected = true,
            selectedBackgroundRes = R.drawable.bg_mode_special_selected,
            normalBackgroundRes = R.drawable.bg_special_key
        )
        return
    }

    val aiSelected = isBottomModeSelected(leftBottomMode)
    val clipboardSelected = isBottomModeSelected(rightBottomMode)

    styleModeButton(
        button = aiModeButton,
        selected = aiSelected,
        selectedBackgroundRes = if (leftBottomMode == BottomKeyMode.AI) {
            R.drawable.bg_mode_ai_selected
        } else {
            R.drawable.bg_mode_special_selected
        },
        normalBackgroundRes = if (leftBottomMode == BottomKeyMode.AI) {
            R.drawable.bg_ai_button
        } else {
            R.drawable.bg_special_key
        }
    )
    styleModeButton(
        button = clipboardButton,
        selected = clipboardSelected,
        selectedBackgroundRes = if (rightBottomMode == BottomKeyMode.AI) {
            R.drawable.bg_mode_ai_selected
        } else {
            R.drawable.bg_mode_special_selected
        },
        normalBackgroundRes = if (rightBottomMode == BottomKeyMode.AI) {
            R.drawable.bg_ai_button
        } else {
            R.drawable.bg_special_key
        }
    )
}

internal fun NboardImeService.styleModeButton(
    button: ImageButton,
    selected: Boolean,
    selectedBackgroundRes: Int,
    normalBackgroundRes: Int
) {
    val backgroundRes = if (selected) selectedBackgroundRes else normalBackgroundRes
    val backgroundChanged = setKeyBackgroundIfChanged(button, backgroundRes)
    val icon = iconPresentations[button]
    val previous = modeButtonPresentations[button]
    if (!backgroundChanged && previous != null && previous.resource == backgroundRes &&
        previous.selected == selected && previous.icon === icon
    ) return
    button.drawable?.mutate()?.setTint(
        uiColor(
            if (backgroundRes == R.drawable.bg_ai_button || backgroundRes == R.drawable.bg_mode_ai_selected) {
                R.color.ai_text
            } else {
                R.color.key_text
            }
        )
    )
    applyReducedKeyIconOffset(button, selected)
    modeButtonPresentations[button] = ModeButtonPresentation(backgroundRes, selected, icon)
}

internal fun NboardImeService.applyReducedKeyIconOffset(button: ImageButton, selected: Boolean) {
    if (selected) {
        button.setPadding(dp(8), dp(11), dp(8), dp(5))
    } else {
        button.setPadding(dp(8), dp(8), dp(8), dp(8))
    }
}

internal fun NboardImeService.isBottomModeSelected(mode: BottomKeyMode): Boolean {
    return when (mode) {
        BottomKeyMode.AI -> isAiMode && isAiAllowedInCurrentContext()
        BottomKeyMode.CLIPBOARD -> isClipboardOpen
        BottomKeyMode.EMOJI -> isEmojiMode
        BottomKeyMode.LANGUAGE,
        BottomKeyMode.APOSTROPHE -> false
    }
}

internal fun NboardImeService.setGenerating(generating: Boolean) {
    isGenerating = generating
    val aiAllowed = isAiAllowedInCurrentContext()
    val gboardLayout = isGboardLayoutActive()
    aiPromptInput.isEnabled = aiAllowed && !generating
    actionButton.isEnabled = !generating
    modeSwitchButton.isEnabled = !generating
    leftPunctuationButton.isEnabled = !generating && gboardLayout
    aiModeButton.isEnabled = !generating && !(leftBottomMode == BottomKeyMode.AI && !aiAllowed)
    rightPunctuationButton.isEnabled = !generating && gboardLayout
    clipboardButton.isEnabled = !gboardLayout && !generating && !(rightBottomMode == BottomKeyMode.AI && !aiAllowed)
    aiPromptToggleButton.isEnabled = aiAllowed && !generating
    aiSummarizeButton.isEnabled = aiAllowed && !generating
    aiFixGrammarButton.isEnabled = aiAllowed && !generating
    aiExpandButton.isEnabled = aiAllowed && !generating
    aiToneButton.isEnabled = aiAllowed && !generating
    emojiSearchInput.isEnabled = !generating
    emojiSearchIconButton.isEnabled = !generating
    recentClipboardChip.isEnabled = !generating
    recentClipboardChevronButton.isEnabled = !generating
    syncAiProcessingAnimations()
    syncVoiceInputGlowAnimation()
}

internal fun NboardImeService.setVisibleAnimated(view: View, visible: Boolean) {
    KeyboardMotion.setPanelVisible(view, visible, dp(KeyboardMotion.PANEL_OFFSET_DP).toFloat())
}
