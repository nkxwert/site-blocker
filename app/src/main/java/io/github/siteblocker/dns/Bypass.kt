package io.github.siteblocker.dns

/**
 * Ways apps get around the system resolver, and how the blocker shuts them.
 *
 * - Browsers' secure DNS (DNS over HTTPS) first looks up its provider's host name
 *   through the system resolver. Answering NXDOMAIN for those names makes the
 *   browser fall back to plain DNS, which the blocker sees. Firefox also turns its
 *   default DoH off when the canary domain use-application-dns.net doesn't resolve.
 * - Some apps send DNS straight to a public resolver such as 8.8.8.8. Those
 *   addresses are routed into the VPN: port-53 queries are filtered like any other,
 *   and TCP connections (DoH, DNS over TLS) are reset so apps fall back quickly.
 */
object Bypass {
    private val DOH_HOSTS = setOf(
        "use-application-dns.net",
        "dns.google", "dns.google.com", "8888.google",
        "cloudflare-dns.com", "one.one.one.one", "1dot1dot1dot1.cloudflare-dns.com",
        "dns.quad9.net", "dns9.quad9.net", "dns10.quad9.net", "dns11.quad9.net",
        "doh.opendns.com", "doh.familyshield.opendns.com",
        "dns.nextdns.io", "dns.adguard.com", "dns.adguard-dns.com", "unfiltered.adguard-dns.com",
        "family.adguard-dns.com", "doh.cleanbrowsing.org", "doh.dns.sb", "dns.alidns.com",
        "doh.pub", "dns.controld.com", "freedns.controld.com", "doh.mullvad.net", "dns.mullvad.net",
        "doh.xfinity.com", "dns.twnic.tw", "doh.libredns.gr",
    )

    /** Well-known public resolvers (Google, Cloudflare, Quad9, OpenDNS, AdGuard, CleanBrowsing). */
    val DNS_IPV4 = listOf(
        "8.8.8.8", "8.8.4.4", "1.1.1.1", "1.0.0.1", "9.9.9.9", "149.112.112.112",
        "208.67.222.222", "208.67.220.220", "94.140.14.14", "94.140.15.15",
        "185.228.168.9", "185.228.169.9",
    )

    val DNS_IPV6 = listOf(
        "2001:4860:4860::8888", "2001:4860:4860::8844",
        "2606:4700:4700::1111", "2606:4700:4700::1001",
        "2620:fe::fe", "2620:fe::9",
    )

    /** True for a secure-DNS provider name or any subdomain of one. */
    fun isDohHost(domain: String): Boolean = Domains.isBlocked(domain, DOH_HOSTS)
}
