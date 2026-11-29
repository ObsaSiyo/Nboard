package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class IconDescriptionTest {
    @Test
    fun iconKeysAreNamedForScreenReaders() {
        assertEquals("Shift", iconDescription("ic_arrow_big_up_lucide"))
        assertEquals("Shift", iconDescription("ic_shift_custom_flipped"))
        assertEquals("Delete", iconDescription("ic_backspace_lucide"))
        assertEquals("Enter", iconDescription("ic_corner_down_left_lucide"))
        assertEquals("Send", iconDescription("ic_send_lucide"))
        assertEquals("Globe", iconDescription("ic_globe_lucide"))
        assertEquals("Chevron right", iconDescription("ic_chevron_right_lucide"))
    }
}
