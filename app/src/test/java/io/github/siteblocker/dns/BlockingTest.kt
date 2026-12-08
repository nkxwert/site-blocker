package io.github.siteblocker.dns

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockingTest {

    @Test
    fun companionsMapBackToTheirEntry() {
        val map = Companions.expand(setOf("youtube.com"), includeCompanions = true)
        assertEquals("youtube.com", Domains.matchingRule("rr3---sn-abc.googlevideo.com", map))
        assertEquals("youtube.com", Domains.matchingRule("youtu.be", map))
        assertEquals("youtube.com", Domains.matchingRule("m.youtube.com", map))
        assertNull(Domains.matchingRule("www.google.com", map))
        assertNull(Domains.matchingRule("googleapis.com", map))
    }

    @Test
    fun companionsCanBeTurnedOff() {
        val map = Companions.expand(setOf("youtube.com"), includeCompanions = false)
        assertNull(Domains.matchingRule("youtu.be", map))
        assertEquals("youtube.com", Domains.matchingRule("www.youtube.com", map))
    }

    @Test
    fun userEntriesWinOverCompanions() {
        val map = Companions.expand(setOf("x.com", "twitter.com"), includeCompanions = true)
        assertEquals("twitter.com", Domains.matchingRule("twitter.com", map))
        assertEquals("x.com", Domains.matchingRule("api.x.com", map))
    }

    @Test
    fun recognisesSecureDnsProviders() {
        assertTrue(Bypass.isDohHost("dns.google"))
        assertTrue(Bypass.isDohHost("mozilla.cloudflare-dns.com"))
        assertTrue(Bypass.isDohHost("use-application-dns.net"))
        assertFalse(Bypass.isDohHost("google.com"))
        assertFalse(Bypass.isDohHost("cloudflare.com"))
    }

    /** IPv4/TCP SYN from 192.0.2.2:50000 to 8.8.8.8:443 with sequence number 1000. */
    private fun synPacket(flags: Int = 0x02): ByteArray {
        val p = ByteArray(40)
        p[0] = 0x45
        p[3] = 40
        p[8] = 64
        p[9] = 6
        byteArrayOf(192.toByte(), 0, 2, 2).copyInto(p, 12)
        byteArrayOf(8, 8, 8, 8).copyInto(p, 16)
        p[20] = (50000 shr 8).toByte(); p[21] = 50000.toByte()
        p[22] = 1; p[23] = 0xBB.toByte() // 443
        p[26] = (1000 shr 8).toByte(); p[27] = (1000 and 0xFF).toByte()
        p[32] = 0x50
        p[33] = flags.toByte()
        return p
    }

    @Test
    fun resetsTcpSyn() {
        val rst = Packets.buildTcpReset(synPacket())
        assertNotNull(rst)
        rst!!
        assertArrayEquals(byteArrayOf(8, 8, 8, 8), rst.copyOfRange(12, 16))
        assertArrayEquals(byteArrayOf(192.toByte(), 0, 2, 2), rst.copyOfRange(16, 20))
        assertEquals(0, Packets.ipChecksum(rst, 0, 20))
        assertEquals(443, u16(rst, 20))
        assertEquals(50000, u16(rst, 22))
        assertEquals(1001L, (u16(rst, 28).toLong() shl 16) or u16(rst, 30).toLong())
        assertEquals(0x14, rst[33].toInt() and 0xFF) // RST + ACK
        assertEquals(0, Packets.tcpChecksum(rst, 20, 20))
    }

    @Test
    fun ignoresNonSyn() {
        assertNull(Packets.buildTcpReset(synPacket(flags = 0x10))) // bare ACK
        assertNull(Packets.buildTcpReset(synPacket(flags = 0x04))) // RST
        assertNull(Packets.buildTcpReset(ByteArray(10)))
    }

    private fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
}

class TtlTest {
    private fun u32(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFF) shl 24) or ((b[o + 1].toLong() and 0xFF) shl 16) or
            ((b[o + 2].toLong() and 0xFF) shl 8) or (b[o + 3].toLong() and 0xFF)

    /** Response for www.example.com: CNAME (TTL 3600) + A (TTL 300) + OPT, using name compression. */
    private fun response(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun b(vararg v: Int) = v.forEach { out.write(it) }
        b(0x12, 0x34, 0x81, 0x80, 0, 1, 0, 2, 0, 0, 0, 1)
        b(3); out.write("www".toByteArray()); b(7); out.write("example".toByteArray()); b(3); out.write("com".toByteArray()); b(0)
        b(0, 1, 0, 1)
        // CNAME www.example.com -> example.com, TTL 3600
        b(0xC0, 12, 0, 5, 0, 1, 0, 0, 0x0E, 0x10, 0, 2, 0xC0, 16)
        // A example.com 93.184.216.34, TTL 300
        b(0xC0, 16, 0, 1, 0, 1, 0, 0, 0x01, 0x2C, 0, 4, 93, 184, 216, 34)
        // OPT, "TTL" field holds flags 0x00008000 (DO bit)
        b(0, 0, 41, 0x10, 0, 0, 0, 0x80, 0, 0, 0)
        return out.toByteArray()
    }

    // Offsets: header 0-11, question 12-32, CNAME 33 (TTL at 39), A 47 (TTL at 53), OPT 63 (flags at 68).
    @Test
    fun clampsAnswerTtlsButNotOpt() {
        val r = response()
        assertEquals(3600L, u32(r, 39))
        assertEquals(300L, u32(r, 53))
        assertTrue(Packets.clampTtl(r, 30))
        assertEquals(30L, u32(r, 39))
        assertEquals(30L, u32(r, 53))
        assertEquals(0x8000L, u32(r, 68))
    }

    @Test
    fun keepsShorterTtls() {
        val r = response()
        assertTrue(Packets.clampTtl(r, 1000))
        assertEquals(1000L, u32(r, 39))
        assertEquals(300L, u32(r, 53))
    }

    @Test
    fun rejectsTruncated() {
        val r = response()
        assertFalse(Packets.clampTtl(r, 30, length = 40))
        assertFalse(Packets.clampTtl(ByteArray(5), 30))
    }
}
