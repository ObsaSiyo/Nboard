package com.nboard.ime

import android.content.Intent
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.vosk.android.RecognitionListener
import java.util.Locale

private const val VOSK_TAG = "NboardVosk"

/** Dictation through the bundled free engine; used when the system has no on-device recognizer. */
internal fun NboardImeService.startVoskDictation() {
    val tag = typingFeatures.dictationLanguageTag.ifBlank { Locale.getDefault().toLanguageTag() }
    val model = voskModelForLanguage(tag) ?: run {
        toast("No free offline speech model exists for this dictation language yet")
        return
    }
    if (!VoskModelStore.isInstalled(this, model)) {
        toast("Download the free offline ${model.label} speech model in Typing settings")
        return
    }
    if (!hasRecordAudioPermission()) {
        toast("Enable microphone permission for Nboard in app settings")
        return
    }
    cancelVoiceStopJobs()
    resetVoiceTranscriptState()
    voiceLeadingPrefix = computeVoiceLeadingPrefix()
    isVoiceStopping = false
    isVoiceListening = true
    voskActive = true
    refreshVoiceUiState()
    val session = editorSessionId
    val generation = ++voskGeneration
    voskLoadJob?.cancel()
    voskLoadJob = serviceScope.launch(Dispatchers.IO) {
        val loaded = runCatching { voskEngine.load(this@startVoskDictation, model) }
        withContext(Dispatchers.Main) {
            if (generation != voskGeneration) return@withContext
            if (loaded.isFailure) {
                Log.w(VOSK_TAG, "Speech model failed to load", loaded.exceptionOrNull())
                finishVosk()
                toast("The offline speech model could not be loaded")
                return@withContext
            }
            if (!voskActive || !isVoiceListening || session != editorSessionId) return@withContext
            runCatching { voskEngine.start(voskListener(session, generation)) }.onFailure {
                Log.w(VOSK_TAG, "Dictation failed to start", it)
                finishVosk()
                toast("Offline dictation could not start")
            }
        }
    }
}

private fun NboardImeService.voskListener(session: Long, generation: Long) = object : RecognitionListener {
    private fun usable() = generation == voskGeneration && session == editorSessionId &&
        allowsEditorSwipeAndVoice()

    override fun onPartialResult(hypothesis: String?) {
        val text = parseVoskText(hypothesis, final = false)
        if (text.isNotBlank() && usable() && voskActive) commitVoiceTranscript(text, isFinal = false)
    }

    override fun onResult(hypothesis: String?) {
        if (!usable() || !voskActive) return
        val text = parseVoskText(hypothesis, final = true)
        if (text.isNotBlank()) commitVoiceTranscript(text, isFinal = true) else finalizeVoiceComposition()
        resetVoiceTranscriptState()
        voiceLeadingPrefix = computeVoiceLeadingPrefix()
    }

    override fun onFinalResult(hypothesis: String?) {
        if (generation != voskGeneration) return
        val text = parseVoskText(hypothesis, final = true)
        if (text.isNotBlank() && usable()) commitVoiceTranscript(text, isFinal = true)
        finishVosk()
    }

    override fun onError(exception: Exception?) {
        if (generation != voskGeneration) return
        Log.w(VOSK_TAG, "Recognizer error", exception)
        finishVosk()
        toast("Offline dictation stopped unexpectedly")
    }

    override fun onTimeout() = Unit
}

internal fun NboardImeService.finishVosk() {
    voskGeneration++
    voskLoadJob?.cancel()
    voskLoadJob = null
    voskActive = false
    cancelVoiceStopJobs()
    voskEngine.cancel()
    finalizeVoiceComposition()
    resetVoiceTranscriptState()
    isVoiceListening = false
    isVoiceStopping = false
    syncVoiceInputGlowAnimation()
    refreshVoiceUiState()
}

/** True when the Vosk engine owned the session and has handled the stop. */
internal fun NboardImeService.stopVoskInput(forceCancel: Boolean): Boolean {
    if (!voskActive) return false
    if (forceCancel) {
        // finishVosk cancels the recognizer and invalidates queued callbacks.
        finishVosk()
        return true
    }
    if (isVoiceStopping) return true
    isVoiceStopping = true
    refreshVoiceUiState()
    voiceReleaseStopJob = serviceScope.launch(Dispatchers.Main) {
        delay(VOICE_RELEASE_GRACE_MS)
        voskEngine.stop() // posts onFinalResult to the main thread
        isVoiceListening = false
        syncVoiceInputGlowAnimation()
        if (voskActive) scheduleVoiceFinalizeFallback()
    }
    return true
}

/** Frees the native model off the main thread: release waits for any model load still in progress. */
internal fun NboardImeService.releaseVoskModelAsync() {
    val engine = voskEngine
    Thread({ engine.release() }, "nboard-vosk-release").start()
}

internal fun NboardImeService.requestVoskModelFromSettings() {
    toast("Open Typing settings > Offline speech model to download the free model")
    startActivity(Intent(this, TypingPreferencesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
