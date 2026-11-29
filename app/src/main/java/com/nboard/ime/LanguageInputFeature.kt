package com.nboard.ime

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class LanguageState(
    val sources: List<LanguageModelSource> = DEFAULT_LANGUAGE_MODELS,
    val installed: Set<String> = emptySet(),
    val selectedId: String = "",
    val preedit: String = "",
    val candidates: List<LanguageCandidate> = emptyList(),
    val editor: FeatureEditorSnapshot? = null,
    val generation: Long = 0,
    val busy: Boolean = false,
    val modelRequestId: Long = 0,
    val pendingModelId: String? = null,
    val sourceRequestId: Long = 0,
    val pendingSourcePrior: List<LanguageModelSource>? = null,
    val selectionRequestId: Long = 0,
    val pendingSelectionId: Long? = null,
    val selectionBefore: String = "",
    val message: String = "",
    val customCode: String = "",
    val customUrl: String = "",
    val customAttribution: String = "",
    val customLicense: String = ""
) {
    val selected: LanguageModelSource? get() = sources.firstOrNull { it.id == selectedId }
    val active: Boolean get() = selectedId in installed && selected != null
}

internal sealed interface LanguageAction {
    data class Loaded(val installed: Set<String>) : LanguageAction
    data class SelectModel(val id: String) : LanguageAction
    data class Type(val text: String, val editor: FeatureEditorSnapshot?) : LanguageAction
    data class Delimiter(val text: String) : LanguageAction
    data object Backspace : LanguageAction
    data object ContextChanged : LanguageAction
    data class Results(val generation: Long, val candidates: List<LanguageCandidate>) : LanguageAction
    data class LookupFailed(val generation: Long) : LanguageAction
    data class Choose(val candidate: LanguageCandidate) : LanguageAction
    data class Inserted(val generation: Long, val success: Boolean) : LanguageAction
    data class Download(val id: String) : LanguageAction
    data class Delete(val id: String) : LanguageAction
    data class ModelChanged(val generation: Long, val id: String, val installed: Boolean?, val message: String) : LanguageAction
    data class SourcesSaved(val requestId: Long, val successful: Boolean) : LanguageAction
    data class SelectionSaved(val requestId: Long, val successful: Boolean) : LanguageAction
    data class CustomCode(val value: String) : LanguageAction
    data class CustomUrl(val value: String) : LanguageAction
    data class CustomAttribution(val value: String) : LanguageAction
    data class CustomLicense(val value: String) : LanguageAction
    data object AddLatinSource : LanguageAction
}

internal sealed interface LanguageEffect {
    data class Lookup(val generation: Long, val source: LanguageModelSource, val text: String) : LanguageEffect
    data class Insert(val generation: Long, val editor: FeatureEditorSnapshot, val text: String) : LanguageEffect
    data class Install(val generation: Long, val source: LanguageModelSource) : LanguageEffect
    data class Remove(val generation: Long, val id: String) : LanguageEffect
    data class SaveSources(val requestId: Long, val sources: List<LanguageModelSource>) : LanguageEffect
    data class SaveSelection(val requestId: Long, val id: String) : LanguageEffect
}

internal data class LanguagePorts(
    val lookup: (String, String, Int, Boolean) -> List<String>,
    val install: (LanguageModelSource) -> Int,
    val delete: (String) -> Boolean,
    val insert: (Long, FeatureEditorSnapshot, String) -> Boolean,
    val saveSources: (List<LanguageModelSource>) -> Unit,
    val saveSelection: (String) -> Unit
)

internal fun initialLanguageState(
    installed: Set<String> = emptySet(),
    sources: List<LanguageModelSource> = DEFAULT_LANGUAGE_MODELS,
    selectedId: String = ""
) = LanguageState(sources = sources, installed = installed,
    selectedId = selectedId.takeIf { id -> id in installed && sources.any { it.id == id } }.orEmpty())

internal fun reduceLanguage(state: LanguageState, action: LanguageAction): FeatureTransition<LanguageState, LanguageEffect> {
    fun refresh(next: LanguageState): FeatureTransition<LanguageState, LanguageEffect> {
        val source = next.selected ?: return FeatureTransition(next)
        if (next.preedit.isEmpty()) return FeatureTransition(next)
        return FeatureTransition(next, listOf(LanguageEffect.Lookup(next.generation, source, next.preedit)))
    }
    return when (action) {
        is LanguageAction.Loaded -> FeatureTransition(state.copy(installed = action.installed, generation = state.generation + 1,
            preedit = "", editor = null, candidates = emptyList()))
        is LanguageAction.SelectModel -> {
            if (state.busy || action.id == state.selectedId ||
                (action.id.isNotEmpty() && (action.id !in state.installed || state.sources.none { it.id == action.id })))
                FeatureTransition(state)
            else {
                val requestId = state.selectionRequestId + 1
                FeatureTransition(state.copy(selectedId = action.id, selectionBefore = state.selectedId,
                    selectionRequestId = requestId, pendingSelectionId = requestId,
                    generation = state.generation + 1, busy = true, message = "",
                    preedit = "", editor = null, candidates = emptyList()),
                    listOf(LanguageEffect.SaveSelection(requestId, action.id)))
            }
        }
        is LanguageAction.Type -> {
            if (!state.active || state.busy || action.editor == null || action.text.isEmpty() || action.text.length > 16 ||
                action.text.any { !it.isLetter() && it != '\'' && it != 'ü' }) FeatureTransition(state)
            else if (state.preedit.length + action.text.length > 64 ||
                (state.editor != null && action.editor != state.editor)) FeatureTransition(state)
            else refresh(state.copy(preedit = state.preedit + action.text, editor = state.editor ?: action.editor,
                generation = state.generation + 1, candidates = emptyList(), message = ""))
        }
        is LanguageAction.Delimiter -> {
            if (state.preedit.isEmpty() || state.busy || state.editor == null) FeatureTransition(state)
            else {
                val chosen = state.candidates.firstOrNull()
                val converted = chosen?.text?.plus(state.preedit.drop(chosen.consumed))
                    ?: conversionReading(state.selected!!.kind, state.preedit)
                val next = state.copy(generation = state.generation + 1, busy = true)
                FeatureTransition(next, listOf(LanguageEffect.Insert(next.generation, state.editor, converted + action.text)))
            }
        }
        LanguageAction.Backspace -> if (state.preedit.isEmpty()) FeatureTransition(state) else {
            val next = state.preedit.dropLast(1)
            refresh(state.copy(preedit = next, editor = if (next.isEmpty()) null else state.editor,
                candidates = emptyList(), generation = state.generation + 1))
        }
        LanguageAction.ContextChanged -> FeatureTransition(state.copy(preedit = "", editor = null,
            candidates = emptyList(), generation = state.generation + 1,
            busy = state.pendingModelId != null || state.pendingSourcePrior != null ||
                state.pendingSelectionId != null))
        is LanguageAction.Results -> if (action.generation != state.generation || state.preedit.isEmpty()) FeatureTransition(state)
            else FeatureTransition(state.copy(candidates = action.candidates))
        is LanguageAction.LookupFailed ->
            if (action.generation != state.generation || state.preedit.isEmpty()) FeatureTransition(state)
            else FeatureTransition(state.copy(
                candidates = listOf(LanguageCandidate(
                    conversionReading(state.selected!!.kind, state.preedit),
                    state.preedit.length, state.preedit
                )),
                message = "Dictionary lookup failed. Re-download the model."
            ))
        is LanguageAction.Choose -> {
            val editor = state.editor
            if (editor == null || state.busy || action.candidate !in state.candidates) FeatureTransition(state)
            else {
                val suffix = state.preedit.drop(action.candidate.consumed.coerceIn(0, state.preedit.length))
                val next = state.copy(generation = state.generation + 1, busy = true, message = "")
                FeatureTransition(next, listOf(LanguageEffect.Insert(next.generation, editor, action.candidate.text + suffix)))
            }
        }
        is LanguageAction.Inserted -> if (action.generation != state.generation) FeatureTransition(state)
            else if (action.success) FeatureTransition(state.copy(preedit = "", editor = null, candidates = emptyList(), busy = false,
                generation = state.generation + 1))
            else FeatureTransition(state.copy(busy = false, message = "Editor changed; conversion was not inserted."))
        is LanguageAction.Download -> {
            val source = state.sources.firstOrNull { it.id == action.id }
            if (source == null || state.busy) FeatureTransition(state)
            else {
                val next = state.copy(busy = true, modelRequestId = state.modelRequestId + 1,
                    pendingModelId = source.id, generation = state.generation + 1, message = "")
                FeatureTransition(next, listOf(LanguageEffect.Install(next.modelRequestId, source)))
            }
        }
        is LanguageAction.Delete -> if (state.busy || state.sources.none { it.id == action.id }) FeatureTransition(state)
            else {
                val next = state.copy(busy = true, modelRequestId = state.modelRequestId + 1,
                    pendingModelId = action.id, generation = state.generation + 1, message = "")
                FeatureTransition(next, listOf(LanguageEffect.Remove(next.modelRequestId, action.id)))
            }
        is LanguageAction.ModelChanged ->
            if (action.generation != state.modelRequestId || action.id != state.pendingModelId) FeatureTransition(state)
            else {
                val clearSelection = action.installed == false && state.selectedId == action.id
                val selectionRequest = if (clearSelection) state.selectionRequestId + 1 else state.selectionRequestId
                val next = state.copy(installed = when (action.installed) {
                    true -> state.installed + action.id
                    false -> state.installed - action.id
                    null -> state.installed
                }, selectedId = if (clearSelection) "" else state.selectedId,
                    preedit = "", editor = null, candidates = emptyList(), pendingModelId = null,
                    selectionRequestId = selectionRequest,
                    pendingSelectionId = if (clearSelection) selectionRequest else null,
                    selectionBefore = "", busy = clearSelection,
                    generation = state.generation + 1, message = action.message)
                FeatureTransition(next, if (clearSelection)
                    listOf(LanguageEffect.SaveSelection(selectionRequest, "")) else emptyList())
            }
        is LanguageAction.SourcesSaved ->
            if (state.pendingSourcePrior == null || action.requestId != state.sourceRequestId) FeatureTransition(state)
            else FeatureTransition(state.copy(
                sources = if (action.successful) state.sources else state.pendingSourcePrior,
                pendingSourcePrior = null, busy = false,
                message = if (action.successful)
                    "Word list source saved. Download the model to use it."
                else "Could not save word list source; previous configuration remains available."
            ))
        is LanguageAction.SelectionSaved ->
            if (state.pendingSelectionId != action.requestId) FeatureTransition(state)
            else FeatureTransition(state.copy(
                selectedId = if (action.successful) state.selectedId else state.selectionBefore
                    .takeIf { id -> id in state.installed && state.sources.any { it.id == id } }.orEmpty(),
                pendingSelectionId = null, selectionBefore = "", busy = false,
                message = if (action.successful) state.message else "Could not save selected language."
            ))
        is LanguageAction.CustomCode -> FeatureTransition(state.copy(customCode = action.value.take(12)))
        is LanguageAction.CustomUrl -> FeatureTransition(state.copy(customUrl = action.value.take(2048)))
        is LanguageAction.CustomAttribution -> FeatureTransition(state.copy(customAttribution = action.value.take(512)))
        is LanguageAction.CustomLicense -> FeatureTransition(state.copy(customLicense = action.value.take(2048)))
        LanguageAction.AddLatinSource -> {
            if (state.busy) return FeatureTransition(state)
            val id = state.customCode.trim().lowercase(java.util.Locale.ROOT)
            val url = state.customUrl.trim()
            val attribution = state.customAttribution.trim()
            val license = state.customLicense.trim()
            if (!id.matches(Regex("[a-z]{2,12}")) || DEFAULT_LANGUAGE_MODELS.any { it.id == id } ||
                !publicLanguageDownloadUrl(url) || attribution.isEmpty() || !publicLanguageReferenceUrl(license))
                FeatureTransition(state.copy(message = "Provide a language code, public HTTPS word list without credentials, attribution and HTTPS licence URL."))
            else if (state.sources.size >= DEFAULT_LANGUAGE_MODELS.size + 12 && state.sources.none { it.id == id })
                FeatureTransition(state.copy(message = "At most 12 additional language sources can be configured."))
            else {
                val source = LanguageModelSource(id, "${id.uppercase(java.util.Locale.ROOT)} word list", LanguageModelKind.LATIN,
                    url, attribution, license, url.endsWith(".gz"))
                val nextSources = state.sources.filterNot { it.id == id } + source
                val next = state.copy(sources = nextSources, busy = true, pendingSourcePrior = state.sources,
                    sourceRequestId = state.sourceRequestId + 1, message = "")
                FeatureTransition(next, listOf(LanguageEffect.SaveSources(next.sourceRequestId, nextSources)))
            }
        }
    }
}

internal suspend fun runLanguageEffect(effect: LanguageEffect, ports: LanguagePorts): LanguageAction = when (effect) {
    is LanguageEffect.Lookup -> withContext(Dispatchers.IO) {
        try {
            LanguageAction.Results(effect.generation,
                conversionCandidates(effect.source.kind, effect.text) { key, limit ->
                    ports.lookup(effect.source.id, key, limit, effect.source.kind == LanguageModelKind.LATIN)
                })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            LanguageAction.LookupFailed(effect.generation)
        }
    }
    is LanguageEffect.Insert -> withContext(Dispatchers.Main) {
        try {
            LanguageAction.Inserted(effect.generation, ports.insert(effect.generation, effect.editor, effect.text))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            LanguageAction.Inserted(effect.generation, false)
        }
    }
    is LanguageEffect.Install -> withContext(Dispatchers.IO) {
        try {
            val count = ports.install(effect.source)
            LanguageAction.ModelChanged(effect.generation, effect.source.id, true, "Installed $count entries.")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            LanguageAction.ModelChanged(effect.generation, effect.source.id, null,
                "Download failed: ${error.message ?: "invalid dictionary"}. Existing dictionary remains available.")
        }
    }
    is LanguageEffect.Remove -> withContext(Dispatchers.IO) {
        try {
            val deleted = ports.delete(effect.id)
            LanguageAction.ModelChanged(effect.generation, effect.id, if (deleted) false else null,
                if (deleted) "Dictionary deleted." else "Could not delete dictionary.")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            LanguageAction.ModelChanged(effect.generation, effect.id, null, "Could not delete dictionary.")
        }
    }
    is LanguageEffect.SaveSources -> withContext(Dispatchers.IO) {
        try {
            ports.saveSources(effect.sources)
            LanguageAction.SourcesSaved(effect.requestId, true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            LanguageAction.SourcesSaved(effect.requestId, false)
        }
    }
    is LanguageEffect.SaveSelection -> withContext(Dispatchers.IO) {
        try {
            ports.saveSelection(effect.id)
            LanguageAction.SelectionSaved(effect.requestId, true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            LanguageAction.SelectionSaved(effect.requestId, false)
        }
    }
}

/** Root provides a current editor snapshot and synchronously dispatches actions. */
internal fun languageInputAdapter(
    state: () -> LanguageState,
    capture: () -> FeatureEditorSnapshot?,
    dispatch: (LanguageAction) -> Unit
): LanguageInput = LanguageInput(
    type = { text ->
        val current = state()
        if (!current.active || current.busy || text.isEmpty()) false
        else {
            val composing = text.length <= 16 && text.all { it.isLetter() || it == '\'' } &&
                current.preedit.length + text.length <= 64
            if (current.preedit.isEmpty() && !composing) false else {
                val snapshot = capture()
                if (current.preedit.isNotEmpty() && snapshot != current.editor) {
                    dispatch(LanguageAction.ContextChanged)
                    false
                } else if (current.preedit.isNotEmpty() && !composing) {
                    dispatch(LanguageAction.Delimiter(if (text == "\n") "" else text))
                    true
                } else if (!composing || snapshot == null) false
                else { dispatch(LanguageAction.Type(text, snapshot)); true }
            }
        }
    },
    backspace = {
        if (state().preedit.isEmpty() || state().busy) false
        else { dispatch(LanguageAction.Backspace); true }
    },
    reset = { dispatch(LanguageAction.ContextChanged) },
    contextChanged = { dispatch(LanguageAction.ContextChanged) }
)

