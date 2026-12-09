package io.github.siteblocker.dns

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestrictedTest {
    @Test fun rotatingPirateAddressesAreCaught() {
        listOf("newtoki470.com", "www.newtoki123.net", "toonkor427.com", "booktoki.com", "torrentqq321.com", "noonoo.tv")
            .forEach { assertTrue(it, Restricted.matches(it)) }
    }

    @Test fun adultSitesAreCaught() {
        listOf("pornhub.com", "cdn.xvideos-cdn.com", "anything.xxx", "freepornsite.net", "m.xhamster.com", "missav123.com")
            .forEach { assertTrue(it, Restricted.matches(it)) }
    }

    @Test fun ordinarySitesPass() {
        listOf(
            "naver.com", "comic.naver.com", "webtoons.com", "kakao.com", "youtube.com", "essex.ac.uk",
            "utorrent.com", "qbittorrent.org", "newtokiyo.com", "toonkorea.org", "google.com",
        ).forEach { assertFalse(it, Restricted.matches(it)) }
    }
}

class VisitsTest {
    @Test fun mainSiteAndPagesAreVisits() {
        assertTrue(Visits.isVisit("youtube.com", "youtube.com"))
        assertTrue(Visits.isVisit("m.youtube.com", "youtube.com"))
        assertTrue(Visits.isVisit("i.instagram.com", "instagram.com"))
    }

    @Test fun companionsAndSdkCallsAreNot() {
        assertFalse(Visits.isVisit("i.ytimg.com", "youtube.com"))
        assertFalse(Visits.isVisit("connect.facebook.net", "facebook.com"))
        assertFalse(Visits.isVisit("graph.facebook.com", "facebook.com"))
        assertFalse(Visits.isVisit("notyoutube.com", "youtube.com"))
    }
}
