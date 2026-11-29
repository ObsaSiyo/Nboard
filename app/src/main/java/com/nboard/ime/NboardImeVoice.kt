package com.nboard.ime

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale


internal fun NboardImeService.startVoiceInput() {
        if (!voiceInputEnabled) {
            toast("Enable Voice recognition in Nboard settings")
            return
        }
        if (isVoiceListening || isVoiceStopping) return
        if (!isVoiceInputLongPressAvailable()) {
            toast("Dictation is unavailable in this field or keyboard mode")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        ) {
            toast("On-device dictation is unavailable on this device (Android 12 or later required)")
            return
        }
        if (!hasRecordAudioPermission()) {
            toast("Enable microphone permission for Nboard in app settings")
            return
        }

        val recognizer = ensureVoiceRecognizer() ?: return
        cancelVoiceStopJobs()
        resetVoiceTranscriptState()
        voiceLeadingPrefix = computeVoiceLeadingPrefix()
        voiceShouldAutoRestart = true
        isVoiceStopping = false
        isVoiceListening = true
        refreshVoiceUiState()
        runCatching {
            recognizer.startListening(buildVoiceRecognizerIntent())
        }.onFailure {
            Log.w(TAG, "Failed to start on-device dictation", it)
            voiceShouldAutoRestart = false
            isVoiceListening = false
            isVoiceStopping = false
            refreshVoiceUiState()
            toast("On-device dictation could not start; install speech language support in system settings")
        }
    }

internal fun NboardImeService.requestOfflineVoiceModelDownload() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
    ) {
        toast("Android 13 or later with on-device speech recognition is required to request a voice model")
        return
    }
    val recognizer = ensureVoiceRecognizer() ?: return
    runCatching {
        recognizer.triggerModelDownload(buildVoiceRecognizerIntent())
    }.onSuccess {
        toast("Voice model download requested from Android; availability depends on system speech services")
    }.onFailure {
        Log.w(TAG, "Failed to request offline voice model", it)
        toast("Android could not request the offline voice model")
    }
}

internal fun NboardImeService.stopVoiceInput(forceCancel: Boolean) {
        val recognizer = activeVoiceRecognizer
        if (!forceCancel && !isVoiceListening && !isVoiceStopping) {
            return
        }
        cancelVoiceStopJobs()
        voiceShouldAutoRestart = false

        if (forceCancel) {
            isVoiceListening = false
            isVoiceStopping = false
            runCatching {
                recognizer?.cancel()
            }.onFailure {
                Log.w(TAG, "Failed to cancel voice input", it)
            }
            finalizeVoiceComposition()
            resetVoiceTranscriptState()
            refreshVoiceUiState()
            return
        }

        if (isVoiceStopping) {
            return
        }

        if (recognizer == null) {
            finalizeVoiceComposition()
            isVoiceListening = false
            isVoiceStopping = false
            resetVoiceTranscriptState()
            refreshVoiceUiState()
            return
        }

        isVoiceStopping = true
        refreshVoiceUiState()
        voiceReleaseStopJob = serviceScope.launch(Dispatchers.Main) {
            delay(VOICE_RELEASE_GRACE_MS)
            runCatching {
                recognizer.stopListening()
            }.onFailure {
                Log.w(TAG, "Failed to stop voice input", it)
            }
            isVoiceListening = false
            syncVoiceInputGlowAnimation()
            scheduleVoiceFinalizeFallback()
        }
    }

internal fun NboardImeService.cancelVoiceStopJobs() {
        voiceReleaseStopJob?.cancel()
        voiceReleaseStopJob = null
        voiceFinalizeFallbackJob?.cancel()
        voiceFinalizeFallbackJob = null
    }

internal fun NboardImeService.scheduleVoiceFinalizeFallback() {
        voiceFinalizeFallbackJob?.cancel()
        voiceFinalizeFallbackJob = serviceScope.launch(Dispatchers.Main) {
            delay(VOICE_FINALIZE_FALLBACK_MS)
            if (!isVoiceStopping) {
                return@launch
            }
            finalizeVoiceComposition()
            isVoiceListening = false
            isVoiceStopping = false
            voiceShouldAutoRestart = false
            resetVoiceTranscriptState()
            refreshVoiceUiState()
        }
    }

internal fun NboardImeService.ensureVoiceRecognizer(): SpeechRecognizer? {
        activeVoiceRecognizer?.let { return it }
        return runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
            ) {
                return null
            }
            val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            val ownerSession = editorSessionId

            recognizer.also {
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit

                    override fun onPartialResults(partialResults: Bundle?) {
                        serviceScope.launch(Dispatchers.Main.immediate) {
                            if (recognizer !== activeVoiceRecognizer || ownerSession != editorSessionId ||
                                (!isVoiceListening && !isVoiceStopping) || !allowsEditorSwipeAndVoice()
                            ) {
                                return@launch
                            }
                            val transcript = extractVoiceTranscript(partialResults)
                            if (transcript.isBlank()) {
                                return@launch
                            }
                            commitVoiceTranscript(transcript, isFinal = false)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        serviceScope.launch(Dispatchers.Main.immediate) {
                            if (recognizer !== activeVoiceRecognizer || ownerSession != editorSessionId ||
                                (!isVoiceListening && !isVoiceStopping) || !allowsEditorSwipeAndVoice()
                            ) return@launch
                            cancelVoiceStopJobs()
                            val transcript = extractVoiceTranscript(results)
                            if (transcript.isNotBlank()) {
                                commitVoiceTranscript(transcript, isFinal = true)
                            } else {
                                finalizeVoiceComposition()
                            }
                            val continueListening = isVoiceListening && voiceShouldAutoRestart && !isVoiceStopping
                            resetVoiceTranscriptState()
                            if (continueListening) {
                                voiceLeadingPrefix = computeVoiceLeadingPrefix()
                                restartVoiceListening()
                            } else {
                                isVoiceListening = false
                                isVoiceStopping = false
                                voiceShouldAutoRestart = false
                                syncVoiceInputGlowAnimation()
                                refreshVoiceUiState()
                            }
                        }
                    }

                    override fun onError(error: Int) {
                        serviceScope.launch(Dispatchers.Main.immediate) {
                            if (recognizer !== activeVoiceRecognizer || ownerSession != editorSessionId ||
                                (!isVoiceListening && !isVoiceStopping) || !allowsEditorSwipeAndVoice()
                            ) return@launch
                            if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                                error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                                error == SpeechRecognizer.ERROR_CLIENT ||
                                error == SpeechRecognizer.ERROR_SERVER) {
                                Log.w(TAG, "On-device dictation unavailable: $error")
                                voiceShouldAutoRestart = false
                                isVoiceListening = false
                                isVoiceStopping = false
                                finalizeVoiceComposition()
                                resetVoiceTranscriptState()
                                refreshVoiceUiState()
                                toast("On-device speech language unavailable; install it in Android speech settings")
                                return@launch
                            }
                            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                                Log.w(TAG, "Voice input permission denied by recognizer")
                                voiceShouldAutoRestart = false
                                isVoiceListening = false
                                isVoiceStopping = false
                                finalizeVoiceComposition()
                                resetVoiceTranscriptState()
                                refreshVoiceUiState()
                                toast("Microphone permission is required for voice input")
                                return@launch
                            }
                            val canRestart = isVoiceListening && voiceShouldAutoRestart && !isVoiceStopping
                            if (!canRestart) {
                                finalizeVoiceComposition()
                                voiceShouldAutoRestart = false
                                isVoiceListening = false
                                isVoiceStopping = false
                                resetVoiceTranscriptState()
                                syncVoiceInputGlowAnimation()
                                refreshVoiceUiState()
                                return@launch
                            }
                            Log.w(TAG, "Voice input error: $error")
                            finalizeVoiceComposition()
                            resetVoiceTranscriptState()
                            voiceLeadingPrefix = computeVoiceLeadingPrefix()
                            restartVoiceListening()
                        }
                    }
                })
            }
        }.onFailure {
            Log.e(TAG, "Failed to initialize voice recognizer", it)
            toast("Voice input failed to initialize")
        }.getOrNull()
            ?.also { activeVoiceRecognizer = it }
    }

internal fun NboardImeService.restartVoiceListening() {
        val session = editorSessionId
        val owner = activeVoiceRecognizer ?: return
        serviceScope.launch(Dispatchers.Main) {
            delay(VOICE_RESTART_DELAY_MS)
            if (session != editorSessionId || owner !== activeVoiceRecognizer ||
                !isVoiceListening || !voiceShouldAutoRestart || isVoiceStopping) {
                return@launch
            }
            val recognizer = owner
            runCatching {
                recognizer.startListening(buildVoiceRecognizerIntent())
            }.onFailure {
                Log.w(TAG, "Failed to restart voice input", it)
                voiceShouldAutoRestart = false
                isVoiceListening = false
                isVoiceStopping = false
                refreshVoiceUiState()
            }
        }
    }

internal fun NboardImeService.destroyVoiceRecognizer() {
        cancelVoiceStopJobs()
        activeVoiceRecognizer?.let { recognizer ->
            runCatching { recognizer.destroy() }
        }
        activeVoiceRecognizer = null
    }

internal fun NboardImeService.buildVoiceRecognizerIntent(): Intent {
        val languageTag = typingFeatures.dictationLanguageTag.ifBlank { Locale.getDefault().toLanguageTag() }
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_LATENCY)
            }
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 950L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 0L)
        }
    }

internal fun NboardImeService.extractVoiceTranscript(bundle: Bundle?): String {
        val result = bundle
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
            .orEmpty()
        return result.trim()
    }

internal fun NboardImeService.commitVoiceTranscript(transcript: String, isFinal: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            serviceScope.launch(Dispatchers.Main.immediate) {
                commitVoiceTranscript(transcript, isFinal)
            }
            return
        }
        if (!allowsEditorSwipeAndVoice()) return
        val normalized = transcript.trim()
        if (normalized.isBlank()) {
            if (isFinal) {
                finalizeVoiceComposition()
            }
            return
        }
        if (normalized == voiceLastTranscript && !isFinal) {
            return
        }
        // Keep partial recognition out of the editor: a later final editing command must
        // not overwrite selected text merely because its partial result looked like prose.
        if (!isFinal) {
            voiceLastTranscript = normalized
            renderVoiceTranscriptPreview(normalized)
            return
        }
        val inputConnection = currentInputConnection ?: return
        val result = DictationCommands.parse(
            normalized, typingFeatures.dictationLanguageTag, final = true,
            allowCommands = allowsEditorSwipeAndVoice() && allowsEditorPrediction() && allowsEditorLearning()
        )
        if (result !is DictationResult.Text) {
            handleDictationCommand(result)
            voiceLastTranscript = ""
            renderPhraseSuggestion()
            return
        }
        val text = result.value
        val composingText = voiceLeadingPrefix + text
        if (composingText.isNotEmpty()) {
            inputConnection.setComposingText(composingText, 1)
            voiceHasActiveComposition = true
        }
        if (isFinal) {
            inputConnection.finishComposingText()
            voiceHasActiveComposition = false
        }
        voiceLastTranscript = normalized
        pendingAutoCorrection = null
        refreshAutoShiftFromContextAndRerender()
    }

internal fun NboardImeService.handleDictationCommand(command: DictationResult) {
    if (!allowsEditorSwipeAndVoice() || !allowsEditorPrediction() || !allowsEditorLearning()) return
    val connection = currentInputConnection ?: return
    if (command !is DictationResult.Stop && !connection.getSelectedText(0).isNullOrEmpty()) {
        toast("Clear the selection before using a spoken editing command")
        return
    }
    when (command) {
        is DictationResult.Select, is DictationResult.Delete -> {
            val phrase = when (command) {
                is DictationResult.Select -> command.phrase
                is DictationResult.Delete -> command.phrase
                else -> return
            }
            val before = connection.getTextBeforeCursor(2048, 0)?.toString().orEmpty()
            val length = DictationCommands.suffixToEdit(before, phrase)
            if (length == null) {
                toast("Phrase not immediately before cursor; no edit made")
                return
            }
            if (command is DictationResult.Delete) {
                if (!connection.deleteSurroundingText(length, 0)) toast("Editor did not delete the phrase")
            } else {
                val extracted = connection.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
                val caret = extracted?.let { it.startOffset + it.selectionStart } ?: -1
                if (caret < length || extracted == null || extracted.selectionEnd != extracted.selectionStart ||
                    !connection.setSelection(caret - length, caret)
                ) toast("Editor does not support selecting this phrase")
            }
        }
        DictationResult.DeleteLastWord -> {
            val before = connection.getTextBeforeCursor(2048, 0)?.toString().orEmpty()
            val length = DictationCommands.lastWordLength(before)
            if (length == null || !connection.deleteSurroundingText(length, 0)) {
                toast("No last word to delete, or editor refused the edit")
            }
        }
        DictationResult.Undo, DictationResult.Redo -> {
            val action = if (command == DictationResult.Undo) android.R.id.undo else android.R.id.redo
            if (!connection.performContextMenuAction(action)) {
                toast("This app does not support ${if (command == DictationResult.Undo) "undo" else "redo"}")
            }
        }
        DictationResult.Stop -> stopVoiceInput(forceCancel = true)
        is DictationResult.Text -> Unit
    }
    pendingAutoCorrection = null
    refreshAutoShiftFromContextAndRerender()
}

internal fun NboardImeService.finalizeVoiceComposition() {
        if (!voiceHasActiveComposition) {
            return
        }
        currentInputConnection?.finishComposingText()
        voiceHasActiveComposition = false
    }

internal fun NboardImeService.computeVoiceLeadingPrefix(): String {
        val beforeCursor = currentInputConnection?.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        if (beforeCursor.isBlank()) {
            return ""
        }
        return if (beforeCursor.last().isWhitespace()) "" else " "
    }

internal fun NboardImeService.resetVoiceTranscriptState() {
        voiceLastTranscript = ""
        voiceLeadingPrefix = ""
        voiceHasActiveComposition = false
    }

internal fun NboardImeService.hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }
