package io.github.siteblocker

import io.github.siteblocker.ui.Quote
import io.github.siteblocker.ui.combineQuotes
import io.github.siteblocker.ui.hoursMinutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class HistoryTest {
    @Test
    fun countsBlocksPerDayAndSite() {
        var days = emptyMap<Long, DayRecord>()
        days = HistoryMath.addBlock(days, 100, "youtube.com")
        days = HistoryMath.addBlock(days, 100, "youtube.com")
        days = HistoryMath.addBlock(days, 100, "x.com")
        days = HistoryMath.addBlock(days, 101, "x.com")
        assertEquals(3, days[100]!!.totalBlocks)
        assertEquals(2, days[100]!!.blocks["youtube.com"])
        assertEquals(1, days[101]!!.totalBlocks)
    }

    @Test
    fun usedTimeIsSetNotAdded() {
        var days = HistoryMath.setUsed(emptyMap(), 100, "youtube.com", 60_000)
        days = HistoryMath.setUsed(days, 100, "youtube.com", 90_000)
        assertEquals(90_000L, days[100]!!.totalUsedMs)
        // Nothing to record leaves the map alone.
        assertSame(days, HistoryMath.setUsed(days, 100, "youtube.com", 90_000))
        assertSame(days, HistoryMath.setUsed(days, 102, "x.com", 0))
    }

    @Test
    fun pruneDropsOldDays() {
        val days = mapOf(1L to DayRecord(mapOf("a.com" to 1)), 500L to DayRecord(mapOf("a.com" to 1)))
        assertEquals(setOf(500L), HistoryMath.prune(days, today = 500, keepDays = 400).keys)
    }

    @Test
    fun hoursMinutesFormat() {
        assertEquals("0:00", hoursMinutes(0))
        assertEquals("0:01", hoursMinutes(5_000))
        assertEquals("1:05", hoursMinutes(65 * 60_000L))
    }

    @Test
    fun userQuotesCombineWithBuiltIn() {
        val builtIn = listOf(Quote("a", "x"))
        val own = listOf(UserQuote("mine"))
        assertEquals(listOf(Quote("a", "x"), Quote("mine", "")), combineQuotes(builtIn, own, true))
        assertEquals(listOf(Quote("mine", "")), combineQuotes(builtIn, own, false))
        // With none of the user's own, built-in ones still show.
        assertEquals(builtIn, combineQuotes(builtIn, emptyList(), false))
    }

    @Test
    fun quoteCleaning() {
        assertEquals(UserQuote("a b", "c"), QuoteStore.clean("  a \n b ", " c "))
        assertNull(QuoteStore.clean("   ", "x"))
        assertEquals(QuoteStore.MAX_LENGTH, QuoteStore.clean("x".repeat(500), "")!!.text.length)
    }
}
