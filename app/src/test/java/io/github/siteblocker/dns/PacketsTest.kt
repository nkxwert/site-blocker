package io.github.siteblocker.dns

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PacketsTest {

    /** Builds an IPv4/UDP DNS query packet the way an app's resolver would send it. */
    private fun queryPacket(domain: String, dstPort: Int = 53, withEdns: Boolean = false): ByteArray {
        val dns = mutableListOf<Byte>()
        dns += listOf(0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, if (withEdns) 0x01 else 0x00)
            .map { it.toByte() }
        for (label in domain.split('.')) {
            dns += label.length.toByte()
            dns += label.toByteArray().toList()
        }
        dns += listOf<Byte>(0, 0, 1, 0, 1) // root, QTYPE=A, QCLASS=IN
        if (withEdns) dns += listOf(0, 0, 41, 0x10, 0, 0, 0, 0, 0, 0, 0).map { it.toByte() }
        val payload = dns.toByteArray()

        val src = byteArrayOf(192.toByte(), 0, 2, 2)
        val dst = byteArrayOf(192.toByte(), 0, 2, 1)
        val fake = DnsQuery(dst, src, 53, 40000, ByteArray(0), "", 0)
        // wrapResponse swaps addresses/ports, so feed it the reverse to get a query.
        val p = Packets.wrapResponse(fake, payload)
        p[22] = (dstPort shr 8).toByte()
        p[23] = dstPort.toByte()
        return p
    }

    @Test
    fun parsesQuery() {
        val q = Packets.parseDnsQuery(queryPacket("WWW.Example.com"))
        assertNotNull(q)
        q!!
        assertEquals("www.example.com", q.domain)
        assertEquals(40000, q.srcPort)
        assertEquals(53, q.dstPort)
        assertArrayEquals(byteArrayOf(192.toByte(), 0, 2, 2), q.srcAddr)
    }

    @Test
    fun ignoresNonDnsPort() {
        assertNull(Packets.parseDnsQuery(queryPacket("example.com", dstPort = 853)))
    }

    @Test
    fun ignoresGarbage() {
        assertNull(Packets.parseDnsQuery(ByteArray(10)))
        assertNull(Packets.parseDnsQuery(ByteArray(60)))
    }

    @Test
    fun blockedResponseIsValidNxdomain() {
        val q = Packets.parseDnsQuery(queryPacket("ads.example.com", withEdns = true))!!
        val reply = Packets.buildBlockedResponse(q)

        // IP header: swapped addresses, valid checksum.
        assertArrayEquals(q.dstAddr, reply.copyOfRange(12, 16))
        assertArrayEquals(q.srcAddr, reply.copyOfRange(16, 20))
        assertEquals(0, Packets.ipChecksum(reply, 0, 20))
        assertEquals(reply.size, u16(reply, 2))

        // UDP: swapped ports, correct length.
        assertEquals(53, u16(reply, 20))
        assertEquals(40000, u16(reply, 22))
        assertEquals(reply.size - 20, u16(reply, 24))

        // DNS: same ID, QR=1 RD=1, RA=1 NXDOMAIN, 1 question, EDNS record dropped.
        val dns = reply.copyOfRange(28, reply.size)
        assertEquals(0x1234, u16(dns, 0))
        assertEquals(0x81, dns[2].toInt() and 0xFF)
        assertEquals(0x83, dns[3].toInt() and 0xFF)
        assertEquals(1, u16(dns, 4))
        assertEquals(0, u16(dns, 6) + u16(dns, 8) + u16(dns, 10))
        assertEquals(q.questionEnd, dns.size)
    }

    private fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
}
