package io.github.siteblocker.dns

/** A DNS query pulled out of an IPv4 or IPv6 UDP packet read from the tun interface. */
class DnsQuery(
    /** 4 bytes for IPv4, 16 for IPv6. */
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

/** A TCP segment read from the tun interface. */
class TcpSegment(
    val srcAddr: ByteArray,
    val dstAddr: ByteArray,
    val srcPort: Int,
    val dstPort: Int,
    val seq: Long,
    val ack: Long,
    val flags: Int,
    val payload: ByteArray,
    /** Maximum segment size the sender offered in its SYN, if it did. */
    val mss: Int?,
) {
    val syn get() = (flags and Packets.TCP_SYN) != 0
    val fin get() = (flags and Packets.TCP_FIN) != 0
    val rst get() = (flags and Packets.TCP_RST) != 0
    val hasAck get() = (flags and Packets.TCP_ACK) != 0
}

/**
 * Minimal IPv4/IPv6, UDP, TCP and DNS helpers: parse what apps send to the
 * routed addresses and build the replies.
 */
object Packets {
    private const val IPV4_HEADER = 20
    private const val IPV6_HEADER = 40
    private const val UDP_HEADER = 8
    const val PROTO_UDP = 17
    const val PROTO_TCP = 6
    private const val TCP_HEADER = 20
    const val TCP_FIN = 0x01
    const val TCP_SYN = 0x02
    const val TCP_RST = 0x04
    const val TCP_PSH = 0x08
    const val TCP_ACK = 0x10
    private const val TYPE_OPT = 41
    const val DNS_PORT = 53
    /** Largest DNS message a client without EDNS accepts over UDP. */
    const val CLASSIC_UDP_LIMIT = 512

    /** An IP packet's addresses, protocol, and where its transport segment lies. */
    private class Ip(val src: ByteArray, val dst: ByteArray, val proto: Int, val start: Int, val end: Int)

    private fun parseIp(packet: ByteArray, length: Int): Ip? {
        if (length < 1) return null
        return when ((packet[0].toInt() shr 4) and 0x0F) {
            4 -> {
                if (length < IPV4_HEADER) return null
                val ihl = (packet[0].toInt() and 0x0F) * 4
                if (ihl < IPV4_HEADER || ihl > length) return null
                // Skip fragments (MF flag set or non-zero offset); DNS and SYNs never need them.
                if ((u16(packet, 6) and 0x3FFF) != 0) return null
                val end = minOf(u16(packet, 2), length)
                if (end < ihl) return null
                Ip(packet.copyOfRange(12, 16), packet.copyOfRange(16, 20), packet[9].toInt() and 0xFF, ihl, end)
            }
            6 -> {
                if (length < IPV6_HEADER) return null
                // Only UDP or TCP directly after the fixed header; extension headers aren't used here.
                val end = minOf(IPV6_HEADER + u16(packet, 4), length)
                Ip(packet.copyOfRange(8, 24), packet.copyOfRange(24, 40), packet[6].toInt() and 0xFF, IPV6_HEADER, end)
            }
            else -> null
        }
    }

    /** An IP packet from [src] to [dst] around [segment], filling in the transport checksum at [checksumAt]. */
    private fun buildIp(src: ByteArray, dst: ByteArray, proto: Int, segment: ByteArray, checksumAt: Int): ByteArray {
        put16(segment, checksumAt, 0)
        var sum = transportChecksum(src, dst, proto, segment)
        if (proto == PROTO_UDP && sum == 0) sum = 0xFFFF // 0 means "no checksum" in UDP
        put16(segment, checksumAt, sum)
        return if (src.size == 4) {
            val p = ByteArray(IPV4_HEADER + segment.size)
            p[0] = 0x45 // IPv4, 20-byte header
            put16(p, 2, p.size)
            put16(p, 6, 0x4000) // Don't Fragment
            p[8] = 64 // TTL
            p[9] = proto.toByte()
            src.copyInto(p, 12)
            dst.copyInto(p, 16)
            put16(p, 10, ipChecksum(p, 0, IPV4_HEADER))
            segment.copyInto(p, IPV4_HEADER)
            p
        } else {
            val p = ByteArray(IPV6_HEADER + segment.size)
            p[0] = 0x60
            put16(p, 4, segment.size)
            p[6] = proto.toByte()
            p[7] = 64 // hop limit
            src.copyInto(p, 8)
            dst.copyInto(p, 24)
            segment.copyInto(p, IPV6_HEADER)
            p
        }
    }

    /** UDP/TCP checksum over the IPv4 or IPv6 pseudo-header and [segment]. */
    private fun transportChecksum(src: ByteArray, dst: ByteArray, proto: Int, segment: ByteArray): Int {
        var sum = 0L
        fun add(b: ByteArray, from: Int, to: Int) {
            var i = from
            while (i + 1 < to) {
                sum += u16(b, i)
                i += 2
            }
            if (i < to) sum += (b[i].toInt() and 0xFF) shl 8
        }
        add(src, 0, src.size)
        add(dst, 0, dst.size)
        sum += proto
        sum += segment.size
        add(segment, 0, segment.size)
        while ((sum shr 16) != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        return (sum.inv() and 0xFFFF).toInt()
    }

    fun parseDnsQuery(packet: ByteArray, length: Int = packet.size): DnsQuery? {
        val ip = parseIp(packet, length) ?: return null
        if (ip.proto != PROTO_UDP || ip.end - ip.start < UDP_HEADER) return null
        val srcPort = u16(packet, ip.start)
        val dstPort = u16(packet, ip.start + 2)
        if (dstPort != DNS_PORT) return null
        val udpEnd = minOf(ip.end, ip.start + u16(packet, ip.start + 4))
        if (udpEnd < ip.start + UDP_HEADER) return null

        val payload = packet.copyOfRange(ip.start + UDP_HEADER, udpEnd)
        val (domain, questionEnd) = readQuestion(payload) ?: return null
        return DnsQuery(ip.src, ip.dst, srcPort, dstPort, payload, domain, questionEnd)
    }

    fun parseTcp(packet: ByteArray, length: Int = packet.size): TcpSegment? {
        val ip = parseIp(packet, length) ?: return null
        if (ip.proto != PROTO_TCP || ip.end - ip.start < TCP_HEADER) return null
        val t = ip.start
        val dataOffset = ((packet[t + 12].toInt() shr 4) and 0x0F) * 4
        if (dataOffset < TCP_HEADER || t + dataOffset > ip.end) return null
        val flags = packet[t + 13].toInt() and 0xFF
        var mss: Int? = null
        if ((flags and TCP_SYN) != 0) {
            var o = t + TCP_HEADER
            while (o < t + dataOffset) {
                when (val kind = packet[o].toInt() and 0xFF) {
                    0 -> break
                    1 -> o++
                    else -> {
                        if (o + 1 >= t + dataOffset) break
                        val len = packet[o + 1].toInt() and 0xFF
                        if (len < 2 || o + len > t + dataOffset) break
                        if (kind == 2 && len == 4) mss = u16(packet, o + 2)
                        o += len
                    }
                }
            }
        }
        return TcpSegment(
            srcAddr = ip.src,
            dstAddr = ip.dst,
            srcPort = u16(packet, t),
            dstPort = u16(packet, t + 2),
            seq = u32(packet, t + 4),
            ack = u32(packet, t + 8),
            flags = flags,
            payload = packet.copyOfRange(t + dataOffset, ip.end),
            mss = mss,
        )
    }

    /** A TCP segment from [src]:[srcPort] to [dst]:[dstPort], wrapped in IP. */
    fun buildTcp(
        src: ByteArray,
        dst: ByteArray,
        srcPort: Int,
        dstPort: Int,
        seq: Long,
        ack: Long,
        flags: Int,
        payload: ByteArray = ByteArray(0),
    ): ByteArray {
        val s = ByteArray(TCP_HEADER + payload.size)
        put16(s, 0, srcPort)
        put16(s, 2, dstPort)
        put32(s, 4, seq and 0xFFFFFFFFL)
        put32(s, 8, ack and 0xFFFFFFFFL)
        s[12] = (5 shl 4).toByte() // 20-byte header
        s[13] = flags.toByte()
        put16(s, 14, 65535) // window
        payload.copyInto(s, TCP_HEADER)
        return buildIp(src, dst, PROTO_TCP, s, 16)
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

    /** NXDOMAIN reply (DNS message only) echoing the query's ID and question. */
    fun blockedDns(query: ByteArray, questionEnd: Int): ByteArray = replyWithCode(query, questionEnd, 3)

    /** SERVFAIL reply (DNS message only), for when no resolver answered. */
    fun failedDns(query: ByteArray, questionEnd: Int): ByteArray = replyWithCode(query, questionEnd, 2)

    private fun replyWithCode(q: ByteArray, questionEnd: Int, rcode: Int): ByteArray {
        val dns = q.copyOf(questionEnd)
        dns[2] = (0x80 or (q[2].toInt() and 0x79)).toByte() // QR=1, keep OPCODE and RD
        dns[3] = (0x80 or rcode).toByte() // RA=1
        dns[4] = 0
        dns[5] = 1 // QDCOUNT=1
        for (k in 6 until 12) dns[k] = 0 // AN/NS/AR counts
        return dns
    }

    /** NXDOMAIN reply echoing the query's ID and question, wrapped in IP/UDP. */
    fun buildBlockedResponse(query: DnsQuery): ByteArray =
        wrapResponse(query, blockedDns(query.payload, query.questionEnd))

    /** Wraps a DNS reply in an IP/UDP packet addressed back to the querying app. */
    fun wrapResponse(query: DnsQuery, dnsPayload: ByteArray): ByteArray {
        val udp = ByteArray(UDP_HEADER + dnsPayload.size)
        put16(udp, 0, query.dstPort)
        put16(udp, 2, query.srcPort)
        put16(udp, 4, udp.size)
        dnsPayload.copyInto(udp, UDP_HEADER)
        return buildIp(query.dstAddr, query.srcAddr, PROTO_UDP, udp, 6)
    }

    /**
     * True if [response] answers [query]: same ID and the same question (names
     * compared without case). A forged or stray reply has to match both.
     */
    fun answers(query: ByteArray, response: ByteArray, length: Int = response.size): Boolean {
        if (query.size < 12 || length < 12) return false
        if (query[0] != response[0] || query[1] != response[1]) return false
        if ((response[2].toInt() and 0x80) == 0) return false // not a response
        if (u16(query, 4) != u16(response, 4)) return false
        val questionEnd = readQuestion(query)?.second ?: return false
        if (length < questionEnd) return false
        for (i in 12 until questionEnd) {
            val a = query[i].toInt() and 0xFF
            val b = response[i].toInt() and 0xFF
            if (a != b && lower(a) != lower(b)) return false
        }
        return true
    }

    private fun lower(c: Int) = if (c in 'A'.code..'Z'.code) c + 32 else c

    /** True if the DNS message has the TC (truncated) flag set. */
    fun isTruncated(dns: ByteArray, length: Int = dns.size): Boolean =
        length >= 12 && (dns[2].toInt() and 0x02) != 0

    /**
     * The largest UDP reply the client that sent [query] accepts: the size it
     * advertised with EDNS, or 512 bytes without it.
     */
    fun udpLimit(query: ByteArray): Int {
        if (query.size < 12) return CLASSIC_UDP_LIMIT
        var i = 12
        repeat(u16(query, 4)) {
            i = skipName(query, i, query.size) ?: return CLASSIC_UDP_LIMIT
            i += 4
        }
        repeat(u16(query, 6) + u16(query, 8) + u16(query, 10)) {
            val nameEnd = skipName(query, i, query.size) ?: return CLASSIC_UDP_LIMIT
            if (nameEnd + 10 > query.size) return CLASSIC_UDP_LIMIT
            if (u16(query, nameEnd) == TYPE_OPT) return u16(query, nameEnd + 2).coerceIn(CLASSIC_UDP_LIMIT, 65_535)
            i = nameEnd + 10 + u16(query, nameEnd + 8)
        }
        return CLASSIC_UDP_LIMIT
    }

    /**
     * Makes the DNS reply [dns] fit in [limit] bytes for a UDP client. Authority and
     * additional records (hints the client can do without) go first; if the answers
     * alone still don't fit, the reply is cut to the question with TC set, and the
     * client asks again over TCP, which [TcpDns] answers in full.
     */
    fun fitResponse(dns: ByteArray, limit: Int): ByteArray {
        if (dns.size <= limit || dns.size < 12) return dns
        var questionEnd = 12
        repeat(u16(dns, 4)) {
            questionEnd = (skipName(dns, questionEnd, dns.size) ?: return dns) + 4
        }
        if (questionEnd > dns.size) return dns
        // Where the answers end (null if they can't be parsed), and the EDNS record if any.
        var answersEnd: Int? = questionEnd
        for (k in 0 until u16(dns, 6)) {
            answersEnd = skipRecord(dns, answersEnd ?: break)
        }
        var opt: ByteArray? = null
        var j = answersEnd
        if (j != null) {
            for (k in 0 until u16(dns, 8) + u16(dns, 10)) {
                val nameEnd = skipName(dns, j!!, dns.size) ?: break
                val end = skipRecord(dns, j) ?: break
                if (u16(dns, nameEnd) == TYPE_OPT) opt = dns.copyOfRange(j, end)
                j = end
            }
        }
        val optBytes = opt ?: ByteArray(0)
        val arCount = if (opt != null) 1 else 0
        if (answersEnd != null && answersEnd + optBytes.size <= limit) {
            val out = dns.copyOf(answersEnd) + optBytes
            put16(out, 8, 0)
            put16(out, 10, arCount)
            return out
        }
        // The answers themselves are too big: say so, and the client retries over TCP.
        val out = dns.copyOf(questionEnd) + optBytes
        out[2] = (out[2].toInt() or 0x02).toByte() // TC
        put16(out, 6, 0)
        put16(out, 8, 0)
        put16(out, 10, arCount)
        return out
    }

    /** Offset just past the resource record at [start], or null if it runs off the end. */
    private fun skipRecord(b: ByteArray, start: Int): Int? {
        val nameEnd = skipName(b, start, b.size) ?: return null
        if (nameEnd + 10 > b.size) return null
        val end = nameEnd + 10 + u16(b, nameEnd + 8)
        return if (end <= b.size) end else null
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
        val seg = parseTcp(packet, length) ?: return null
        if (seg.rst || !seg.syn) return null
        // A SYN uses one sequence number, plus any data sent with it.
        val ack = seg.seq + 1 + seg.payload.size
        return buildTcp(seg.dstAddr, seg.srcAddr, seg.dstPort, seg.srcPort, 0, ack, TCP_RST or TCP_ACK)
    }

    /** TCP checksum over the IPv4 pseudo-header and the segment at [offset] of IPv4 packet [p]. */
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

    internal fun u16(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

    private fun u32(b: ByteArray, o: Int): Long =
        (u16(b, o).toLong() shl 16) or u16(b, o + 2).toLong()

    private fun put32(b: ByteArray, o: Int, v: Long) {
        put16(b, o, (v shr 16).toInt() and 0xFFFF)
        put16(b, o + 2, v.toInt() and 0xFFFF)
    }

    internal fun put16(b: ByteArray, o: Int, v: Int) {
        b[o] = (v shr 8).toByte()
        b[o + 1] = v.toByte()
    }
}
