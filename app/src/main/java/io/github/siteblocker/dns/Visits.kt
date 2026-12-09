package io.github.siteblocker.dns

/**
 * Tells a visit apart from background traffic, so blocks are only counted and
 * notified when the user likely tried to open the site.
 *
 * Companion domains (CDNs, short links) are pulled in by other sites and apps
 * all the time: a news page with an embedded video asks for ytimg.com, and
 * Facebook's tracking script on countless sites asks for facebook.net. Hosts
 * like graph.facebook.com are SDK calls from unrelated apps. Those are still
 * blocked, just quietly.
 */
object Visits {
    private val BACKGROUND = setOf(
        "graph", "api", "apis", "analytics", "pixel", "connect", "ads", "ad", "adservice",
        "stats", "metrics", "telemetry", "log", "logs", "logging", "sdk", "tracking", "beacon",
        "widgets", "platform", "syndication", "push", "notify", "notifications",
    )

    fun isVisit(domain: String, rule: String): Boolean {
        val d = domain.lowercase().trimEnd('.')
        if (d == rule) return true
        if (!d.endsWith(".$rule")) return false // a companion domain
        val first = d.substringBefore('.')
        return first !in BACKGROUND
    }
}
