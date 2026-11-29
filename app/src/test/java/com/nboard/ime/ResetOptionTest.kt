package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResetOptionTest {
    @Test
    fun learnedResetKeepsReplacementsAndSettings() {
        val learned = KeyboardModeSettings.keysToReset(ResetOption.LEARNED)
        assertTrue("learned_word_counts" in learned && "autocorrect_rejected" in learned)
        assertTrue("typing_text_replacements" !in learned)
        assertTrue("typing_double_space_period" !in learned)
    }

    @Test
    fun optionsNeverShareKeys() {
        val all = ResetOption.entries.flatMap(KeyboardModeSettings::keysToReset)
        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun resetNeverTouchesCredentialsOrLanguages() {
        val all = ResetOption.entries.flatMap(KeyboardModeSettings::keysToReset)
        assertTrue(all.none { "api_key" in it || it.startsWith("language_profile") || it == "theme_mode" })
    }
}
