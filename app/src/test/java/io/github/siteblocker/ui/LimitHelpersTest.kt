package io.github.siteblocker.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LimitHelpersTest {
    @Test
    fun givingMoreTimeLoosens() {
        assertTrue(loosensLimit(null, 5)) // always blocked -> any allowance
        assertTrue(loosensLimit(15, 30))
        assertFalse(loosensLimit(30, 15))
        assertFalse(loosensLimit(30, null)) // back to always blocked
        assertFalse(loosensLimit(null, null))
    }

    @Test
    fun formatsCountdownsAndMinutes() {
        assertEquals("13:37", clock(13 * 60_000L + 37_000))
        assertEquals("0:01", clock(1)) // rounds up, never shows 0:00 while open
        assertEquals(1, minutesUp(1))
        assertEquals(1, minutesUp(60_000))
        assertEquals(2, minutesUp(60_001))
        assertEquals(0, minutesUp(0))
    }
}
