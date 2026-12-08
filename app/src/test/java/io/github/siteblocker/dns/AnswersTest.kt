package io.github.siteblocker.dns

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswersTest {
    private fun query(name: String, id: Int = 0x1234): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(id shr 8); out.write(id and 0xFF)
        out.write(0x01); out.write(0x00) // RD
        out.write(0); out.write(1); repeat(6) { out.write(0) }
        for (label in name.split('.')) { out.write(label.length); out.write(label.toByteArray()) }
        out.write(0); out.write(0); out.write(1); out.write(0); out.write(1)
        return out.toByteArray()
    }

    private fun response(q: ByteArray) = q.copyOf().also { it[2] = (it[2].toInt() or 0x80).toByte() }

    @Test fun matchingReplyIsAccepted() {
        val q = query("example.com")
        assertTrue(Packets.answers(q, response(q)))
    }

    @Test fun caseDifferencesAreAccepted() {
        assertTrue(Packets.answers(query("example.com"), response(query("ExAmple.COM"))))
    }

    @Test fun otherNameIsRejected() {
        assertFalse(Packets.answers(query("example.com"), response(query("example.org"))))
    }

    @Test fun otherIdIsRejected() {
        assertFalse(Packets.answers(query("example.com"), response(query("example.com", 0x9999))))
    }

    @Test fun queryEchoIsRejected() {
        val q = query("example.com")
        assertFalse(Packets.answers(q, q.copyOf()))
    }

    @Test fun shortReplyIsRejected() {
        val q = query("example.com")
        assertFalse(Packets.answers(q, response(q).copyOf(14)))
    }
}
