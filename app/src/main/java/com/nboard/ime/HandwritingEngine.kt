package com.nboard.ime

import android.content.Context
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import java.util.Locale

/** Owns model and recognition lifecycles; only plain handwriting data crosses into the view. */
internal class HandwritingEngine(context: Context, private val onStateChanged: (HandwritingState) -> Unit) : HandwritingActions {
    private val prefs = context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE)
    private val identifiers = DigitalInkRecognitionModelIdentifier.allModelIdentifiers()
        .filter { identifier ->
            val tag = identifier.languageTag
            !tag.contains("gesture", ignoreCase = true) &&
                tag != "zxx-Zsym-x-autodraw" && tag != "zxx-Zsym-x-emoji" &&
                tag != "zxx-Zsym-x-shapes" && identifier.languageSubtag != "zxx"
        }
        .sortedWith(compareBy({ modelLabel(it) }, { it.languageTag }))
    private val manager = RemoteModelManager.getInstance()
    private var recognizer: DigitalInkRecognizer? = null
    private var generation = 0L
    private var inkGeneration = 0L
    private var recognizing = false

    override var state: HandwritingState
        private set

    init {
        val saved = prefs.getString(PREF_MODEL, null)
        val selected = if (identifiers.isEmpty()) -1 else
            identifiers.indexOfFirst { it.languageTag == saved }.takeIf { it >= 0 }
                ?: identifiers.indexOfFirst { it.languageTag == Locale.getDefault().toLanguageTag() }
                    .takeIf { it >= 0 }
                ?: identifiers.indexOfFirst { it.languageSubtag == Locale.getDefault().language }
                    .takeIf { it >= 0 }
                ?: 0
        state = HandwritingState(
            models = identifiers.map { HandwritingModel(it.languageTag, modelLabel(it)) },
            selectedIndex = selected,
            status = if (selected < 0) "No handwriting language models available on this device." else ""
        )
    }

    override fun start() {
        if (!state.closed && state.selectedIndex >= 0) checkDownloadState()
    }

    override fun selectLanguage(index: Int) {
        if (state.closed || index !in identifiers.indices || index == state.selectedIndex) return
        generation++
        inkGeneration++
        recognizer?.close()
        recognizer = null
        recognizing = false
        prefs.edit().putString(PREF_MODEL, identifiers[index].languageTag).apply()
        publish(state.copy(selectedIndex = index, downloaded = false, busy = false, hasInk = false,
            candidates = emptyList(), candidateVersion = state.candidateVersion + 1))
        checkDownloadState()
    }

    override fun download() = manageModel(deleteModel = false)

    override fun delete() = manageModel(deleteModel = true)

    override fun inkChanged(hasStrokes: Boolean) {
        if (state.closed) return
        inkGeneration++
        if (!recognizing && state.hasInk == hasStrokes && state.candidates.isEmpty()) return
        val wasRecognizing = recognizing
        recognizing = false
        publish(state.copy(hasInk = hasStrokes, candidates = emptyList(),
            candidateVersion = state.candidateVersion + 1,
            busy = if (wasRecognizing) false else state.busy,
            status = if (wasRecognizing) "Handwriting changed. Recognize again." else state.status))
    }

    override fun recognize(strokes: List<List<HandwritingPoint>>) {
        val index = state.selectedIndex
        if (state.closed || index < 0 || state.busy || !state.downloaded || !state.hasInk || strokes.isEmpty()) return
        val identifier = identifiers[index]
        val token = generation
        val inkToken = inkGeneration
        val ink = Ink.builder().also { builder ->
            strokes.forEach { points ->
                builder.addStroke(Ink.Stroke.builder().also { stroke ->
                    points.forEach { stroke.addPoint(Ink.Point.create(it.x, it.y, it.time)) }
                }.build())
            }
        }.build()
        recognizing = true
        publish(state.copy(busy = true, status = "Recognizing handwriting on this device…",
            candidates = emptyList(), candidateVersion = state.candidateVersion + 1))
        try {
            val client = recognizer ?: DigitalInkRecognition.getClient(
                DigitalInkRecognizerOptions.builder(model(identifier)).build()
            ).also { recognizer = it }
            client.recognize(ink).addOnSuccessListener { result ->
                if (!active(token, index) || inkGeneration != inkToken) return@addOnSuccessListener
                recognizing = false
                val texts = result.candidates.map { it.text }.filter { it.isNotEmpty() }.distinct()
                publish(state.copy(busy = false, candidates = texts,
                    candidateVersion = state.candidateVersion + 1,
                    status = if (texts.isEmpty()) "No handwriting recognized. Try writing again." else
                        "Choose a recognized candidate:"))
            }.addOnFailureListener { error ->
                if (!active(token, index) || inkGeneration != inkToken) return@addOnFailureListener
                recognizing = false
                publish(state.copy(busy = false,
                    status = "Recognition failed: ${error.localizedMessage ?: "unknown error"}"))
            }
        } catch (error: Exception) {
            if (!active(token, index) || inkGeneration != inkToken) return
            recognizing = false
            publish(state.copy(busy = false,
                status = "Recognition failed: ${error.localizedMessage ?: "unknown error"}"))
        }
    }

    /** Rejects callbacks from candidate buttons rendered for an earlier ink/model. */
    override fun candidateAt(index: Int, version: Long): String? =
        if (!state.closed && state.hasInk && state.candidateVersion == version)
            state.candidates.getOrNull(index) else null

    override fun close() {
        if (state.closed) return
        generation++
        inkGeneration++
        recognizing = false
        recognizer?.close()
        recognizer = null
        publish(state.copy(closed = true, hasInk = false, busy = false,
            candidates = emptyList(), candidateVersion = state.candidateVersion + 1))
    }

    private fun checkDownloadState() {
        val index = state.selectedIndex
        if (index < 0) return
        val token = generation
        val identifier = identifiers[index]
        publish(state.copy(busy = true, status = "Checking ${state.models[index].label} model…"))
        manager.isModelDownloaded(model(identifier))
            .addOnSuccessListener { exists ->
                if (!active(token, index)) return@addOnSuccessListener
                publish(state.copy(busy = false, downloaded = exists,
                    status = if (exists) "Model ready. Recognition stays on this device." else
                        "Model not downloaded. Tap Download model to enable offline recognition."))
            }
            .addOnFailureListener { error ->
                if (!active(token, index)) return@addOnFailureListener
                publish(state.copy(busy = false, downloaded = false,
                    status = "Could not check model: ${error.localizedMessage ?: "unknown error"}"))
            }
    }

    private fun manageModel(deleteModel: Boolean) {
        val index = state.selectedIndex
        if (state.closed || index < 0 || state.busy || (deleteModel && !state.downloaded) ||
            (!deleteModel && state.downloaded)) return
        val identifier = identifiers[index]
        val token = ++generation
        publish(state.copy(busy = true, candidates = emptyList(),
            candidateVersion = state.candidateVersion + 1,
            status = if (deleteModel) "Deleting ${state.models[index].label} model…" else
                "Downloading ${state.models[index].label} model…"))
        val task = if (deleteModel) manager.deleteDownloadedModel(model(identifier)) else
            manager.download(model(identifier), DownloadConditions.Builder().build())
        task.addOnSuccessListener {
            if (!active(token, index)) return@addOnSuccessListener
            if (deleteModel) {
                recognizer?.close()
                recognizer = null
            }
            publish(state.copy(busy = false, downloaded = !deleteModel,
                status = if (deleteModel) "Model deleted from this device." else
                    "Model downloaded. Recognition stays on this device."))
        }.addOnFailureListener { error ->
            if (!active(token, index)) return@addOnFailureListener
            publish(state.copy(busy = false,
                status = "${if (deleteModel) "Delete" else "Download"} failed: ${error.localizedMessage ?: "unknown error"}"))
        }
    }

    private fun active(token: Long, index: Int) =
        !state.closed && generation == token && state.selectedIndex == index

    private fun publish(next: HandwritingState) {
        state = next
        onStateChanged(next)
    }

    private fun model(identifier: DigitalInkRecognitionModelIdentifier) =
        DigitalInkRecognitionModel.builder(identifier).build()

    private fun modelLabel(identifier: DigitalInkRecognitionModelIdentifier): String {
        val tag = identifier.languageTag
        val name = Locale.forLanguageTag(tag).getDisplayName(Locale.getDefault()).ifBlank { tag }
        return "$name ($tag)"
    }

    private companion object {
        const val PREF_MODEL = "handwriting_model_language_tag"
    }
}
