package com.nboard.ime

import android.animation.ValueAnimator
import androidx.core.view.isVisible

internal fun NboardImeService.renderVoiceTranscriptPreview(transcript: String) {
    phraseSuggestionButton?.apply {
        text = transcript
        isVisible = true
        setOnClickListener(null)
    }
}
internal fun NboardImeService.syncVoiceInputGlowAnimation() {
        stopVoiceInputGlowAnimation()
        syncVoiceActionPulseAnimation()
    }

internal fun NboardImeService.syncVoiceActionPulseAnimation() {
    if (!isActionButtonInitialized()) {
            return
        }
        val shouldPulse = (isVoiceListening || isVoiceStopping) && KeyboardMotion.animationsEnabled()
        if (!shouldPulse) {
            stopVoiceActionPulseAnimation()
            return
        }
        startVoiceActionPulseAnimation(stopping = isVoiceStopping)
    }

internal fun NboardImeService.startVoiceActionPulseAnimation(stopping: Boolean) {
        if (!KeyboardMotion.animationsEnabled()) {
            stopVoiceActionPulseAnimation()
            return
        }
        if (voiceActionPulseAnimator != null && voiceActionPulseForStopping == stopping) {
            return
        }
        stopVoiceActionPulseAnimation()
        voiceActionPulseForStopping = stopping
        val minScale = if (stopping) 1.01f else 1.03f
        val maxScale = if (stopping) 1.06f else 1.1f
        val minAlpha = if (stopping) 0.92f else 0.96f
        voiceActionPulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (stopping) 720L else 560L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener { animator ->
                val progress = animator.animatedValue as Float
                val scale = minScale + ((maxScale - minScale) * progress)
                actionButton.scaleX = scale
                actionButton.scaleY = scale
                actionButton.alpha = minAlpha + ((1f - minAlpha) * progress)
            }
            start()
        }
    }

internal fun NboardImeService.stopVoiceActionPulseAnimation() {
        voiceActionPulseAnimator?.cancel()
        voiceActionPulseAnimator = null
    if (isActionButtonInitialized()) {
            actionButton.scaleX = 1f
            actionButton.scaleY = 1f
            actionButton.alpha = 1f
        }
    }

internal fun NboardImeService.stopVoiceInputGlowAnimation() {
        voiceGlowAnimator?.cancel()
        voiceGlowAnimator = null
    if (isVoiceInputGlowInitialized()) {
            voiceInputGlow.isVisible = false
            voiceInputGlow.alpha = 0f
        }
    }

internal fun NboardImeService.refreshVoiceUiState() {
    if (isActionButtonInitialized()) {
            refreshUi()
        } else {
            syncVoiceInputGlowAnimation()
        }
    }
