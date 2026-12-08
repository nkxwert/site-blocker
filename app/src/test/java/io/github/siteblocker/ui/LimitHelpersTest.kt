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

class QuoteTest {
    @Test
    fun nextQuoteNeverRepeatsAndStaysInRange() {
        val random = kotlin.random.Random(42)
        var current = -1
        repeat(500) {
            val next = nextQuote(current, 20, random)
            assertTrue(next in 0 until 20)
            assertTrue(next != current)
            current = next
        }
        assertEquals(0, nextQuote(0, 1))
    }

    /** Each language's texts and authors must pair up one to one. */
    @Test
    fun quoteArraysLineUp() {
        val sizes = listOf("values", "values-ko").map { dir ->
            val xml = java.io.File("src/main/res/$dir/quotes.xml").readText()
            fun count(name: String) = Regex("<string-array name=\"$name\">(.*?)</string-array>", RegexOption.DOT_MATCHES_ALL)
                .find(xml)!!.groupValues[1].split("<item>").size - 1
            assertEquals(dir, count("quote_texts"), count("quote_authors"))
            assertTrue(dir, count("quote_texts") >= 10)
            count("quote_texts")
        }
        // Switching the quote language keeps the same list, just translated.
        assertEquals(sizes[0], sizes[1])
    }
}
