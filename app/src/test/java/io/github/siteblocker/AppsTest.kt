package io.github.siteblocker

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppsTest {
    private val self = "io.github.siteblocker"
    private val browsers = setOf("org.mozilla.firefox", "com.brave.browser")

    @Test fun browsersAndBlockedAppsAreProtected() {
        listOf("org.mozilla.firefox", "com.google.android.youtube", "com.kakao.talk", "com.android.chrome", self)
            .forEach { assertTrue(it, Apps.isProtected(it, browsers, self)) }
    }

    @Test fun bankingAppsAndGamesCanBeExcepted() {
        listOf("com.kbstar.kbbank", "viva.republica.toss", "com.nexon.maplem")
            .forEach { assertFalse(it, Apps.isProtected(it, browsers, self)) }
    }
}
