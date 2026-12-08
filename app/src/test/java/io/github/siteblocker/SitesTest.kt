package io.github.siteblocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SitesTest {
    private fun first(q: String, added: Set<String> = emptySet()) = Sites.search(q, added).firstOrNull()?.domain

    @Test
    fun findsByKoreanOrEnglishNameOrDomain() {
        assertEquals("youtube.com", first("유튜"))
        assertEquals("youtube.com", first("you"))
        assertEquals("youtube.com", first("https://www.youtube.com/watch?v=1"))
        assertEquals("instagram.com", first("인스타"))
        assertEquals("x.com", first("트위터"))
        assertEquals("namu.wiki", first("나무"))
        assertEquals("chzzk.naver.com", first("치지직"))
    }

    @Test
    fun leavesOutSitesAlreadyCovered() {
        assertTrue(Sites.search("유튜", setOf("youtube.com")).isEmpty())
        // naver.com covers chzzk.naver.com and the other Naver sites.
        assertTrue(Sites.search("치지직", setOf("naver.com")).isEmpty())
        assertTrue(Sites.popular(setOf("youtube.com")).none { it.domain == "youtube.com" })
    }

    @Test
    fun emptyOrUnknownQueryGivesNothing() {
        assertTrue(Sites.search("  ", emptySet()).isEmpty())
        assertTrue(Sites.search("zzqqxx", emptySet()).isEmpty())
    }

    @Test
    fun catalogueDomainsAreValidAndUnique() {
        val domains = Sites.ALL.map { it.domain }
        assertEquals(domains.size, domains.toSet().size)
        for (d in domains) assertEquals(d, io.github.siteblocker.dns.Domains.normalize(d))
    }
}
