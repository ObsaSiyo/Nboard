package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoskDictationTest {
    @Test fun languageSelectionUsesOnlySupportedModels() {
        assertEquals("en", voskModelForLanguage("en-GB")?.id)
        assertEquals("fr", voskModelForLanguage("fr_CA")?.id)
        assertNull(voskModelForLanguage("es-ES"))
    }

    @Test fun finalResultsNeverTreatPartialTextAsCommittedSpeech() {
        assertEquals("spoken words", parseVoskText("""{"partial":"spoken words"}""", final = false))
        assertEquals("", parseVoskText("""{"partial":"spoken words"}""", final = true))
        assertEquals("finished", parseVoskText("""{"text":"finished"}""", final = true))
        assertEquals("", parseVoskText("not JSON", final = true))
    }

    @Test fun archiveEntriesCannotEscapePrivateModelDirectory() {
        assertFalse(isSafeZipEntry("../outside"))
        assertFalse(isSafeZipEntry("model/../../outside"))
        assertFalse(isSafeZipEntry("/absolute"))
        assertFalse(isSafeZipEntry("model\\outside"))
        assertTrue(isSafeZipEntry("vosk-model-small-en-us-0.15/am/final.mdl"))
    }
}
