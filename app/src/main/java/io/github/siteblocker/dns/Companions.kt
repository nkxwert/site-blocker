package io.github.siteblocker.dns

/**
 * Domains a service needs besides its main one: short links, CDNs and API hosts.
 * Blocking only "youtube.com" still lets the app play videos from googlevideo.com
 * and youtu.be links open, so these are blocked along with the main entry.
 *
 * Only domains used by that one service are listed, so nothing unrelated breaks.
 */
object Companions {
    private val MAP: Map<String, List<String>> = mapOf(
        "youtube.com" to listOf(
            "youtu.be", "yt.be", "youtube-nocookie.com", "ytimg.com", "googlevideo.com",
            "youtubei.googleapis.com", "youtube.googleapis.com", "youtubekids.com",
        ),
        "instagram.com" to listOf("cdninstagram.com", "instagr.am", "ig.me"),
        "facebook.com" to listOf("fb.com", "fb.me", "fb.watch", "fbcdn.net", "facebook.net"),
        "tiktok.com" to listOf(
            "tiktokv.com", "tiktokv.us", "tiktokcdn.com", "tiktokcdn-us.com", "tiktokw.us",
            "ttwstatic.com", "byteoversea.com", "ibytedtos.com", "musical.ly",
        ),
        "x.com" to listOf("twitter.com", "twimg.com", "t.co"),
        "twitter.com" to listOf("x.com", "twimg.com", "t.co"),
        "reddit.com" to listOf("redd.it", "redditmedia.com", "redditstatic.com", "reddituploads.com"),
        "netflix.com" to listOf("nflxvideo.net", "nflximg.net", "nflxext.com", "nflxso.net"),
        "twitch.tv" to listOf("ttvnw.net", "jtvnw.net", "twitchcdn.net"),
        "discord.com" to listOf("discord.gg", "discordapp.com", "discordapp.net", "discord.media"),
        "threads.net" to listOf("threads.com"),
        "threads.com" to listOf("threads.net"),
        "pinterest.com" to listOf("pinimg.com", "pin.it"),
        "sooplive.co.kr" to listOf("afreecatv.com"),
        "afreecatv.com" to listOf("sooplive.co.kr"),
    )

    fun of(rule: String): List<String> = MAP[rule].orEmpty()

    /**
     * Every blocked domain mapped to the entry the user added for it. The user's own
     * entries win when a domain is both an entry and another entry's companion.
     */
    fun expand(rules: Set<String>, includeCompanions: Boolean): Map<String, String> {
        val map = HashMap<String, String>()
        for (r in rules) map[r] = r
        if (includeCompanions) {
            for (r in rules) for (c in of(r)) map.putIfAbsent(c, r)
        }
        return map
    }
}
