package io.github.siteblocker.vpn

import android.content.Intent
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import io.github.siteblocker.BlockEvents
import io.github.siteblocker.BlocklistStore
import io.github.siteblocker.History
import io.github.siteblocker.Limits
import io.github.siteblocker.R
import io.github.siteblocker.dns.Bypass
import io.github.siteblocker.dns.DnsQuery
import io.github.siteblocker.dns.Packets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Local DNS filter built on VpnService.
 *
 * The VPN routes only a fake DNS server address (192.0.2.1, from the TEST-NET-1
 * documentation range) into the tun interface, so normal traffic never passes
 * through this app. Every DNS query is read from the tun, blocked domains get an
 * NXDOMAIN reply, and the rest are forwarded (see [Upstreams]) over a socket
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
        /**
         * Two fake DNS addresses, used in turn. Android 11+ updates a re-established
         * VPN in place, keeping its DNS cache; changing the server address is what
         * makes the system (and Chrome) drop cached answers when the list changes.
         */
        private val DNS_ADDRESSES = listOf("192.0.2.1", "192.0.2.3")
        private const val VPN_ADDRESS_V6 = "fd00:5b10:c4e2::2" // unique local address
        /** If a resolver hasn't answered by then, the next one is asked too; first answer wins. */
        private const val HEDGE_AFTER_MS = 800L
        private const val FORWARD_DEADLINE_MS = 4000L
        /** TTL cap for sites opened with a time limit, so they close soon after the session ends. */
        private const val OPEN_SITE_TTL = 30
        private const val MAX_FORWARD_THREADS = 8
        private const val MAX_DNS_MESSAGE = 4096
        /** A reader that keeps dying is given up on after this many restarts a minute. */
        private const val MAX_RESTARTS_PER_MINUTE = 3
        /** Read errors in a row (with no packet in between) before the reader gives up. */
        private const val MAX_READ_ERRORS = 50

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()
    }

    // Threads for forwarding allowed queries; they exit after 30 s idle, so none
    // linger while the phone is quiet.
    private val executor = ThreadPoolExecutor(
        MAX_FORWARD_THREADS,
        MAX_FORWARD_THREADS,
        30,
        TimeUnit.SECONDS,
        LinkedBlockingQueue(256),
    ).apply { allowCoreThreadTimeOut(true) }
    private lateinit var upstreams: Upstreams
    @Volatile
    private var session: Session? = null
    private var dnsTurn = 0
    private val notifier by lazy { BlockNotifier(this) }
    private val sessions by lazy { SessionNotifier(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val restarts = ArrayDeque<Long>()
    private val expire = Runnable {
        // A session ran out: rebuilding the VPN charges it and flushes the DNS cache.
        if (session != null) startSession()
    }

    override fun onCreate() {
        super.onCreate()
        upstreams = Upstreams(this).also { it.start() }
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
        upstreams.stop()
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun startSession() {
        val iface = try {
            dnsTurn = (dnsTurn + 1) % DNS_ADDRESSES.size
            val builder = Builder()
                .setSession(getString(R.string.app_name))
                .addAddress(VPN_ADDRESS, 32)
                .addDnsServer(DNS_ADDRESSES[dnsTurn])
                .setBlocking(false)
            // Route both, so queries already sent to the previous address still arrive.
            DNS_ADDRESSES.forEach { builder.addRoute(it, 32) }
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
        val next = try {
            Session(iface)
        } catch (e: ErrnoException) {
            Log.e(TAG, "Failed to start reader", e)
            try {
                iface.close()
            } catch (_: IOException) {
            }
            stopSession()
            stopSelf()
            return
        }
        val previous = session
        session = next.also { it.start() }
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

    /**
     * The reader of [dead] stopped while the VPN was still up. Left alone, every DNS
     * query on the phone would go unanswered, cutting off the internet, so rebuild
     * the session; if that keeps failing, turn the VPN off so the phone works again.
     */
    private fun onReaderDied(dead: Session) {
        handler.post {
            if (session !== dead) return@post
            val now = SystemClock.elapsedRealtime()
            while (restarts.isNotEmpty() && now - restarts.first() > 60_000) restarts.removeFirst()
            if (restarts.size < MAX_RESTARTS_PER_MINUTE) {
                restarts.addLast(now)
                Log.w(TAG, "tun reader stopped; rebuilding the VPN")
                startSession()
            } else {
                Log.e(TAG, "tun reader keeps failing; turning the VPN off so the network keeps working")
                BlocklistStore.wantOn = false
                stopSession()
                stopSelf()
            }
        }
    }

    private fun closeQuietly(fd: FileDescriptor) {
        try {
            Os.close(fd)
        } catch (_: ErrnoException) {
        }
    }

    /** One tun interface and the thread that reads from it. */
    private inner class Session(private val iface: ParcelFileDescriptor) {
        @Volatile
        private var active = true
        private val output = FileOutputStream(iface.fileDescriptor)
        private val thread = Thread({ loop() }, "dns-tun")

        // Writing a byte here wakes the reader, so it can sleep in poll() with no
        // timeout and use no CPU until a packet arrives or stop() is called.
        private val wake: Array<FileDescriptor> = Os.pipe()

        fun start() = thread.start()

        fun stop() {
            active = false
            try {
                Os.write(wake[1], byteArrayOf(1), 0, 1)
            } catch (_: ErrnoException) {
            } catch (_: InterruptedIOException) {
            }
            try {
                thread.join(500)
            } catch (_: InterruptedException) {
            }
            try {
                iface.close()
            } catch (_: IOException) {
            }
            closeQuietly(wake[0])
            closeQuietly(wake[1])
        }

        private fun loop() {
            val fd = iface.fileDescriptor
            val input = FileInputStream(fd)
            val buffer = ByteArray(Short.MAX_VALUE.toInt())
            val tun = StructPollfd().apply {
                this.fd = fd
                events = OsConstants.POLLIN.toShort()
            }
            val stopper = StructPollfd().apply {
                this.fd = wake[0]
                events = OsConstants.POLLIN.toShort()
            }
            val fds = arrayOf(tun, stopper)
            val errorMask = OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL
            var readErrors = 0

            while (active) {
                try {
                    tun.revents = 0
                    stopper.revents = 0
                    if (Os.poll(fds, -1) <= 0) continue
                    if (stopper.revents.toInt() != 0 || !active) break
                    val revents = tun.revents.toInt()
                    if ((revents and errorMask) != 0) break
                    if ((revents and OsConstants.POLLIN) == 0) continue
                    // Drain everything that is queued before sleeping again.
                    while (active) {
                        val length = input.read(buffer)
                        if (length <= 0) break
                        readErrors = 0
                        try {
                            handlePacket(buffer, length)
                        } catch (e: RuntimeException) {
                            // One odd packet must never take the reader (and the phone's DNS) down.
                            Log.w(TAG, "packet handling failed", e)
                        }
                    }
                } catch (e: ErrnoException) {
                    if (e.errno == OsConstants.EINTR || e.errno == OsConstants.EAGAIN) continue
                    Log.w(TAG, "tun poll failed", e)
                    break
                } catch (e: IOException) {
                    // EAGAIN from the non-blocking read means the queue is empty.
                    if (!active) break
                    val cause = e.cause
                    if (cause is ErrnoException && cause.errno == OsConstants.EAGAIN) continue
                    Log.w(TAG, "tun read failed", e)
                    // A persistent error would spin here at full CPU; stop and let the service recover.
                    if (++readErrors >= MAX_READ_ERRORS) break
                }
            }
            if (active) onReaderDied(this)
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
            val matched = BlocklistStore.matchingRule(query.domain)
            val openSite = matched != null && Limits.isOpen(matched)
            val rule = matched.takeUnless { openSite }
            if (matched == null && BlocklistStore.blockedByAll(query.domain)) {
                // Block-all mode: refused quietly. Phones look up many names in the
                // background, so these are neither counted nor notified.
                write(Packets.buildBlockedResponse(query))
            } else if (rule != null) {
                Log.d(TAG, "blocked ${query.domain}")
                write(Packets.buildBlockedResponse(query))
                val attempt = BlockEvents.record(rule)
                if (attempt != null) History.recordBlock(rule)
                if (attempt != null && BlocklistStore.notifyOnBlock.value) {
                    notifier.notifyBlocked(attempt)
                }
            } else {
                try {
                    executor.execute {
                        try {
                            forward(query, if (openSite) OPEN_SITE_TTL else null)
                        } catch (e: RuntimeException) {
                            // An uncaught exception here would crash the whole app.
                            Log.w(TAG, "forward failed for ${query.domain}", e)
                        }
                    }
                } catch (_: RejectedExecutionException) {
                }
            }
        }

        /**
         * Sends [query] to the first resolver, and to the next one too each time
         * [HEDGE_AFTER_MS] passes without an answer; the first matching reply wins.
         * The reply goes to whichever tun is current, so answers in flight while the
         * VPN is rebuilt are not lost.
         */
        private fun forward(query: DnsQuery, maxTtl: Int?) {
            val servers = upstreams.servers()
            val response = ByteArray(MAX_DNS_MESSAGE)
            try {
                DatagramSocket().use { socket ->
                    protect(socket) // keep this socket outside the VPN
                    val asked = HashSet<InetAddress>()
                    val start = SystemClock.elapsedRealtime()
                    var next = 0
                    while (true) {
                        val elapsed = SystemClock.elapsedRealtime() - start
                        if (elapsed >= FORWARD_DEADLINE_MS) break
                        if (next < servers.size && elapsed >= HEDGE_AFTER_MS * next) {
                            val server = servers[next++]
                            try {
                                socket.send(DatagramPacket(query.payload, query.payload.size, server, 53))
                                asked += server
                            } catch (e: IOException) {
                                Log.d(TAG, "send to $server failed: ${e.message}")
                            }
                            continue
                        }
                        val until = if (next < servers.size) HEDGE_AFTER_MS * next else FORWARD_DEADLINE_MS
                        socket.soTimeout = (until - elapsed).toInt().coerceAtLeast(1)
                        val reply = DatagramPacket(response, response.size)
                        try {
                            socket.receive(reply)
                        } catch (_: SocketTimeoutException) {
                            continue
                        }
                        // Only accept an answer to this query from a resolver we asked.
                        if (reply.address !in asked || reply.length < 12 ||
                            response[0] != query.payload[0] || response[1] != query.payload[1]
                        ) {
                            continue
                        }
                        val dns = response.copyOf(reply.length)
                        if (maxTtl != null) Packets.clampTtl(dns, maxTtl)
                        currentWrite(Packets.wrapResponse(query, dns))
                        return
                    }
                    Log.d(TAG, "no answer for ${query.domain}")
                }
            } catch (e: IOException) {
                Log.d(TAG, "forward failed for ${query.domain}: ${e.message}")
            } catch (e: SecurityException) {
                Log.d(TAG, "forward refused: ${e.message}")
            }
        }

        /** Writes to the live tun, which may be a newer one than this. */
        private fun currentWrite(packet: ByteArray) {
            (this@BlockerVpnService.session ?: return).write(packet)
        }

        fun write(packet: ByteArray) {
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
