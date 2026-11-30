package com.nboard.ime

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import androidx.core.view.isVisible
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

internal fun NboardImeService.syncAiProcessingAnimations() {
    val shouldAnimate = isGenerating && isAiMode && aiPromptRow.isVisible && KeyboardMotion.animationsEnabled()
    if (shouldAnimate) {
        startAiProcessingAnimations()
    } else {
        stopAiProcessingAnimations()
    }
}

internal fun NboardImeService.startAiProcessingAnimations() {
    if (!KeyboardMotion.animationsEnabled()) {
        stopAiProcessingAnimations()
        return
    }
    if (!isAiPromptShimmerInitialized() || !isAiPromptInputInitialized()) {
        return
    }

    if (aiPillShimmerAnimator == null) {
        aiPromptShimmer.post {
            if (!KeyboardMotion.animationsEnabled() || !isGenerating || !isAiMode || !aiPromptRow.isVisible) {
                return@post
            }
            val stripWidth = aiPromptShimmer.width.toFloat().takeIf { it > 0f } ?: dp(84).toFloat()
            val travel = aiPromptRow.width.toFloat().takeIf { it > 0f } ?: return@post
            aiPromptShimmer.layoutParams = aiPromptShimmer.layoutParams.apply {
                height = aiPromptRow.height
            }
            aiPromptShimmer.isVisible = true
            aiPillShimmerAnimator?.cancel()
            aiPillShimmerAnimator = ValueAnimator.ofFloat(-stripWidth, travel + stripWidth).apply {
                duration = 1100L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                addUpdateListener { animator ->
                    aiPromptShimmer.translationX = animator.animatedValue as Float
                }
                start()
            }
        }
    }

    if (aiTextPulseAnimator == null) {
        val baseColor = uiColor(R.color.ai_text)
        val pulseColor = uiColor(R.color.ai_text_shine)
        aiTextPulseAnimator = ValueAnimator.ofObject(ArgbEvaluator(), baseColor, pulseColor, baseColor).apply {
            duration = 900L
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { animator ->
                aiPromptInput.setTextColor((animator.animatedValue as Int))
            }
            start()
        }
    }
}

internal fun NboardImeService.stopAiProcessingAnimations() {
    aiPillShimmerAnimator?.cancel()
    aiPillShimmerAnimator = null
    if (isAiPromptShimmerInitialized()) {
        aiPromptShimmer.isVisible = false
        aiPromptShimmer.translationX = 0f
    }

    aiTextPulseAnimator?.cancel()
    aiTextPulseAnimator = null
    if (isAiPromptInputInitialized()) {
        aiPromptInput.setTextColor(uiColor(R.color.ai_text))
    }
}

internal fun NboardImeService.animateAiResultText() {
    if (!isAiPromptInputInitialized()) {
        return
    }

    aiTextPulseAnimator?.cancel()
    aiTextPulseAnimator = null

    val baseColor = uiColor(R.color.ai_text)
    if (!KeyboardMotion.animationsEnabled()) {
        aiPromptInput.setTextColor(baseColor)
        return
    }
    val flashColor = uiColor(R.color.ai_text_shine)
    ValueAnimator.ofObject(ArgbEvaluator(), flashColor, baseColor).apply {
        duration = 420L
        addUpdateListener { animator ->
            aiPromptInput.setTextColor(animator.animatedValue as Int)
        }
        start()
    }
}


private data class AiSelectionSnapshot(
    val selectedText: String,
    val selectionStart: Int?,
    val selectionEnd: Int?,
    val textBeforeCursor: String?,
    val textAfterCursor: String?
)

private fun InputConnection.captureAiSelection(): AiSelectionSnapshot? {
    val selectedText = getSelectedText(0)?.toString() ?: return null
    val extracted = getExtractedText(ExtractedTextRequest(), 0)
    return AiSelectionSnapshot(
        selectedText = selectedText,
        selectionStart = extracted?.selectionStart,
        selectionEnd = extracted?.selectionEnd,
        textBeforeCursor = getTextBeforeCursor(64, 0)?.toString(),
        textAfterCursor = getTextAfterCursor(64, 0)?.toString()
    )
}

private fun NboardImeService.ownsAiResult(
    sessionId: Long,
    connection: InputConnection,
    editorInfo: EditorInfo?,
    selection: AiSelectionSnapshot?,
    job: Job
): Boolean =
    aiGenerationJob === job &&
        job.isActive &&
        editorSessionId == sessionId &&
        currentInputConnection === connection &&
        currentInputEditorInfo === editorInfo &&
        isAiAllowedInCurrentContext() &&
        (selection == null || connection.captureAiSelection() == selection)

internal fun NboardImeService.cancelAiGeneration() {
    val job = aiGenerationJob
    aiGenerationJob = null
    job?.cancel()
    if (isGenerating) {
        if (isAiPromptInputInitialized()) {
            setGenerating(false)
        } else {
            isGenerating = false
        }
    }
}

internal fun NboardImeService.submitAiPrompt() {
    if (isGenerating || !isAiAllowedInCurrentContext()) return

    val prompt = aiPromptInput.text?.toString()?.trim().orEmpty()
    if (prompt.isBlank()) {
        toast("Enter a prompt first")
        return
    }

    val connection = currentInputConnection ?: run {
        aiPromptInput.error = "No text field focused"
        return
    }
    val selection = connection.captureAiSelection()?.takeIf { it.selectedText.isNotBlank() }
    val selectedText = selection?.selectedText?.trim().orEmpty()
    val resolvedPrompt = if (selectedText.isBlank()) {
        prompt
    } else {
        buildLanguagePreservingSelectionPrompt(prompt, selectedText)
    }

    if (!textGenerationClient.isConfigured) {
        toast("Configure the selected AI provider in Nboard settings")
        return
    }

    val sessionId = editorSessionId
    val editorInfo = currentInputEditorInfo
    aiPromptInput.error = null
    setGenerating(true)
    val job = serviceScope.launch(start = CoroutineStart.LAZY) {
        val runningJob = coroutineContext[Job]!!
        try {
            val result = textGenerationClient.generateText(
                prompt = resolvedPrompt,
                systemInstruction = AI_PROMPT_SYSTEM_INSTRUCTION,
                outputCharLimit = AI_REPLY_CHAR_LIMIT
            )
            if (!ownsAiResult(sessionId, connection, editorInfo, selection, runningJob)) return@launch
            result
                .onSuccess { responseText ->
                    connection.commitText(responseText, 1)
                    aiPromptInput.text?.clear()
                    animateAiResultText()
                }
                .onFailure { error ->
                    if (error is CancellationException) return@onFailure
                    val message = error.message ?: "AI request failed"
                    aiPromptInput.error = message
                    toast(message)
                }
        } finally {
            if (aiGenerationJob === runningJob) {
                aiGenerationJob = null
                setGenerating(false)
            }
        }
    }
    aiGenerationJob = job
    job.start()
}

internal fun NboardImeService.runQuickAiAction(action: QuickAiAction, instruction: String? = null) {
    if (isGenerating || !isAiAllowedInCurrentContext()) return

    if (!textGenerationClient.isConfigured) {
        toast("Configure the selected AI provider in Nboard settings")
        return
    }

    val connection = currentInputConnection ?: return
    val selection = connection.captureAiSelection()
    val sourceText = selection?.selectedText?.trim().orEmpty()

    if (sourceText.isBlank()) {
        toast("Select text first")
        return
    }

    val sessionId = editorSessionId
    val editorInfo = currentInputEditorInfo
    val prompt = when (action) {
        QuickAiAction.SUMMARIZE -> buildLanguagePreservingSelectionPrompt(
            instruction = "Summarize this text.",
            selectedText = sourceText
        )
        QuickAiAction.FIX_GRAMMAR -> buildLanguagePreservingSelectionPrompt(
            instruction = "Fix grammar and spelling while keeping the same meaning.",
            selectedText = sourceText
        )
        QuickAiAction.EXPAND -> buildLanguagePreservingSelectionPrompt(
            instruction = "Expand this text with more detail while keeping the same meaning.",
            selectedText = sourceText
        )
        QuickAiAction.TONE -> buildLanguagePreservingSelectionPrompt(
            instruction = instruction ?: return,
            selectedText = sourceText
        )
    }

    aiPromptInput.error = null
    setGenerating(true)
    val job = serviceScope.launch(start = CoroutineStart.LAZY) {
        val runningJob = coroutineContext[Job]!!
        try {
            val result = textGenerationClient.generateText(
                prompt = prompt,
                systemInstruction = AI_QUICK_ACTION_SYSTEM_INSTRUCTION,
                outputCharLimit = AI_PILL_CHAR_LIMIT
            )
            if (!ownsAiResult(sessionId, connection, editorInfo, selection, runningJob)) return@launch
            result
                .onSuccess { responseText ->
                    connection.commitText(responseText, 1)
                    aiPromptInput.setText(responseText)
                    aiPromptInput.setSelection(aiPromptInput.text?.length ?: 0)
                    animateAiResultText()
                }
                .onFailure { error ->
                    if (error is CancellationException) return@onFailure
                    val message = error.message ?: "AI request failed"
                    aiPromptInput.error = message
                    toast(message)
                }
        } finally {
            if (aiGenerationJob === runningJob) {
                aiGenerationJob = null
                setGenerating(false)
            }
        }
    }
    aiGenerationJob = job
    job.start()
}

internal fun NboardImeService.buildLanguagePreservingSelectionPrompt(
    instruction: String,
    selectedText: String
): String {
    return buildString {
        append("Apply this instruction to the selected text and return only the transformed result.\n")
        append("Keep the output in the same language as the selected text.\n")
        append("Do not translate unless the instruction explicitly asks for translation.\n")
        append("Instruction: ")
        append(instruction.trim())
        append("\n\nSelected text:\n")
        append(selectedText)
    }
}
