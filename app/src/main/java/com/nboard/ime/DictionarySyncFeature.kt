package com.nboard.ime


internal data class DictionaryData(
    val words: Map<String, Int> = emptyMap(),
    val bigrams: Map<String, Int> = emptyMap(),
    val trigrams: Map<String, Int> = emptyMap(),
    val replacements: Map<String, String> = emptyMap()
)

internal data class DictionaryLocal(val data: DictionaryData, val baseline: DictionaryData)
internal data class DictionaryConflict(val category: String, val key: String)
internal data class DictionaryMerge(val data: DictionaryData, val conflicts: List<DictionaryConflict>)

/** A missing key is a deletion; unlike union/maximum-count merging, it cannot be resurrected. */
internal fun mergeDictionary(
    baseline: DictionaryData, local: DictionaryData, remote: DictionaryData,
    prefer: Boolean? = null
): DictionaryMerge {
    val conflicts = ArrayList<DictionaryConflict>()
    fun <V> merge(category: String, before: Map<String, V>, left: Map<String, V>, right: Map<String, V>): Map<String, V> {
        val result = sortedMapOf<String, V>()
        (before.keys + left.keys + right.keys).sorted().forEach { key ->
            val b = before[key]
            val l = left[key]
            val r = right[key]
            val value = when {
                l == r -> l
                l == b -> r
                r == b -> l
                else -> {
                    conflicts += DictionaryConflict(category, key)
                    if (prefer == true) l else if (prefer == false) r else null
                }
            }
            if (value != null) result[key] = value
        }
        return result
    }
    val result = DictionaryData(
        merge("Learned words", baseline.words, local.words, remote.words),
        merge("Word pairs", baseline.bigrams, local.bigrams, remote.bigrams),
        merge("Word triples", baseline.trigrams, local.trigrams, remote.trigrams),
        merge("Text replacements", baseline.replacements, local.replacements, remote.replacements)
    )
    return DictionaryMerge(result, conflicts)
}

internal data class DictionarySyncConfig(val url: String, val username: String, val password: String)
internal data class DictionaryRemote(val data: DictionaryData?, val etag: String?)
internal data class DictionaryPending(
    val original: DictionaryLocal, val remote: DictionaryRemote, val conflicts: List<DictionaryConflict>
)

internal data class DictionarySyncState(
    val url: String = "", val username: String = "", val password: String = "",
    val passphrase: String = "", val busy: Boolean = false, val request: Long = 0,
    val status: String = "Sync is manual and encrypted before upload.",
    val pending: DictionaryPending? = null
)

internal sealed interface DictionarySyncAction {
    data class Url(val value: String) : DictionarySyncAction
    data class Username(val value: String) : DictionarySyncAction
    data class Password(val value: String) : DictionarySyncAction
    data class Passphrase(val value: String) : DictionarySyncAction
    data object Sync : DictionarySyncAction
    data class Resolve(val useLocal: Boolean) : DictionarySyncAction
    data class Prepared(val request: Long, val pending: DictionaryPending) : DictionarySyncAction
    data class Completed(val request: Long, val message: String) : DictionarySyncAction
}

internal sealed interface DictionarySyncEffect {
    data class Execute(val request: Long, val config: DictionarySyncConfig, val passphrase: String,
                       val pending: DictionaryPending? = null, val useLocal: Boolean? = null) : DictionarySyncEffect
}

internal fun initialDictionarySyncState(url: String = "", username: String = "") =
    DictionarySyncState(url = url, username = username)

internal fun reduceDictionarySync(state: DictionarySyncState, action: DictionarySyncAction):
    FeatureTransition<DictionarySyncState, DictionarySyncEffect> = when (action) {
    is DictionarySyncAction.Url -> FeatureTransition(state.copy(url = action.value, pending = null))
    is DictionarySyncAction.Username -> FeatureTransition(state.copy(username = action.value, pending = null))
    is DictionarySyncAction.Password -> FeatureTransition(state.copy(password = action.value, pending = null))
    is DictionarySyncAction.Passphrase -> FeatureTransition(state.copy(passphrase = action.value, pending = null))
    DictionarySyncAction.Sync -> {
        if (state.busy) FeatureTransition(state)
        else if (state.url.isBlank() || state.username.isBlank() ||
            state.passphrase.length < 12) FeatureTransition(state.copy(status = "Enter a WebDAV URL, username and passphrase of at least 12 characters."))
        else {
            val id = state.request + 1
            FeatureTransition(state.copy(busy = true, request = id, pending = null, status = "Syncing…"),
                listOf(DictionarySyncEffect.Execute(id, DictionarySyncConfig(state.url.trim(), state.username, state.password), state.passphrase)))
        }
    }
    is DictionarySyncAction.Resolve -> {
        val pending = state.pending
        if (state.busy || pending == null) FeatureTransition(state)
        else {
            val id = state.request + 1
            FeatureTransition(state.copy(busy = true, request = id, status = "Resolving conflicts…"),
                listOf(DictionarySyncEffect.Execute(id, DictionarySyncConfig(state.url.trim(), state.username, state.password),
                    state.passphrase, pending, action.useLocal)))
        }
    }
    is DictionarySyncAction.Prepared -> if (action.request != state.request) FeatureTransition(state)
        else FeatureTransition(state.copy(busy = false, pending = action.pending,
            status = "Conflicting edits need an explicit choice. No local or remote data was changed."))
    is DictionarySyncAction.Completed -> if (action.request != state.request) FeatureTransition(state)
        else FeatureTransition(state.copy(busy = false, pending = null, status = action.message,
            password = if (action.message == "Encrypted dictionary synced.") "" else state.password,
            passphrase = if (action.message == "Encrypted dictionary synced.") "" else state.passphrase))
}

