package io.github.siteblocker.dns

/** A DNS query pulled out of an IPv4/UDP packet read from the tun interface. */
class DnsQuery(
    val srcAddr: ByteArray,
    val dstAddr: ByteArray,
    val srcPort: Int,
    val dstPort: Int,
    /** Raw DNS message (UDP payload). */
    val payload: ByteArray,
    /** Lower-cased query name, e.g. "www.example.com". */
    val domain: String,
    /** Offset in [payload] just past the first question (QNAME + QTYPE + QCLASS). */
    val questionEnd: Int,
)

/**
 * Minimal IPv4/UDP/DNS packet helpers. Only what the blocker needs:
 * parse an outgoing DNS query and build the matching reply packet.
 */
object Packets {
    private const val IPV4_HEADER = 20
    private const val UDP_HEADER = 8
    private const val PROTO_UDP = 17
    private const val DNS_PORT = 53

    fun parseDnsQuery(packet: ByteArray, length: Int = packet.size): DnsQuery? {
        if (length < IPV4_HEADER + UDP_HEADER) return null
        if (((packet[0].toInt() shr 4) and 0x0F) != 4) return null
        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < IPV4_HEADER) return null
        if ((packet[9].toInt() and 0xFF) != PROTO_UDP) return null
        // Skip fragments (MF flag set or non-zero offset); DNS queries never need them.
        if ((u16(packet, 6) and 0x3FFF) != 0) return null

        val totalLength = minOf(u16(packet, 2), length)
        if (totalLength < ihl + UDP_HEADER) return null
        val srcPort = u16(packet, ihl)
        val dstPort = u16(packet, ihl + 2)
        if (dstPort != DNS_PORT) return null

        val payload = packet.copyOfRange(ihl + UDP_HEADER, totalLength)
        val (domain, questionEnd) = readQuestion(payload) ?: return null
        return DnsQuery(
            srcAddr = packet.copyOfRange(12, 16),
            dstAddr = packet.copyOfRange(16, 20),
            srcPort = srcPort,
            dstPort = dstPort,
            payload = payload,
            domain = domain,
            questionEnd = questionEnd,
        )
    }

    /** Returns the first question's name and the offset where that question ends. */
    internal fun readQuestion(dns: ByteArray): Pair<String, Int>? {
        if (dns.size < 12) return null
        if ((dns[2].toInt() and 0x80) != 0) return null // QR=1: a response, not a query
        if (u16(dns, 4) < 1) return null // no questions

        val name = StringBuilder()
        var i = 12
        while (true) {
            if (i >= dns.size) return null
            val len = dns[i].toInt() and 0xFF
            if (len == 0) {
                i += 1
                break
            }
            if ((len and 0xC0) != 0) return null // compression pointers don't appear in queries
            if (i + 1 + len > dns.size) return null
            if (name.isNotEmpty()) name.append('.')
            name.append(String(dns, i + 1, len, Charsets.US_ASCII))
            if (name.length > 253) return null
            i += 1 + len
        }
        if (i + 4 > dns.size) return null // QTYPE + QCLASS
        return name.toString().lowercase() to (i + 4)
    }

    /** NXDOMAIN reply echoing the query's ID and question, wrapped in IPv4/UDP. */
    fun buildBlockedResponse(query: DnsQuery): ByteArray {
        val q = query.payload
        val dns = q.copyOf(query.questionEnd)
        dns[2] = (0x80 or (q[2].toInt() and 0x79)).toByte() // QR=1, keep OPCODE and RD
        dns[3] = 0x83.toByte() // RA=1, RCODE=3 (NXDOMAIN)
        dns[4] = 0
        dns[5] = 1 // QDCOUNT=1
        for (k in 6 until 12) dns[k] = 0 // AN/NS/AR counts
        return wrapResponse(query, dns)
    }

    /** Wraps a DNS reply in an IPv4/UDP packet addressed back to the querying app. */
    fun wrapResponse(query: DnsQuery, dnsPayload: ByteArray): ByteArray {
        val total = IPV4_HEADER + UDP_HEADER + dnsPayload.size
        val p = ByteArray(total)
        p[0] = 0x45 // IPv4, 20-byte header
        put16(p, 2, total)
        put16(p, 6, 0x4000) // Don't Fragment
        p[8] = 64 // TTL
        p[9] = PROTO_UDP.toByte()
        query.dstAddr.copyInto(p, 12)
        query.srcAddr.copyInto(p, 16)
        put16(p, 10, ipChecksum(p, 0, IPV4_HEADER))

        put16(p, 20, query.dstPort)
        put16(p, 22, query.srcPort)
        put16(p, 24, UDP_HEADER + dnsPayload.size)
        // UDP checksum left at 0, which IPv4 treats as "not computed".
        dnsPayload.copyInto(p, IPV4_HEADER + UDP_HEADER)
        return p
    }

    internal fun ipChecksum(b: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        while (i < offset + length) {
            sum += u16(b, i)
            i += 2
        }
        while ((sum shr 16) != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        return (sum.inv() and 0xFFFF).toInt()
    }

    private fun u16(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

    private fun put16(b: ByteArray, o: Int, v: Int) {
        b[o] = (v shr 8).toByte()
        b[o + 1] = v.toByte()
    }
}
