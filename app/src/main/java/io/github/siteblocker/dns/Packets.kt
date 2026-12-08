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
 * Minimal IPv4/UDP/TCP/DNS packet helpers. Only what the blocker needs:
 * parse an outgoing DNS query and build the matching reply packet, and
 * refuse TCP connections to addresses routed into the VPN.
 */
object Packets {
    private const val IPV4_HEADER = 20
    private const val UDP_HEADER = 8
    private const val PROTO_UDP = 17
    private const val PROTO_TCP = 6
    private const val TCP_HEADER = 20
    private const val TCP_SYN = 0x02
    private const val TCP_RST = 0x04
    private const val TCP_ACK = 0x10
    private const val TYPE_OPT = 41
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

    /**
     * Lowers every record's TTL in the DNS message [dns] to at most [maxTtl] seconds,
     * in place, so caches drop the answer soon. Used for sites opened for a limited
     * time, so they close again promptly. Returns false if the message is malformed;
     * it may then be partly rewritten, which is still a valid message.
     */
    fun clampTtl(dns: ByteArray, maxTtl: Int, length: Int = dns.size): Boolean {
        if (length < 12) return false
        var i = 12
        repeat(u16(dns, 4)) {
            i = skipName(dns, i, length) ?: return false
            i += 4
        }
        val records = u16(dns, 6) + u16(dns, 8) + u16(dns, 10)
        repeat(records) {
            i = skipName(dns, i, length) ?: return false
            if (i + 10 > length) return false
            // The OPT pseudo-record (type 41) uses the TTL field for flags; leave it.
            if (u16(dns, i) != TYPE_OPT && u32(dns, i + 4) > maxTtl) put32(dns, i + 4, maxTtl.toLong())
            i += 10 + u16(dns, i + 8)
            if (i > length) return false
        }
        return true
    }

    /** Offset just past the (possibly compressed) name at [start], or null if it runs off the end. */
    private fun skipName(b: ByteArray, start: Int, length: Int): Int? {
        var i = start
        while (i < length) {
            val len = b[i].toInt() and 0xFF
            when {
                len == 0 -> return i + 1
                (len and 0xC0) == 0xC0 -> return if (i + 2 <= length) i + 2 else null
                (len and 0xC0) != 0 -> return null
                else -> i += 1 + len
            }
        }
        return null
    }

    /**
     * For a TCP SYN in [packet], a RST+ACK sent back from the destination, so the app's
     * connect() fails at once instead of timing out. Null for anything else.
     */
    fun buildTcpReset(packet: ByteArray, length: Int = packet.size): ByteArray? {
        if (length < IPV4_HEADER + TCP_HEADER) return null
        if (((packet[0].toInt() shr 4) and 0x0F) != 4) return null
        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < IPV4_HEADER || length < ihl + TCP_HEADER) return null
        if ((packet[9].toInt() and 0xFF) != PROTO_TCP) return null
        if ((u16(packet, 6) and 0x3FFF) != 0) return null

        val flags = packet[ihl + 13].toInt() and 0xFF
        if ((flags and TCP_RST) != 0 || (flags and TCP_SYN) == 0) return null
        val totalLength = minOf(u16(packet, 2), length)
        val dataOffset = ((packet[ihl + 12].toInt() shr 4) and 0x0F) * 4
        val payloadLength = maxOf(0, totalLength - ihl - dataOffset)
        // A SYN uses one sequence number, plus any data sent with it.
        val ack = (u32(packet, ihl + 4) + 1 + payloadLength) and 0xFFFFFFFFL

        val p = ByteArray(IPV4_HEADER + TCP_HEADER)
        p[0] = 0x45
        put16(p, 2, p.size)
        put16(p, 6, 0x4000)
        p[8] = 64
        p[9] = PROTO_TCP.toByte()
        packet.copyInto(p, 12, 16, 20) // source = where the app was connecting
        packet.copyInto(p, 16, 12, 16) // destination = the app
        put16(p, 10, ipChecksum(p, 0, IPV4_HEADER))

        val t = IPV4_HEADER
        put16(p, t, u16(packet, ihl + 2))
        put16(p, t + 2, u16(packet, ihl))
        // Sequence number 0 (bytes t+4..t+7 stay zero).
        put32(p, t + 8, ack)
        p[t + 12] = (5 shl 4).toByte() // 20-byte header
        p[t + 13] = (TCP_RST or TCP_ACK).toByte()
        put16(p, t + 16, tcpChecksum(p, t, TCP_HEADER))
        return p
    }

    /** TCP checksum over the IPv4 pseudo-header and the segment at [offset]. */
    internal fun tcpChecksum(p: ByteArray, offset: Int, length: Int): Int {
        val buf = ByteArray(12 + length + (length and 1))
        p.copyInto(buf, 0, 12, 20) // source and destination address
        buf[9] = PROTO_TCP.toByte()
        put16(buf, 10, length)
        p.copyInto(buf, 12, offset, offset + length)
        return ipChecksum(buf, 0, buf.size)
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

    private fun u32(b: ByteArray, o: Int): Long =
        (u16(b, o).toLong() shl 16) or u16(b, o + 2).toLong()

    private fun put32(b: ByteArray, o: Int, v: Long) {
        put16(b, o, (v shr 16).toInt() and 0xFFFF)
        put16(b, o + 2, v.toInt() and 0xFFFF)
    }

    private fun put16(b: ByteArray, o: Int, v: Int) {
        b[o] = (v shr 8).toByte()
        b[o + 1] = v.toByte()
    }
}
