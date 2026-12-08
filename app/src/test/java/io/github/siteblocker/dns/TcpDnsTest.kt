package io.github.siteblocker.dns

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

/** A query for [domain]: ID 0x1234, RD, type A, optionally with an EDNS record advertising [edns] bytes. */
private fun query(domain: String, edns: Int? = null): ByteArray {
    val out = mutableListOf<Byte>()
    out += listOf(0x12, 0x34, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, if (edns != null) 1 else 0).map { it.toByte() }
    for (label in domain.split('.')) {
        out += label.length.toByte()
        out += label.toByteArray().toList()
    }
    out += listOf<Byte>(0, 0, 1, 0, 1)
    if (edns != null) out += listOf(0, 0, 41, edns shr 8, edns and 0xFF, 0, 0, 0, 0, 0, 0).map { it.toByte() }
    return out.toByteArray()
}

/** A response to [q] with [answers] A records (compressed names), [extra] additional A records, and an OPT. */
private fun response(q: ByteArray, answers: Int, extra: Int): ByteArray {
    val questionEnd = Packets.readQuestion(q)!!.second
    val out = mutableListOf<Byte>()
    out += q.copyOf(questionEnd).toList()
    out[2] = 0x81.toByte()
    out[3] = 0x80.toByte()
    fun record() = listOf(0xC0, 12, 0, 1, 0, 1, 0, 0, 0x0E, 0x10, 0, 4, 10, 0, 0, 1).map { it.toByte() }
    repeat(answers) { out += record() }
    repeat(extra) { out += record() }
    out += listOf(0, 0, 41, 0x10, 0, 0, 0, 0, 0, 0, 0).map { it.toByte() }
    val b = out.toByteArray()
    b[6] = (answers shr 8).toByte(); b[7] = answers.toByte()
    b[8] = 0; b[9] = 0
    b[10] = ((extra + 1) shr 8).toByte(); b[11] = (extra + 1).toByte()
    return b
}

class FitResponseTest {
    @Test
    fun udpLimitFollowsEdns() {
        assertEquals(512, Packets.udpLimit(query("example.com")))
        assertEquals(1232, Packets.udpLimit(query("example.com", edns = 1232)))
        assertEquals(512, Packets.udpLimit(query("example.com", edns = 100))) // never below 512
    }

    @Test
    fun smallAnswersAreUntouched() {
        val r = response(query("example.com"), answers = 2, extra = 0)
        assertArrayEquals(r, Packets.fitResponse(r, 512))
    }

    @Test
    fun additionalRecordsGoFirst() {
        val q = query("example.com")
        val r = response(q, answers = 10, extra = 40)
        assertTrue(r.size > 512)
        val fitted = Packets.fitResponse(r, 512)
        assertTrue(fitted.size <= 512)
        assertFalse(Packets.isTruncated(fitted))
        assertEquals(10, u16(fitted, 6)) // every answer kept
        assertEquals(0, u16(fitted, 8))
        assertEquals(1, u16(fitted, 10)) // just the OPT record
        assertTrue(Packets.clampTtl(fitted, 30)) // still a well-formed message
    }

    @Test
    fun tooManyAnswersMeansTruncatedSoTheClientUsesTcp() {
        val r = response(query("example.com"), answers = 60, extra = 0)
        val fitted = Packets.fitResponse(r, 512)
        assertTrue(fitted.size <= 512)
        assertTrue(Packets.isTruncated(fitted))
        assertEquals(0, u16(fitted, 6))
        assertEquals(0x1234, u16(fitted, 0))
    }
}

class Ipv6Test {
    private val app = ByteArray(16).also { it[0] = 0xFD.toByte(); it[15] = 2 }
    private val dns = ByteArray(16).also { it[0] = 0x20; it[1] = 0x01; it[15] = 0x88.toByte() }

    /** Sum over the IPv6 pseudo-header and the UDP/TCP segment; 0 when the checksum is right. */
    private fun verify(p: ByteArray): Int {
        val seg = p.copyOfRange(40, p.size)
        var sum = 0L
        val pseudo = p.copyOfRange(8, 40) + byteArrayOf(0, 0, (seg.size shr 8).toByte(), seg.size.toByte(), 0, 0, 0, p[6])
        val all = pseudo + seg + (if (seg.size % 2 == 1) byteArrayOf(0) else ByteArray(0))
        for (i in all.indices step 2) sum += u16(all, i)
        while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        return (sum.inv() and 0xFFFF).toInt()
    }

    @Test
    fun parsesAndAnswersIpv6Queries() {
        // Build the app's query by "answering" from the app's side.
        val reverse = DnsQuery(dns, app, 53, 40000, ByteArray(0), "", 0)
        val packet = Packets.wrapResponse(reverse, query("Example.com"))
        assertEquals(0, verify(packet))
        val q = Packets.parseDnsQuery(packet)
        assertNotNull(q)
        q!!
        assertEquals("example.com", q.domain)
        assertArrayEquals(app, q.srcAddr)
        val reply = Packets.buildBlockedResponse(q)
        assertEquals(6, (reply[0].toInt() shr 4) and 0xF)
        assertArrayEquals(dns, reply.copyOfRange(8, 24))
        assertArrayEquals(app, reply.copyOfRange(24, 40))
        assertEquals(0, verify(reply))
    }
}

class TcpDnsTest {
    private val app = byteArrayOf(192.toByte(), 0, 2, 2)
    private val fake = byteArrayOf(192.toByte(), 0, 2, 1)
    private val sent = mutableListOf<TcpSegment>()
    private val write: (ByteArray) -> Unit = { p ->
        assertEquals(0, Packets.tcpChecksum(p, 20, p.size - 20))
        sent += Packets.parseTcp(p)!!
    }

    private fun client(seq: Long, ack: Long, flags: Int, payload: ByteArray = ByteArray(0)) =
        Packets.buildTcp(app, fake, 40000, 53, seq, ack, flags, payload)

    @Test
    fun answersAQueryOverTcp() {
        val queries = mutableListOf<Pair<TcpDns.Conn, ByteArray>>()
        val server = TcpDns { c, m -> queries += c to m }
        val q = query("example.com")
        val framed = byteArrayOf((q.size shr 8).toByte(), q.size.toByte()) + q

        // Handshake.
        assertTrue(feed(server, client(1000, 0, Packets.TCP_SYN), 0))
        val synAck = sent.last()
        assertEquals(Packets.TCP_SYN or Packets.TCP_ACK, synAck.flags)
        assertEquals(1001L, synAck.ack)
        val serverSeq = synAck.seq + 1

        // The query, split over two segments.
        feed(server, client(1001, serverSeq, Packets.TCP_ACK, framed.copyOfRange(0, 5)), 1)
        assertTrue(queries.isEmpty())
        feed(server, client(1006, serverSeq, Packets.TCP_ACK, framed.copyOfRange(5, framed.size)), 2)
        assertEquals(1, queries.size)
        assertArrayEquals(q, queries[0].second)
        assertEquals(1001L + framed.size, sent.last().ack)

        // A large answer goes out in several segments, in sequence.
        val answer = response(q, answers = 200, extra = 0)
        sent.clear()
        server.respond(queries[0].first, answer, write)
        assertTrue(sent.size > 1)
        var expectSeq = serverSeq
        val received = java.io.ByteArrayOutputStream()
        for (s in sent) {
            assertEquals(expectSeq, s.seq)
            expectSeq += s.payload.size
            received.write(s.payload)
        }
        val bytes = received.toByteArray()
        assertEquals(answer.size, u16(bytes, 0))
        assertArrayEquals(answer, bytes.copyOfRange(2, bytes.size))

        // The client closes; the server acknowledges and closes too.
        sent.clear()
        feed(server, client(1001L + framed.size, expectSeq, Packets.TCP_FIN or Packets.TCP_ACK), 3)
        assertTrue(sent.any { it.fin })
        assertEquals(1002L + framed.size, sent.last().ack)
    }

    @Test
    fun ignoresOtherTcp() {
        val server = TcpDns { _, _ -> }
        val https = Packets.buildTcp(app, fake, 40000, 443, 1, 0, Packets.TCP_SYN)
        assertFalse(server.handle(https, https.size, 0, write))
    }

    @Test
    fun unknownConnectionWithDataIsReset() {
        val server = TcpDns { _, _ -> }
        feed(server, client(5, 9, Packets.TCP_ACK, byteArrayOf(0, 1, 2)), 0)
        assertTrue(sent.last().rst)
    }

    private fun feed(server: TcpDns, packet: ByteArray, now: Long) = server.handle(packet, packet.size, now, write)
}
