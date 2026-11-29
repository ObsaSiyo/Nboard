package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LearnedPhraseCompletionTest {
    @Test fun requiresRepeatedEvidenceForAtLeastTwoWords() {
        assertNull(LearnedPhraseCompletion.suggest("see", "you", mapOf("see|you|soon" to 1, "you|soon|again" to 5)))
        assertNull(LearnedPhraseCompletion.suggest("see", "you", mapOf("see|you|soon" to 4)))
    }

    @Test fun rejectsAmbiguousLocalTransitions() {
        assertNull(LearnedPhraseCompletion.suggest("see", "you", mapOf(
            "see|you|soon" to 4, "see|you|later" to 3, "you|soon|again" to 5
        )))
    }

    @Test fun extendsOnlyConfidentLearnedChain() {
        assertEquals("soon again", LearnedPhraseCompletion.suggest("see", "you", mapOf(
            "see|you|soon" to 5, "you|soon|again" to 3, "soon|again|tomorrow" to 1
        )))
    }
}
