package com.nboard.ime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderEfficiencyTest {
    @Test fun typingDataWritesDoNotInvalidateTheUi() {
        assertFalse(isUiRelevantPreference(KEY_LEARNED_WORD_COUNTS_JSON))
        assertFalse(isUiRelevantPreference(KEY_EMOJI_RECENTS_JSON))
        assertFalse(isUiRelevantPreference("per_app_recent_packages"))
    }

    @Test fun anyOtherOrUnknownSettingInvalidatesTheUi() {
        assertTrue(isUiRelevantPreference("theme_mode"))
        assertTrue(isUiRelevantPreference("key_height_percent"))
        assertTrue(isUiRelevantPreference("a_setting_added_next_year"))
        assertTrue(isUiRelevantPreference(null))
    }

    @Test fun stickerDirectoryIsOnlyListedWhenATagCouldMatch() {
        val tags = mapOf("a.png" to setOf("👍"))
        assertTrue(hasStickerTagged(tags, "👍🏽"))
        assertFalse(hasStickerTagged(tags, "😀"))
        assertFalse(hasStickerTagged(emptyMap(), "👍"))
    }
}
