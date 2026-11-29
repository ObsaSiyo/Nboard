package com.nboard.ime

internal data class GifItem(val id: String, val title: String, val thumbnail: String, val mediaUrl: String)
internal data class GifPage(val items: List<GifItem>, val nextOffset: Int?)
internal data class GifState(
    val query: String = "",
    val submittedQuery: String = "",
    val configured: Boolean = false,
    val keyEntry: String = "",
    val items: List<GifItem> = emptyList(),
    val nextOffset: Int? = null,
    val requestId: Long = 0,
    val loading: Boolean = false,
    val inserting: Boolean = false,
    val insertId: Long = 0,
    val error: String? = null,
    val status: String? = null
)
internal sealed interface GifAction {
    data object Open : GifAction
    data class Configured(val configured: Boolean, val error: String? = null) : GifAction
    data class KeyChanged(val value: String) : GifAction
    data object SaveKey : GifAction
    data object ChangeKey : GifAction
    data object RemoveKey : GifAction
    data class KeySaved(val success: Boolean, val configured: Boolean = true) : GifAction
    data class QueryChanged(val value: String) : GifAction
    data object Search : GifAction
    data object Browse : GifAction
    data object More : GifAction
    data class PageLoaded(val requestId: Long, val offset: Int, val page: GifPage?, val error: String? = null) : GifAction
    data class Choose(val id: String) : GifAction
    data class Inserted(val insertId: Long, val error: String?) : GifAction
}
internal sealed interface GifEffect {
    data object ReadConfiguration : GifEffect
    data class SaveConfiguration(val key: String) : GifEffect
    data class Fetch(val requestId: Long, val query: String, val offset: Int) : GifEffect
    data class Insert(val insertId: Long, val item: GifItem) : GifEffect
}

internal fun reduceGif(state: GifState, action: GifAction): FeatureTransition<GifState, GifEffect> = when (action) {
    GifAction.Open -> FeatureTransition(state, listOf(GifEffect.ReadConfiguration))
    is GifAction.Configured -> FeatureTransition(state.copy(configured = action.configured, error = action.error))
    is GifAction.KeyChanged -> FeatureTransition(state.copy(keyEntry = action.value.take(4096), error = null))
    GifAction.ChangeKey, GifAction.RemoveKey -> FeatureTransition(
        state.copy(configured = false, keyEntry = "", items = emptyList(), nextOffset = null,
            requestId = state.requestId + 1, insertId = state.insertId + 1, loading = false, inserting = false,
            error = null, status = null),
        if (action == GifAction.RemoveKey) listOf(GifEffect.SaveConfiguration("")) else emptyList())
    GifAction.SaveKey -> if (state.keyEntry.isBlank()) FeatureTransition(state.copy(error = "Enter a GIPHY API key."))
        else FeatureTransition(state.copy(keyEntry = "", error = null), listOf(GifEffect.SaveConfiguration(state.keyEntry)))
    is GifAction.KeySaved -> FeatureTransition(state.copy(configured = action.success && action.configured,
        error = if (action.success) null else "Could not update the saved GIPHY API key.",
        status = if (!action.success) null else if (action.configured) "API key saved." else "Saved API key removed from this device."))
    is GifAction.QueryChanged -> FeatureTransition(state.copy(query = action.value.take(50), error = null))
    GifAction.Search -> if (state.query.isBlank()) FeatureTransition(state.copy(error = "Enter a search query."))
        else startGifFetch(state, state.query, 0)
    GifAction.Browse -> startGifFetch(state, "", 0)
    GifAction.More -> if (state.loading || state.nextOffset == null) FeatureTransition(state)
        else startGifFetch(state, state.submittedQuery, state.nextOffset)
    is GifAction.PageLoaded -> if (action.requestId != state.requestId || !state.loading) FeatureTransition(state)
        else FeatureTransition(state.copy(loading = false,
            items = if (action.error == null && action.page != null) {
                if (action.offset == 0) action.page.items else state.items + action.page.items
            } else state.items,
            nextOffset = if (action.error == null) action.page?.nextOffset else state.nextOffset,
            error = action.error ?: if (action.page == null) "GIPHY returned no results." else null))
    is GifAction.Choose -> if (state.inserting) FeatureTransition(state) else state.items.firstOrNull { it.id == action.id }?.let {
        val id = state.insertId + 1
        FeatureTransition(state.copy(inserting = true, insertId = id, error = null, status = null), listOf(GifEffect.Insert(id, it)))
    } ?: FeatureTransition(state)
    is GifAction.Inserted -> if (action.insertId != state.insertId) FeatureTransition(state)
        else FeatureTransition(state.copy(inserting = false, error = action.error,
            status = if (action.error == null) "GIF handed to editor." else null))
}

private fun startGifFetch(state: GifState, query: String, offset: Int): FeatureTransition<GifState, GifEffect> {
    if (!state.configured) return FeatureTransition(state.copy(error = "Configure your own GIPHY API key first."))
    val id = state.requestId + 1
    return FeatureTransition(state.copy(submittedQuery = query, items = if (offset == 0) emptyList() else state.items,
        nextOffset = if (offset == 0) null else state.nextOffset, loading = true, requestId = id, error = null),
        listOf(GifEffect.Fetch(id, query, offset)))
}

internal data class GifPorts(
    val readKey: () -> String,
    val saveKey: (String) -> Unit,
    val fetch: suspend (String, String, Int) -> GifPage,
    val capture: () -> FeatureEditorSnapshot?,
    val insert: (FeatureEditorSnapshot, GifItem) -> Boolean
)

internal suspend fun runGifEffect(effect: GifEffect, ports: GifPorts): GifAction = when (effect) {
    GifEffect.ReadConfiguration -> try {
        GifAction.Configured(ports.readKey().isNotBlank())
    } catch (_: Exception) { GifAction.Configured(false, "Saved key unavailable. Enter a new key or remove it.") }
    is GifEffect.SaveConfiguration -> try {
        ports.saveKey(effect.key); GifAction.KeySaved(true, effect.key.isNotBlank())
    } catch (_: Exception) { GifAction.KeySaved(false) }
    is GifEffect.Fetch -> try {
        val key = ports.readKey().takeIf { it.isNotBlank() } ?: error("Configure your own GIPHY API key first.")
        GifAction.PageLoaded(effect.requestId, effect.offset, ports.fetch(key, effect.query, effect.offset))
    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
      catch (_: Exception) { GifAction.PageLoaded(effect.requestId, effect.offset, null, "Could not load GIFs. Check your connection and GIPHY key.") }
    is GifEffect.Insert -> {
        val snapshot = ports.capture()
        if (snapshot == null) GifAction.Inserted(effect.insertId, "No active editor is available.")
        else try {
            val handedToEditor = ports.insert(snapshot, effect.item)
            GifAction.Inserted(effect.insertId, if (handedToEditor) null else "This editor cannot accept GIFs, or the editing position changed. Try an editor that supports image/GIF rich content.")
        } catch (_: Exception) { GifAction.Inserted(effect.insertId, "Could not hand the GIF to this editor.") }
    }
}

