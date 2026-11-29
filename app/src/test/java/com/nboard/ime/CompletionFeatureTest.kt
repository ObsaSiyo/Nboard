package com.nboard.ime

import org.junit.Assert.*
import org.junit.Test

class CompletionFeatureTest {
    private val offer = CompletionOffer(FeatureEditorSnapshot(1, "see you ", "", ""), "tomorrow morning")

    @Test fun offeringOrDismissingNeverInsertsText() {
        val shown = reduceCompletion(CompletionState(), CompletionAction.Offer(offer))
        assertTrue(shown.effects.none { it is CompletionEffect.Insert })
        val dismissed = reduceCompletion(shown.state, CompletionAction.Dismiss)
        assertNull(dismissed.state.offer)
        assertTrue(dismissed.effects.none { it is CompletionEffect.Insert })
        assertNull(reduceCompletion(dismissed.state, CompletionAction.Offer(offer)).state.offer)
    }

    @Test fun acceptingUsesOriginalEditorSnapshotAndReportsRejectedInsertion() {
        val shown = reduceCompletion(CompletionState(), CompletionAction.Offer(offer)).state
        val effect = reduceCompletion(shown, CompletionAction.Accept).effects.filterIsInstance<CompletionEffect.Insert>().single()
        var attempted: Pair<FeatureEditorSnapshot, String>? = null
        val result = runCompletionEffect(effect, { editor, text -> attempted = editor to text; false }, {})
        assertEquals(offer.editor to "tomorrow morning ", attempted)
        assertEquals(CompletionAction.Inserted(false), result)
        assertNotNull(reduceCompletion(CompletionState(), result!!).state.error)
    }

    @Test fun changingContextAllowsANewOfferAfterDismissal() {
        val dismissed = reduceCompletion(CompletionState(offer), CompletionAction.Dismiss).state
        val moved = offer.copy(editor = offer.editor.copy(sessionId = 2))
        assertEquals(moved, reduceCompletion(dismissed, CompletionAction.Offer(moved)).state.offer)
    }
}
