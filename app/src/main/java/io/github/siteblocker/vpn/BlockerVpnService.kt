package io.github.siteblocker.vpn

import android.content.Intent
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import io.github.siteblocker.BlockEvents
import io.github.siteblocker.BlocklistStore
import io.github.siteblocker.Limits
import io.github.siteblocker.R
import io.github.siteblocker.dns.Bypass
import io.github.siteblocker.dns.DnsQuery
import io.github.siteblocker.dns.Packets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Local DNS filter built on VpnService.
 *
 * The VPN routes only a fake DNS server address (192.0.2.1, from the TEST-NET-1
 * documentation range) into the tun interface, so normal traffic never passes
 * through this app. Every DNS query is read from the tun, blocked domains get an
 * NXDOMAIN reply, and the rest are forwarded to a real resolver over a socket
 * that is protect()-ed so it bypasses the VPN.
 *
 * With bypass protection on, well-known public resolver addresses are routed in
 * too, so apps that hard-code 8.8.8.8 are filtered and DoH/DoT to them is refused.
 */
class BlockerVpnService : VpnService() {

    companion object {
        const val ACTION_START = "io.github.siteblocker.action.START"
        const val ACTION_STOP = "io.github.siteblocker.action.STOP"
        /** Ends an open time-limit session early; the site is named by [EXTRA_RULE]. */
        const val ACTION_LOCK = "io.github.siteblocker.action.LOCK"
        const val EXTRA_RULE = "rule"

        private const val TAG = "BlockerVpn"
        private const val VPN_ADDRESS = "192.0.2.2"
        private const val DNS_ADDRESS = "192.0.2.1"
        private const val VPN_ADDRESS_V6 = "fd00:5b10:c4e2::2" // unique local address
        private const val UPSTREAM_TIMEOUT_MS = 4000
        private val UPSTREAMS: List<InetAddress> =
            listOf("1.1.1.1", "8.8.8.8").map { InetAddress.getByName(it) }

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()
    }

    private val executor: ExecutorService = Executors.newFixedThreadPool(8)
    private var session: Session? = null
    private val notifier by lazy { BlockNotifier(this) }
    private val sessions by lazy { SessionNotifier(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val expire = Runnable {
        // A session ran out: rebuilding the VPN charges it and flushes the DNS cache.
        if (session != null) startSession()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            BlocklistStore.wantOn = false
            stopSession()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_LOCK) {
            intent.getStringExtra(EXTRA_RULE)?.let { Limits.lock(it) }
            if (session == null) {
                refreshSessions()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        // ACTION_START, or a start by the system for "Always-on VPN".
        // Calling it while running rebuilds the interface, which also gives the
        // OS a fresh DNS cache so list changes apply right away.
        startSession()
        return START_STICKY
    }

    override fun onRevoke() {
        // Another VPN took over, or the user disconnected from system settings.
        BlocklistStore.wantOn = false
        stopSession()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopSession()
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun startSession() {
        val iface = try {
            val builder = Builder()
                .setSession(getString(R.string.app_name))
                .addAddress(VPN_ADDRESS, 32)
                .addDnsServer(DNS_ADDRESS)
                .addRoute(DNS_ADDRESS, 32)
                .setBlocking(false)
            if (BlocklistStore.blockBypass.value) {
                // Catch apps that talk to public resolvers directly; see Bypass.
                Bypass.DNS_IPV4.forEach { builder.addRoute(it, 32) }
                builder.addAddress(VPN_ADDRESS_V6, 128)
                Bypass.DNS_IPV6.forEach { builder.addRoute(it, 128) }
            }
            builder.establish()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to establish VPN", e)
            null
        }
        if (iface == null) {
            // Not prepared (permission missing) or establish failed.
            stopSession()
            stopSelf()
            return
        }
        val previous = session
        session = Session(iface).also { it.start() }
        previous?.stop()
        BlocklistStore.wantOn = true
        _running.value = true
        refreshSessions()
    }

    private fun stopSession() {
        session?.stop()
        session = null
        _running.value = false
        handler.removeCallbacks(expire)
        sessions.clear()
    }

    /** Charges finished time-limit sessions, updates their notifications, and wakes at the next end. */
    private fun refreshSessions() {
        Limits.settle()
        val open = Limits.openSessions()
        sessions.sync(open)
        handler.removeCallbacks(expire)
        open.values.minOrNull()?.let { end ->
            handler.postDelayed(expire, maxOf(0, end - System.currentTimeMillis()) + 500)
        }
    }

    /** One tun interface and the thread that reads from it. */
    private inner class Session(private val iface: ParcelFileDescriptor) {
        @Volatile
        private var active = true
        private val output = FileOutputStream(iface.fileDescriptor)
        private val thread = Thread({ loop() }, "dns-tun")

        fun start() = thread.start()

        fun stop() {
            active = false
            try {
                thread.join(1500)
            } catch (_: InterruptedException) {
            }
            try {
                iface.close()
            } catch (_: IOException) {
            }
        }

        private fun loop() {
            val fd = iface.fileDescriptor
            val input = FileInputStream(fd)
            val buffer = ByteArray(Short.MAX_VALUE.toInt())
            val pollFd = StructPollfd().apply {
                this.fd = fd
                events = OsConstants.POLLIN.toShort()
            }
            val errorMask = OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL

            while (active) {
                try {
                    pollFd.revents = 0
                    // Short timeout so stop() is noticed quickly.
                    if (Os.poll(arrayOf(pollFd), 500) <= 0) continue
                    val revents = pollFd.revents.toInt()
                    if ((revents and errorMask) != 0) break
                    if ((revents and OsConstants.POLLIN) == 0) continue
                    val length = input.read(buffer)
                    if (length > 0) handlePacket(buffer, length)
                } catch (e: ErrnoException) {
                    if (e.errno == OsConstants.EINTR || e.errno == OsConstants.EAGAIN) continue
                    Log.w(TAG, "tun poll failed", e)
                    break
                } catch (e: IOException) {
                    if (!active) break
                    Log.w(TAG, "tun read failed", e)
                }
            }
        }

        private fun handlePacket(buffer: ByteArray, length: Int) {
            val query = Packets.parseDnsQuery(buffer, length)
            if (query == null) {
                // Not a UDP DNS query: a connection to a routed public resolver (DoH,
                // DNS over TLS) or a Private DNS probe. Refuse TCP at once so the app
                // falls back to plain DNS without waiting for a timeout; drop the rest.
                Packets.buildTcpReset(buffer, length)?.let(::write)
                return
            }
            if (BlocklistStore.blockBypass.value && Bypass.isDohHost(query.domain)) {
                write(Packets.buildBlockedResponse(query))
                return
            }
            val rule = BlocklistStore.matchingRule(query.domain)?.takeUnless { Limits.isOpen(it) }
            if (rule != null) {
                Log.d(TAG, "blocked ${query.domain}")
                write(Packets.buildBlockedResponse(query))
                val attempt = BlockEvents.record(rule)
                if (attempt != null && BlocklistStore.notifyOnBlock.value) {
                    notifier.notifyBlocked(attempt)
                }
            } else {
                try {
                    executor.execute { forward(query) }
                } catch (_: RejectedExecutionException) {
                }
            }
        }

        private fun forward(query: DnsQuery) {
            val response = ByteArray(4096)
            for (server in UPSTREAMS) {
                if (!active) return
                try {
                    DatagramSocket().use { socket ->
                        protect(socket) // keep this socket outside the VPN
                        socket.soTimeout = UPSTREAM_TIMEOUT_MS
                        socket.send(DatagramPacket(query.payload, query.payload.size, server, 53))
                        val reply = DatagramPacket(response, response.size)
                        socket.receive(reply)
                        write(Packets.wrapResponse(query, response.copyOf(reply.length)))
                    }
                    return
                } catch (e: IOException) {
                    Log.d(TAG, "upstream $server failed for ${query.domain}: ${e.message}")
                }
            }
        }

        private fun write(packet: ByteArray) {
            if (!active) return
            synchronized(output) {
                try {
                    output.write(packet)
                } catch (e: IOException) {
                    Log.d(TAG, "tun write failed: ${e.message}")
                }
            }
        }
    }
}
