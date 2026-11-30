package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TonePresetTest {
    @Test
    fun everyPresetIsAStandaloneRewriteInstruction() {
        assertEquals(5, TonePreset.entries.size)
        TonePreset.entries.forEach {
            assertTrue(it.instruction.startsWith("Rewrite"))
            assertTrue(it.label.isNotBlank())
        }
        assertEquals(TonePreset.entries.size, TonePreset.entries.map { it.label }.toSet().size)
    }
}
