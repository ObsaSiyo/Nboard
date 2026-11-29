package com.nboard.ime

import android.content.ClipDescription
import android.os.PersistableBundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClipboardSensitivityTest {
    @Test
    fun sensitiveDescription_isNotEligibleForClipboardCapture() {
        val description = ClipDescription("Private", arrayOf("text/plain"))
        description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }

        assertTrue(isSensitiveClipboardDescription(description))
    }

    @Test
    fun missingOrFalseSensitiveFlag_isNotMarkedSensitive() {
        val description = ClipDescription("Public", arrayOf("text/plain"))
        assertFalse(isSensitiveClipboardDescription(description))
        assertFalse(isSensitiveClipboardDescription(null))

        description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", false)
        }
        assertFalse(isSensitiveClipboardDescription(description))
    }
}
