package io.github.siteblocker.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainsTest {

    @Test
    fun normalizesUrls() {
        assertEquals("youtube.com", Domains.normalize("https://www.YouTube.com/watch?v=1"))
        assertEquals("m.youtube.com", Domains.normalize("m.youtube.com"))
        assertEquals("example.com", Domains.normalize("  *.example.com. "))
        assertEquals("example.com", Domains.normalize("http://user:pw@example.com:8080/x"))
        assertEquals("xn--3e0b707e.kr", Domains.normalize("한국.kr"))
    }

    @Test
    fun rejectsInvalid() {
        assertNull(Domains.normalize(""))
        assertNull(Domains.normalize("localhost"))
        assertNull(Domains.normalize("not a domain"))
        assertNull(Domains.normalize("-bad-.com"))
    }

    @Test
    fun matchesSubdomains() {
        val blocked = setOf("youtube.com")
        assertTrue(Domains.isBlocked("youtube.com", blocked))
        assertTrue(Domains.isBlocked("www.youtube.com", blocked))
        assertTrue(Domains.isBlocked("i.ytimg.youtube.com.", blocked))
        assertFalse(Domains.isBlocked("notyoutube.com", blocked))
        assertFalse(Domains.isBlocked("youtube.com.evil.net", blocked))
        assertFalse(Domains.isBlocked("example.com", emptySet()))
    }

    @Test
    fun reportsMatchingRule() {
        val blocked = setOf("youtube.com", "music.youtube.com")
        assertEquals("music.youtube.com", Domains.matchingRule("a.music.youtube.com", blocked))
        assertEquals("youtube.com", Domains.matchingRule("M.YouTube.com.", blocked))
        assertNull(Domains.matchingRule("example.com", blocked))
    }

    @Test
    fun displaysUnicode() {
        assertEquals("한국.kr", Domains.display("xn--3e0b707e.kr"))
        assertEquals("youtube.com", Domains.display("youtube.com"))
    }
}
