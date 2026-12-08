package io.github.siteblocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerTest {
    private val min = 60_000L
    private val day = 20_000L

    @Test
    fun openRunsForTheRestOfTheAllowance() {
        val u = Usage(day, usedMs = 10 * min)
        val opened = Ledger.open(u, 30 * min, now = 1_000)!!
        assertTrue(Ledger.isOpen(opened, 1_000))
        assertEquals(1_000 + 20 * min, opened.openUntil)
        assertEquals(20 * min - 500, Ledger.remainingMs(opened, 30 * min, 1_500))
    }

    @Test
    fun cannotOpenWhenUsedUp() {
        assertNull(Ledger.open(Usage(day, usedMs = 30 * min), 30 * min, now = 0))
    }

    @Test
    fun lockChargesOnlyElapsedTime() {
        val opened = Ledger.open(Usage(day), 30 * min, now = 0)!!
        val locked = Ledger.lock(opened, now = 5 * min)
        assertFalse(Ledger.isOpen(locked, 5 * min))
        assertEquals(5 * min, locked.usedMs)
        assertEquals(25 * min, Ledger.remainingMs(locked, 30 * min, 5 * min))
    }

    @Test
    fun expiredSessionIsChargedInFull() {
        val opened = Ledger.open(Usage(day, usedMs = 10 * min), 30 * min, now = 0)!!
        val later = Ledger.normalize(opened, day, now = 25 * min)
        assertFalse(Ledger.isOpen(later, 25 * min))
        assertEquals(30 * min, later.usedMs)
        assertEquals(0, Ledger.remainingMs(later, 30 * min, 25 * min))
    }

    @Test
    fun newDayResetsUsage() {
        val used = Usage(day, usedMs = 30 * min)
        assertEquals(Usage(day + 1), Ledger.normalize(used, day + 1, now = 0))
    }

    @Test
    fun sessionSpanningMidnightKeepsRunning() {
        val opened = Ledger.open(Usage(day), 30 * min, now = 0)!!
        val nextDay = Ledger.normalize(opened, day + 1, now = 10 * min)
        assertTrue(Ledger.isOpen(nextDay, 10 * min))
        // Once it ends, the new day starts fresh.
        assertEquals(Usage(day + 1), Ledger.normalize(nextDay, day + 1, now = 31 * min))
    }
}
