package com.nboard.ime

import java.io.File

internal enum class StickerCreationMode { SUBJECT, AVATAR, EMOJI_MIX, PROMPT }

internal data class StickerAvatar(
    val skin: Int = 0, val hair: Int = 0, val eyes: Int = 0,
    val mouth: Int = 0, val accessory: Int = 0, val background: Int = 0
)

/** Key is only held at the encrypted-storage/provider boundary, never in loaded UI actions. */
internal data class StickerProviderSettings(val endpoint: String, val model: String, val key: String) {
    override fun toString(): String = "StickerProviderSettings([redacted])"
}

internal data class StickerCreationState(
    val mode: StickerCreationMode = StickerCreationMode.SUBJECT,
    val source: File? = null,
    val avatar: StickerAvatar = StickerAvatar(),
    val firstEmoji: String = "😀",
    val secondEmoji: String = "✨",
    val prompt: String = "",
    val endpoint: String = "",
    val model: String = "",
    val apiKeyInput: String = "",
    val keyEdited: Boolean = false,
    val keySaved: Boolean = false,
    val preview: File? = null,
    val requestId: Long = 0L,
    val busy: Boolean = false,
    val modelInstalled: Boolean = false,
    val status: String? = null
) {
    override fun toString(): String = "StickerCreationState(mode=$mode, requestId=$requestId)"
}

internal sealed interface StickerCreationAction {
    data object Open : StickerCreationAction
    data class Opened(val id: Long, val endpoint: String, val model: String, val keySaved: Boolean,
                      val modelInstalled: Boolean, val error: String?) : StickerCreationAction
    data class Mode(val value: StickerCreationMode) : StickerCreationAction
    data object ChooseSource : StickerCreationAction
    data class SourceChosen(val id: Long, val file: File?) : StickerCreationAction
    data class AvatarChanged(val value: StickerAvatar) : StickerCreationAction
    data class EmojisChanged(val first: String, val second: String) : StickerCreationAction
    data class PromptChanged(val value: String) : StickerCreationAction
    data class ProviderChanged(val endpoint: String, val model: String) : StickerCreationAction
    data class KeyChanged(val value: String) : StickerCreationAction
    data object ClearKey : StickerCreationAction
    data object SaveConfiguration : StickerCreationAction
    data class ConfigurationSaved(val id: Long, val keySaved: Boolean, val error: String?) : StickerCreationAction
    data object InstallModel : StickerCreationAction
    data class ModelReady(val id: Long, val error: String?) : StickerCreationAction
    data object Generate : StickerCreationAction
    data class Generated(val id: Long, val file: File?, val error: String?) : StickerCreationAction
    data object Save : StickerCreationAction
    data class Saved(val id: Long, val error: String?) : StickerCreationAction
    data object Insert : StickerCreationAction
    data class Inserted(val id: Long, val error: String?) : StickerCreationAction
    data object Dismiss : StickerCreationAction
    data object CleanupFinished : StickerCreationAction
}

internal sealed interface StickerCreationEffect {
    data class LoadConfiguration(val id: Long) : StickerCreationEffect
    data class PickSource(val id: Long) : StickerCreationEffect
    data class InstallModel(val id: Long) : StickerCreationEffect
    data class RenderSubject(val id: Long, val source: File) : StickerCreationEffect
    data class RenderAvatar(val id: Long, val avatar: StickerAvatar) : StickerCreationEffect
    data class RenderEmoji(val id: Long, val first: String, val second: String) : StickerCreationEffect
    data class GenerateRemote(val id: Long, val endpoint: String, val model: String, val prompt: String) : StickerCreationEffect
    data class SaveConfiguration(val id: Long, val endpoint: String, val model: String, val newKey: String?) : StickerCreationEffect {
        override fun toString(): String = "SaveConfiguration(id=$id, [redacted])"
    }
    data class SavePreview(val id: Long, val file: File, val emoji: List<String> = emptyList()) : StickerCreationEffect
    data class InsertPreview(val id: Long, val file: File) : StickerCreationEffect
    data class DeletePreview(val file: File) : StickerCreationEffect
}

internal fun initialStickerCreationState() = StickerCreationState()

private fun nextStickerRequest(state: StickerCreationState, status: String? = null): StickerCreationState =
    state.copy(requestId = state.requestId + 1, busy = false, status = status)

private fun replaceStickerPreview(state: StickerCreationState, updated: StickerCreationState): FeatureTransition<StickerCreationState, StickerCreationEffect> =
    FeatureTransition(updated, state.preview?.let { listOf(StickerCreationEffect.DeletePreview(it)) } ?: emptyList())

internal fun reduceStickerCreation(
    state: StickerCreationState, action: StickerCreationAction
): FeatureTransition<StickerCreationState, StickerCreationEffect> = when (action) {
    StickerCreationAction.Open -> {
        val next = nextStickerRequest(state).copy(busy = true, status = "Loading sticker settings")
        FeatureTransition(next, listOf(StickerCreationEffect.LoadConfiguration(next.requestId)))
    }
    is StickerCreationAction.Opened -> FeatureTransition(if (action.id == state.requestId) state.copy(
        endpoint = action.endpoint, model = action.model, keySaved = action.keySaved,
        modelInstalled = action.modelInstalled, busy = false, status = action.error
    ) else state)
    is StickerCreationAction.Mode -> replaceStickerPreview(state, nextStickerRequest(state).copy(mode = action.value, preview = null))
    StickerCreationAction.ChooseSource -> {
        val next = nextStickerRequest(state).copy(busy = true, status = "Choose an imported image")
        FeatureTransition(next, listOf(StickerCreationEffect.PickSource(next.requestId)))
    }
    is StickerCreationAction.SourceChosen -> if (action.id != state.requestId) FeatureTransition(state) else
        replaceStickerPreview(state, state.copy(source = action.file, preview = null, busy = false, status = if (action.file == null) "No image selected" else "Image selected"))
    is StickerCreationAction.AvatarChanged -> replaceStickerPreview(state, nextStickerRequest(state).copy(avatar = action.value, preview = null))
    is StickerCreationAction.EmojisChanged -> replaceStickerPreview(state, nextStickerRequest(state).copy(firstEmoji = action.first.take(16), secondEmoji = action.second.take(16), preview = null))
    is StickerCreationAction.PromptChanged -> replaceStickerPreview(state, nextStickerRequest(state).copy(prompt = action.value.take(1000), preview = null))
    is StickerCreationAction.ProviderChanged -> replaceStickerPreview(state, nextStickerRequest(state).copy(endpoint = action.endpoint.take(2048), model = action.model.take(128), preview = null))
    is StickerCreationAction.KeyChanged -> FeatureTransition(state.copy(apiKeyInput = action.value.take(4096), keyEdited = true, status = null))
    StickerCreationAction.ClearKey -> FeatureTransition(state.copy(apiKeyInput = "", keyEdited = true, status = "Save settings to clear the provider key"))
    StickerCreationAction.SaveConfiguration -> {
        if (state.endpoint.isNotBlank() && !validStickerEndpoint(state.endpoint)) FeatureTransition(
            state.copy(status = "Enter a valid HTTPS images/generations URL")
        ) else {
            val next = nextStickerRequest(state).copy(apiKeyInput = "", keyEdited = false, busy = true)
            FeatureTransition(next, listOf(StickerCreationEffect.SaveConfiguration(
                next.requestId, state.endpoint.trim(), state.model.trim(), state.apiKeyInput.takeIf { state.keyEdited }
            )))
        }
    }
    is StickerCreationAction.ConfigurationSaved -> FeatureTransition(if (action.id == state.requestId)
        state.copy(busy = false, keySaved = if (action.error == null) action.keySaved else state.keySaved,
            status = action.error ?: "Provider settings saved securely") else state)
    StickerCreationAction.InstallModel -> {
        val next = nextStickerRequest(state).copy(busy = true, status = "Downloading on-device subject model")
        FeatureTransition(next, listOf(StickerCreationEffect.InstallModel(next.requestId)))
    }
    is StickerCreationAction.ModelReady -> FeatureTransition(if (action.id == state.requestId) state.copy(busy = false, modelInstalled = action.error == null, status = action.error ?: "Subject model installed") else state)
    StickerCreationAction.Generate -> {
        val problem = when (state.mode) {
            StickerCreationMode.SUBJECT -> if (!state.modelInstalled) "Install the subject model first" else if (state.source == null) "Choose an imported image first" else null
            StickerCreationMode.EMOJI_MIX -> if (!validStickerEmoji(state.firstEmoji) || !validStickerEmoji(state.secondEmoji)) "Enter two emoji characters" else null
            StickerCreationMode.PROMPT -> if (state.prompt.isBlank() || state.model.isBlank() || !validStickerEndpoint(state.endpoint)) "Enter a prompt, model, and HTTPS images/generations URL" else null
            StickerCreationMode.AVATAR -> null
        }
        if (problem != null) FeatureTransition(state.copy(status = problem)) else {
            val next = nextStickerRequest(state).copy(preview = null, busy = true, status = "Creating preview")
            val effect = when (state.mode) {
                StickerCreationMode.SUBJECT -> StickerCreationEffect.RenderSubject(next.requestId, state.source!!)
                StickerCreationMode.AVATAR -> StickerCreationEffect.RenderAvatar(next.requestId, state.avatar)
                StickerCreationMode.EMOJI_MIX -> StickerCreationEffect.RenderEmoji(next.requestId, state.firstEmoji, state.secondEmoji)
                StickerCreationMode.PROMPT -> StickerCreationEffect.GenerateRemote(next.requestId, state.endpoint.trim(), state.model.trim(), state.prompt.trim())
            }
            FeatureTransition(next, listOfNotNull(state.preview?.let(StickerCreationEffect::DeletePreview), effect))
        }
    }
    is StickerCreationAction.Generated -> if (action.id != state.requestId) FeatureTransition(state,
        action.file?.let { listOf(StickerCreationEffect.DeletePreview(it)) } ?: emptyList()) else
        replaceStickerPreview(state, state.copy(preview = action.file, busy = false, status = action.error ?: "Preview ready. Save or insert explicitly."))
    StickerCreationAction.Save -> if (state.preview == null || state.busy) FeatureTransition(state) else {
        val next = nextStickerRequest(state).copy(busy = true)
        FeatureTransition(next, listOf(StickerCreationEffect.SavePreview(
            next.requestId, state.preview,
            if (state.mode == StickerCreationMode.EMOJI_MIX) listOf(state.firstEmoji, state.secondEmoji) else emptyList()
        )))
    }
    is StickerCreationAction.Saved -> FeatureTransition(if (action.id == state.requestId) state.copy(busy = false, status = action.error ?: "Saved to Stickers") else state)
    StickerCreationAction.Insert -> if (state.preview == null || state.busy) FeatureTransition(state) else {
        val next = nextStickerRequest(state).copy(busy = true)
        FeatureTransition(next, listOf(StickerCreationEffect.InsertPreview(next.requestId, state.preview)))
    }
    is StickerCreationAction.Inserted -> FeatureTransition(if (action.id == state.requestId) state.copy(busy = false, status = action.error ?: "Inserted sticker") else state)
    StickerCreationAction.Dismiss -> replaceStickerPreview(state, nextStickerRequest(state).copy(preview = null, apiKeyInput = "", keyEdited = false))
    StickerCreationAction.CleanupFinished -> FeatureTransition(state)
}

internal fun validStickerEmoji(text: String): Boolean = text.isNotBlank() && text.length <= 16 &&
    text.codePoints().anyMatch { Character.getType(it) == Character.OTHER_SYMBOL.toInt() }

internal fun validStickerEndpoint(value: String): Boolean = try {
    val uri = java.net.URI(value.trim())
    uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null &&
        uri.port in -1..65535 && uri.rawQuery == null && uri.rawFragment == null &&
        uri.path.endsWith("/images/generations")
} catch (_: Exception) { false }
