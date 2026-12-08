package io.github.siteblocker.dns

import java.net.IDN

object Domains {
    private val VALID = Regex("^([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z0-9-]{2,63}$")

    /**
     * Turns user input such as "https://www.YouTube.com/watch?v=1" into "youtube.com".
     * Returns null when the input isn't a usable domain.
     */
    fun normalize(raw: String): String? {
        var s = raw.trim().lowercase()
        s = s.substringAfter("://")
        s = s.substringBefore('/').substringBefore('?').substringBefore('#')
        s = s.substringAfter('@') // drop user:pass@
        s = s.substringBefore(':') // drop port
        s = s.removePrefix("*.").removePrefix("www.").trimEnd('.')
        if (s.isEmpty()) return null
        s = try {
            IDN.toASCII(s) // e.g. 한국.kr -> xn--3e0b707e.kr
        } catch (e: IllegalArgumentException) {
            return null
        }
        return s.takeIf { it.length <= 253 && VALID.matches(it) }
    }

    /** True if [domain] or any parent domain of it is in [blocked]. */
    fun isBlocked(domain: String, blocked: Set<String>): Boolean {
        if (blocked.isEmpty()) return false
        var d = domain.lowercase().trimEnd('.')
        while (true) {
            if (d in blocked) return true
            val dot = d.indexOf('.')
            if (dot < 0) return false
            d = d.substring(dot + 1)
        }
    }
}
