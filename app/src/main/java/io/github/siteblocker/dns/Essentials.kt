package io.github.siteblocker.dns

/**
 * Connections the phone itself needs, always allowed in block-all mode: Android's
 * connectivity and time checks, Google Play and its push messages (which every
 * app's notifications ride on), Samsung's system services, and this app's icons.
 */
object Essentials {
    val DOMAINS: Set<String> = setOf(
        // Connectivity checks, time, Play services and push (FCM).
        "gstatic.com", "android.com", "googleapis.com", "gvt1.com", "gvt2.com", "gvt3.com",
        "mtalk.google.com", "android.clients.google.com", "play.google.com", "accounts.google.com",
        "clients3.google.com", "clients4.google.com", "play-lh.googleusercontent.com", "ggpht.com",
        // Samsung system services.
        "samsung.com", "samsungosp.com", "samsungcloud.com",
        // Site icons in this app.
        "icons.duckduckgo.com",
    )

    /** Pre-filled the first time block-all is turned on, so messages keep arriving. */
    val DEFAULT_ALLOWED: Set<String> = setOf("kakao.com", "kakaocdn.net", "kakao.co.kr")
}
