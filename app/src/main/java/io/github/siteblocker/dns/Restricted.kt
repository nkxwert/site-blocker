package io.github.siteblocker.dns

/**
 * Illegal and adult sites, blocked outright when the group is on: no time
 * limit opens them and the allow list doesn't apply.
 *
 * Pirate webtoon, video and torrent sites keep moving to a new numbered
 * address ("newtoki470.com"), so a label that is one of these names, with or
 * without digits after it, is caught on any domain. Adult sites are matched by
 * name, by a few words no ordinary site uses, and by adult-only TLDs; the
 * family DNS resolvers in [io.github.siteblocker.vpn.Upstreams] catch the rest.
 */
object Restricted {
    private val NAMES = listOf(
        // Pirate webtoons, manga and novels
        "newtoki", "manatoki", "booktoki", "toonkor", "funbe", "wfwf", "blacktoon", "copytoon",
        "toonsarang", "toonmoa", "11toon", "agitoon", "jmana", "manamoa", "marumaru", "hitomi",
        // Pirate TV, film and anime streaming
        "noonoo", "nunutv", "tvwiki", "tvmon", "kokoatv", "linkkf", "ohli24", "dramaday",
        // Torrent sites
        "torrentqq", "torrentsee", "torrentmax", "torrentsome", "torrentdia", "torrentjok",
        "torrentwiz", "torrentmobile", "torrentmap", "torrenttop", "torrentview",
        // Adult
        "pornhub", "xvideos", "xnxx", "xhamster", "redtube", "youporn", "spankbang", "eporner",
        "chaturbate", "stripchat", "bongacams", "onlyfans", "missav", "javlibrary", "javdb",
        "avsee", "yadong", "nhentai", "exhentai", "fc2ppv", "camsoda", "livejasmin",
    )
    private val NAME = Regex("^(${NAMES.joinToString("|")})(\\d*|-[a-z0-9-]*)$")

    /** Found inside any label; no ordinary site has them in its name. */
    private val WORDS = listOf("porn", "hentai", "xxx")

    private val TLDS = setOf("xxx", "porn", "sex", "adult")

    fun matches(domain: String): Boolean {
        val labels = domain.lowercase().trimEnd('.').split('.')
        if (labels.size < 2) return false
        if (labels.last() in TLDS) return true
        return labels.any { label -> NAME.matches(label) || WORDS.any { it in label } }
    }
}
