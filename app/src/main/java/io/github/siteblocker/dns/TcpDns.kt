package io.github.siteblocker.dns

import java.io.ByteArrayOutputStream
import kotlin.random.Random

/**
 * Answers DNS over TCP (RFC 7766) on the routed addresses, with just enough TCP to
 * do it: handshake, in-order data, replies, and close.
 *
 * A client switches to TCP when a UDP answer comes back truncated. Refusing it
 * would make every name with a large answer fail to resolve, so the queries are
 * taken here and answered by the same filter as UDP ones. The tun is local, so
 * nothing is lost or reordered on the way and no retransmission is needed.
 *
 * [onQuery] gets each complete DNS message; answer it with [respond].
 */
class TcpDns(private val onQuery: (Conn, ByteArray) -> Unit) {

    /** One client connection. */
    class Conn internal constructor(
        internal val key: String,
        internal val client: ByteArray,
        internal val server: ByteArray,
        internal val clientPort: Int,
        internal val serverPort: Int,
    ) {
        internal var clientNext = 0L // next sequence number expected from the client
        internal var ourNext = 0L // next sequence number we send
        internal var mss = DEFAULT_MSS
        internal val buffer = ByteArrayOutputStream()
        internal var lastActive = 0L
        internal var pending = 0 // queries not answered yet
        internal var finReceived = false
    }

    companion object {
        private const val DEFAULT_MSS = 536
        private const val MAX_MSS = 1360
        private const val MAX_CONNECTIONS = 64
        private const val IDLE_MS = 30_000L
        private const val MAX_MESSAGE = 65_535
        private const val MASK = 0xFFFFFFFFL
    }

    private val conns = LinkedHashMap<String, Conn>()

    /** Handles [packet] if it is TCP to port 53; false if it's something else. */
    @Synchronized
    fun handle(packet: ByteArray, length: Int, now: Long, write: (ByteArray) -> Unit): Boolean {
        val seg = Packets.parseTcp(packet, length) ?: return false
        if (seg.dstPort != Packets.DNS_PORT) return false
        prune(now)
        val key = key(seg)
        if (seg.rst) {
            conns.remove(key)
            return true
        }
        if (seg.syn && !seg.hasAck) {
            accept(seg, key, now, write)
            return true
        }
        val c = conns[key]
        if (c == null) {
            // Not a connection we know (it was pruned or already closed). A bare ACK
            // is the tail of a close; anything else gets a reset so the client gives up.
            if (seg.payload.isNotEmpty() || seg.fin) {
                val next = seg.seq + seg.payload.size + (if (seg.fin) 1 else 0)
                write(Packets.buildTcp(seg.dstAddr, seg.srcAddr, seg.dstPort, seg.srcPort, seg.ack, next, Packets.TCP_RST or Packets.TCP_ACK))
            }
            return true
        }
        c.lastActive = now

        if (seg.payload.isNotEmpty()) {
            if (seg.seq == c.clientNext) {
                c.buffer.write(seg.payload)
                c.clientNext = (c.clientNext + seg.payload.size) and MASK
            }
            // In order or not, acknowledge what we have so far.
            sendAck(c, write)
            if (c.buffer.size() > MAX_MESSAGE + 2) {
                reset(c, write)
                return true
            }
            takeMessages(c)
        }
        if (seg.fin && ((seg.seq + seg.payload.size) and MASK) == c.clientNext) {
            c.clientNext = (c.clientNext + 1) and MASK
            c.finReceived = true
            sendAck(c, write)
            if (c.pending == 0) close(c, write)
        }
        return true
    }

    /** Sends [dns] as the answer to one of [c]'s queries. */
    @Synchronized
    fun respond(c: Conn, dns: ByteArray, write: (ByteArray) -> Unit) {
        if (conns[c.key] !== c) return // closed or reset meanwhile
        c.pending = maxOf(0, c.pending - 1)
        val data = ByteArray(2 + dns.size)
        Packets.put16(data, 0, dns.size)
        dns.copyInto(data, 2)
        var off = 0
        while (off < data.size) {
            val n = minOf(c.mss, data.size - off)
            write(
                Packets.buildTcp(
                    c.server, c.client, c.serverPort, c.clientPort, c.ourNext, c.clientNext,
                    Packets.TCP_ACK or Packets.TCP_PSH, data.copyOfRange(off, off + n),
                ),
            )
            c.ourNext = (c.ourNext + n) and MASK
            off += n
        }
        if (c.finReceived && c.pending == 0) close(c, write)
    }

    /** Gives up on one of [c]'s queries without answering it. */
    @Synchronized
    fun skip(c: TcpDns.Conn, write: (ByteArray) -> Unit) {
        if (conns[c.key] !== c) return
        c.pending = maxOf(0, c.pending - 1)
        if (c.finReceived && c.pending == 0) close(c, write)
    }

    private fun accept(seg: TcpSegment, key: String, now: Long, write: (ByteArray) -> Unit) {
        if (conns.size >= MAX_CONNECTIONS) conns.remove(conns.keys.first())
        val c = Conn(key, seg.srcAddr, seg.dstAddr, seg.srcPort, seg.dstPort)
        val isn = Random.nextLong(0, 1L shl 32)
        c.clientNext = (seg.seq + 1) and MASK
        c.ourNext = (isn + 1) and MASK
        c.mss = (seg.mss ?: DEFAULT_MSS).coerceIn(DEFAULT_MSS, MAX_MSS)
        c.lastActive = now
        conns[key] = c
        write(Packets.buildTcp(c.server, c.client, c.serverPort, c.clientPort, isn, c.clientNext, Packets.TCP_SYN or Packets.TCP_ACK))
    }

    /** Hands every complete length-prefixed message in the buffer to [onQuery]. */
    private fun takeMessages(c: Conn) {
        var bytes = c.buffer.toByteArray()
        while (bytes.size >= 2) {
            val len = Packets.u16(bytes, 0)
            if (bytes.size < 2 + len) break
            val message = bytes.copyOfRange(2, 2 + len)
            bytes = bytes.copyOfRange(2 + len, bytes.size)
            c.pending++
            onQuery(c, message)
        }
        c.buffer.reset()
        c.buffer.write(bytes)
    }

    private fun sendAck(c: Conn, write: (ByteArray) -> Unit) =
        write(Packets.buildTcp(c.server, c.client, c.serverPort, c.clientPort, c.ourNext, c.clientNext, Packets.TCP_ACK))

    private fun close(c: Conn, write: (ByteArray) -> Unit) {
        write(Packets.buildTcp(c.server, c.client, c.serverPort, c.clientPort, c.ourNext, c.clientNext, Packets.TCP_FIN or Packets.TCP_ACK))
        conns.remove(c.key)
    }

    private fun reset(c: Conn, write: (ByteArray) -> Unit) {
        write(Packets.buildTcp(c.server, c.client, c.serverPort, c.clientPort, c.ourNext, c.clientNext, Packets.TCP_RST or Packets.TCP_ACK))
        conns.remove(c.key)
    }

    private fun prune(now: Long) {
        conns.values.removeAll { now - it.lastActive > IDLE_MS }
    }

    private fun key(seg: TcpSegment): String =
        seg.srcAddr.joinToString(".") + ":" + seg.srcPort + ">" + seg.dstAddr.joinToString(".") + ":" + seg.dstPort
}
