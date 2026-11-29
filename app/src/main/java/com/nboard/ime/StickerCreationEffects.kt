package com.nboard.ime

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

/** Every concrete renderer, store, model check, and network provider is selected by the composition root. */
internal data class StickerCreationPorts(
    val editor: FeatureEditorPorts,
    val isCurrent: (Long) -> Boolean,
    val loadSettings: () -> StickerProviderSettings,
    val saveSettings: (StickerProviderSettings) -> Unit,
    val isModelInstalled: suspend () -> Boolean,
    val installModel: suspend () -> Unit,
    val renderSubject: suspend (File) -> File,
    val renderAvatar: suspend (StickerAvatar) -> File,
    val renderEmoji: suspend (String, String) -> File,
    val generate: suspend (String, String, String, String) -> File,
    val saveLibrary: suspend (File, List<String>) -> File,
    val deleteTemporary: suspend (File) -> Unit
)

internal suspend fun runStickerCreationEffect(effect: StickerCreationEffect, ports: StickerCreationPorts): StickerCreationAction {
    return when (effect) {
        is StickerCreationEffect.DeletePreview -> {
            ports.deleteTemporary(effect.file)
            StickerCreationAction.CleanupFinished
        }
        is StickerCreationEffect.PickSource -> {
            val selection = ports.editor.pickImage()
            StickerCreationAction.SourceChosen(effect.id, selection?.file)
        }
        is StickerCreationEffect.LoadConfiguration -> {
            try {
                val settings = ports.loadSettings()
                val installed = try { ports.isModelInstalled() } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) { false }
                StickerCreationAction.Opened(effect.id, settings.endpoint, settings.model, settings.key.isNotBlank(), installed, null)
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                StickerCreationAction.Opened(effect.id, "", "", false, false, "Could not load sticker settings or model status")
            }
        }
        is StickerCreationEffect.SaveConfiguration -> {
            try {
                if (!ports.isCurrent(effect.id)) return StickerCreationAction.ConfigurationSaved(effect.id, false, null)
                val current = ports.loadSettings()
                val settings = StickerProviderSettings(effect.endpoint, effect.model, effect.newKey ?: current.key)
                ports.saveSettings(settings)
                StickerCreationAction.ConfigurationSaved(effect.id, settings.key.isNotBlank(), null)
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                StickerCreationAction.ConfigurationSaved(effect.id, false, "Could not save provider settings")
            }
        }
        is StickerCreationEffect.InstallModel -> try {
            ports.installModel()
            StickerCreationAction.ModelReady(effect.id, null)
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            StickerCreationAction.ModelReady(effect.id, "Could not install subject model. Google Play services and network access are required.")
        }
        is StickerCreationEffect.RenderSubject -> renderForSticker(effect.id, ports) { ports.renderSubject(effect.source) }
        is StickerCreationEffect.RenderAvatar -> renderForSticker(effect.id, ports) { ports.renderAvatar(effect.avatar) }
        is StickerCreationEffect.RenderEmoji -> renderForSticker(effect.id, ports) { ports.renderEmoji(effect.first, effect.second) }
        is StickerCreationEffect.GenerateRemote -> renderForSticker(effect.id, ports) {
            val key = ports.loadSettings().key
            if (key.isBlank()) throw IOException("Save a provider key before generating")
            ports.generate(effect.endpoint, effect.model, effect.prompt, key)
        }
        is StickerCreationEffect.SavePreview -> {
            try {
                if (!ports.isCurrent(effect.id)) return StickerCreationAction.Saved(effect.id, null)
                ports.saveLibrary(effect.file, effect.emoji)
                StickerCreationAction.Saved(effect.id, null)
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                StickerCreationAction.Saved(effect.id, "Could not save sticker")
            }
        }
        is StickerCreationEffect.InsertPreview -> {
            val snapshot = ports.editor.capture()
            val inserted = snapshot != null && ports.isCurrent(effect.id) &&
                ports.editor.insertMedia(snapshot, FeatureMedia(effect.file, "image/png"))
            StickerCreationAction.Inserted(effect.id, if (inserted) null else "Editor changed or this app does not accept image insertion")
        }
    }
}

private suspend fun renderForSticker(id: Long, ports: StickerCreationPorts, operation: suspend () -> File): StickerCreationAction {
    var result: File? = null
    try {
        if (!ports.isCurrent(id)) return StickerCreationAction.Generated(id, null, null)
        val produced = operation()
        result = produced
        coroutineContext.ensureActive()
        if (!ports.isCurrent(id)) {
            ports.deleteTemporary(produced)
            return StickerCreationAction.Generated(id, null, null)
        }
        return StickerCreationAction.Generated(id, produced, null)
    } catch (e: CancellationException) {
        result?.let { withContext(NonCancellable) { ports.deleteTemporary(it) } }
        throw e
    } catch (_: Exception) {
        result?.let { ports.deleteTemporary(it) }
        return StickerCreationAction.Generated(id, null, "Could not create preview. Check source, model, or provider settings.")
    }
}


