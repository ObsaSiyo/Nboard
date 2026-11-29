package com.nboard.ime

internal data class CompletionOffer(val editor: FeatureEditorSnapshot, val suffix: String)
internal data class CompletionState(
    val offer: CompletionOffer? = null,
    val dismissed: CompletionOffer? = null,
    val error: String? = null
)
internal sealed interface CompletionAction {
    data class Offer(val value: CompletionOffer?) : CompletionAction
    data object Accept : CompletionAction
    data object Dismiss : CompletionAction
    data class Inserted(val success: Boolean) : CompletionAction
}
internal sealed interface CompletionEffect {
    data class Preview(val offer: CompletionOffer?) : CompletionEffect
    data class Insert(val offer: CompletionOffer) : CompletionEffect
}

internal fun reduceCompletion(state: CompletionState, action: CompletionAction): FeatureTransition<CompletionState, CompletionEffect> =
    when (action) {
        is CompletionAction.Offer -> {
            val next = action.value?.takeIf { it.suffix.isNotBlank() && it != state.dismissed }
            if (next == state.offer && state.error == null) FeatureTransition(state)
            else FeatureTransition(CompletionState(next, state.dismissed.takeIf { it == action.value }),
                listOf(CompletionEffect.Preview(next)))
        }
        CompletionAction.Accept -> state.offer?.let {
            FeatureTransition(state.copy(offer = null, dismissed = it, error = null),
                listOf(CompletionEffect.Preview(null), CompletionEffect.Insert(it)))
        } ?: FeatureTransition(state)
        CompletionAction.Dismiss -> FeatureTransition(state.copy(offer = null, dismissed = state.offer, error = null),
            listOf(CompletionEffect.Preview(null)))
        is CompletionAction.Inserted -> FeatureTransition(state.copy(error = if (action.success) null else "The editor changed. Suggestion was not inserted."))
    }

internal fun runCompletionEffect(
    effect: CompletionEffect,
    insert: (FeatureEditorSnapshot, String) -> Boolean,
    preview: (CompletionOffer?) -> Unit
): CompletionAction? = when (effect) {
    is CompletionEffect.Preview -> { preview(effect.offer); null }
    is CompletionEffect.Insert -> CompletionAction.Inserted(insert(effect.offer.editor, effect.offer.suffix + " "))
}

/** Opt-in protocol: a cooperating editor renders a preview without changing its document. */
internal const val INLINE_COMPLETION_CAPABILITY = "com.nboard.ime.inline_completion.v1"
internal const val INLINE_COMPLETION_COMMAND = "com.nboard.ime.INLINE_COMPLETION_PREVIEW"
