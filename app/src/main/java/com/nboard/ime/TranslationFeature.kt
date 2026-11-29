package com.nboard.ime

internal data class TranslationLanguage(val tag: String, val name: String)

internal enum class TranslationMenu { SOURCE, TARGET }

internal data class TranslationState(
    val sourceLanguage: String = "en",
    val targetLanguage: String = "es",
    val languages: List<TranslationLanguage> = emptyList(),
    val installedModels: Set<String> = emptySet(),
    val openMenu: TranslationMenu? = null,
    val sourceText: String = "",
    val preview: String? = null,
    val revision: Long = 0,
    val modelRequest: Long = 0,
    val translating: Boolean = false,
    val managingModels: Boolean = false,
    val error: String? = null,
    val status: String? = null
)

internal sealed interface TranslationAction {
    data object RefreshModels : TranslationAction
    data class ModelsLoaded(val request: Long, val languages: List<TranslationLanguage>, val installed: Set<String>) : TranslationAction
    data class ModelListFailed(val request: Long) : TranslationAction
    data class OpenMenu(val menu: TranslationMenu) : TranslationAction
    data object DismissMenu : TranslationAction
    data class SelectSource(val tag: String) : TranslationAction
    data class SelectTarget(val tag: String) : TranslationAction
    data object SwapLanguages : TranslationAction
    data class EditSource(val text: String) : TranslationAction
    data object DownloadModels : TranslationAction
    data class DeleteModel(val tag: String) : TranslationAction
    data class ModelsChanged(val request: Long, val installed: Set<String>, val status: String) : TranslationAction
    data class ModelOperationFailed(val request: Long) : TranslationAction
    data object Translate : TranslationAction
    data class Translated(val revision: Long, val text: String) : TranslationAction
    data class TranslationFailed(val revision: Long) : TranslationAction
    data object InsertPreview : TranslationAction
    data class Inserted(val revision: Long, val success: Boolean) : TranslationAction
}

internal sealed interface TranslationEffect {
    data class ListModels(val request: Long) : TranslationEffect
    data class Download(val request: Long, val tags: Set<String>) : TranslationEffect
    data class Delete(val request: Long, val tag: String) : TranslationEffect
    data class Translate(val revision: Long, val source: String, val target: String, val text: String) : TranslationEffect
    data class Insert(val revision: Long, val text: String) : TranslationEffect
}

/** No model download, editor read, or translation is initiated by editing or changing languages. */
internal fun reduceTranslation(state: TranslationState, action: TranslationAction): FeatureTransition<TranslationState, TranslationEffect> =
    when (action) {
        TranslationAction.RefreshModels -> {
            val request = state.modelRequest + 1
            FeatureTransition(state.copy(modelRequest = request, managingModels = true, error = null),
                listOf(TranslationEffect.ListModels(request)))
        }
        is TranslationAction.ModelsLoaded -> if (action.request != state.modelRequest) FeatureTransition(state) else
            FeatureTransition(state.copy(languages = action.languages, installedModels = action.installed,
                managingModels = false, error = null))
        is TranslationAction.ModelListFailed -> if (action.request != state.modelRequest) FeatureTransition(state) else
            FeatureTransition(state.copy(managingModels = false, error = "Unable to read on-device models."))
        is TranslationAction.OpenMenu -> FeatureTransition(state.copy(openMenu = action.menu))
        TranslationAction.DismissMenu -> FeatureTransition(state.copy(openMenu = null))
        is TranslationAction.SelectSource -> if (state.languages.none { it.tag == action.tag }) FeatureTransition(state)
            else if (action.tag == state.sourceLanguage) FeatureTransition(state.copy(openMenu = null)) else
            FeatureTransition(state.copy(sourceLanguage = action.tag, openMenu = null, preview = null, revision = state.revision + 1,
                translating = false, error = null, status = null))
        is TranslationAction.SelectTarget -> if (state.languages.none { it.tag == action.tag }) FeatureTransition(state)
            else if (action.tag == state.targetLanguage) FeatureTransition(state.copy(openMenu = null)) else
            FeatureTransition(state.copy(targetLanguage = action.tag, openMenu = null, preview = null, revision = state.revision + 1,
                translating = false, error = null, status = null))
        TranslationAction.SwapLanguages -> FeatureTransition(state.copy(sourceLanguage = state.targetLanguage,
            targetLanguage = state.sourceLanguage, preview = null, revision = state.revision + 1,
            translating = false, error = null, status = null))
        is TranslationAction.EditSource -> FeatureTransition(state.copy(sourceText = action.text, preview = null,
            revision = state.revision + 1, translating = false, error = null, status = null))
        TranslationAction.DownloadModels -> {
            val tags = setOf(state.sourceLanguage, state.targetLanguage) - state.installedModels
            if (state.managingModels || state.languages.isEmpty() || tags.isEmpty()) FeatureTransition(state) else {
                val request = state.modelRequest + 1
                FeatureTransition(state.copy(modelRequest = request, managingModels = true, error = null, status = null),
                    listOf(TranslationEffect.Download(request, tags)))
            }
        }
        is TranslationAction.DeleteModel -> if (state.managingModels || action.tag == "en" || action.tag !in state.installedModels) FeatureTransition(state) else {
            val request = state.modelRequest + 1
            FeatureTransition(state.copy(modelRequest = request, managingModels = true, preview = null,
                revision = state.revision + 1, translating = false, error = null, status = null),
                listOf(TranslationEffect.Delete(request, action.tag)))
        }
        is TranslationAction.ModelsChanged -> if (action.request != state.modelRequest) FeatureTransition(state) else
            FeatureTransition(state.copy(installedModels = action.installed, managingModels = false, status = action.status, error = null))
        is TranslationAction.ModelOperationFailed -> if (action.request != state.modelRequest) FeatureTransition(state) else
            FeatureTransition(state.copy(managingModels = false, error = "On-device model operation failed. Check storage and network, then retry."))
        TranslationAction.Translate -> when {
            state.translating || state.managingModels -> FeatureTransition(state)
            state.sourceText.isBlank() -> FeatureTransition(state.copy(error = "Enter text to translate."))
            state.sourceLanguage == state.targetLanguage -> FeatureTransition(state.copy(error = "Choose different languages."))
            state.sourceLanguage !in state.installedModels || state.targetLanguage !in state.installedModels ->
                FeatureTransition(state.copy(error = "Download both language models before translating."))
            else -> {
                val revision = state.revision + 1
                FeatureTransition(state.copy(revision = revision, preview = null, translating = true, error = null, status = null),
                    listOf(TranslationEffect.Translate(revision, state.sourceLanguage, state.targetLanguage, state.sourceText)))
            }
        }
        is TranslationAction.Translated -> if (action.revision != state.revision || !state.translating) FeatureTransition(state) else
            FeatureTransition(state.copy(preview = action.text, translating = false, error = null))
        is TranslationAction.TranslationFailed -> if (action.revision != state.revision || !state.translating) FeatureTransition(state) else
            FeatureTransition(state.copy(preview = null, translating = false, error = "Unable to translate using the downloaded models."))
        TranslationAction.InsertPreview -> if (state.translating || state.preview.isNullOrEmpty()) FeatureTransition(state) else
            FeatureTransition(state.copy(error = null, status = null),
                listOf(TranslationEffect.Insert(state.revision, state.preview)))
        is TranslationAction.Inserted -> if (action.revision != state.revision) FeatureTransition(state) else
            FeatureTransition(state.copy(status = if (action.success) "Translation inserted." else null,
                error = if (action.success) null else "The editor changed or is unavailable. Translation was not inserted."))
    }

internal data class TranslationPorts(
    val listModels: suspend () -> Pair<List<TranslationLanguage>, Set<String>>,
    val downloadModels: suspend (Set<String>) -> Set<String>,
    val deleteModel: suspend (String) -> Set<String>,
    val translate: suspend (String, String, String) -> String,
    val editor: FeatureEditorPorts,
    val isCurrentPreview: (Long, String) -> Boolean
)

internal suspend fun runTranslationEffect(effect: TranslationEffect, ports: TranslationPorts): TranslationAction = when (effect) {
    is TranslationEffect.ListModels -> try {
        val (languages, installed) = ports.listModels()
        TranslationAction.ModelsLoaded(effect.request, languages, installed)
    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
      catch (_: Exception) { TranslationAction.ModelListFailed(effect.request) }
    is TranslationEffect.Download -> try {
        TranslationAction.ModelsChanged(effect.request, ports.downloadModels(effect.tags), "Models downloaded on this device.")
    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
      catch (_: Exception) { TranslationAction.ModelOperationFailed(effect.request) }
    is TranslationEffect.Delete -> try {
        TranslationAction.ModelsChanged(effect.request, ports.deleteModel(effect.tag), "Model removed from this device.")
    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
      catch (_: Exception) { TranslationAction.ModelOperationFailed(effect.request) }
    is TranslationEffect.Translate -> try {
        TranslationAction.Translated(effect.revision, ports.translate(effect.source, effect.target, effect.text))
    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
      catch (_: Exception) { TranslationAction.TranslationFailed(effect.revision) }
    is TranslationEffect.Insert -> try {
        if (!ports.isCurrentPreview(effect.revision, effect.text)) {
            TranslationAction.Inserted(effect.revision, false)
        } else {
            val snapshot = ports.editor.capture()
            TranslationAction.Inserted(effect.revision, snapshot != null &&
                ports.isCurrentPreview(effect.revision, effect.text) && ports.editor.insertText(snapshot, effect.text))
        }
    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
      catch (_: Exception) { TranslationAction.Inserted(effect.revision, false) }
}
