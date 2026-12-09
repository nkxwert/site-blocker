package io.github.siteblocker.vpn

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import io.github.siteblocker.Apps
import io.github.siteblocker.BlockEvents
import io.github.siteblocker.BlocklistStore
import io.github.siteblocker.History
import io.github.siteblocker.Limits
import io.github.siteblocker.R
import io.github.siteblocker.dns.Bypass
import io.github.siteblocker.dns.Packets
import io.github.siteblocker.dns.Restricted
import io.github.siteblocker.dns.TcpDns
import io.github.siteblocker.dns.Visits
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.nio.channels.SocketChannel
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
        /** Largest DNS message over UDP; a smaller buffer would silently cut answers. */
        private const val MAX_DNS_MESSAGE = 65_535
        private const val TCP_TIMEOUT_MS = 3_000
        /** The tun's packet size; UDP answers are kept within it, bigger ones go over TCP. */
        private const val MTU = 1500
        /** A reader that keeps dying is given up on after this many restarts a minute. */
        private const val MAX_RESTARTS_PER_MINUTE = 3
        /** Read errors in a row (with no packet in between) before the reader gives up. */
        private const val MAX_READ_ERRORS = 50

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        private val _lockdown = MutableStateFlow(false)
        /** "Block connections without VPN" is on; excluded apps then have no network at all. */
        val lockdown: StateFlow<Boolean> = _lockdown.asStateFlow()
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
    private val powerManager by lazy { getSystemService(PowerManager::class.java) }
    @Volatile
    private var session: Session? = null
    private var dnsTurn = 0
    private val notifier by lazy { BlockNotifier(this) }
    private val sessions by lazy { SessionNotifier(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val restarts = ArrayDeque<Long>()
    private val receiveBuffer = ThreadLocal.withInitial { ByteArray(MAX_DNS_MESSAGE) }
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
                .setMtu(MTU)
            // Route both, so queries already sent to the previous address still arrive.
            DNS_ADDRESSES.forEach { builder.addRoute(it, 32) }
            if (BlocklistStore.shutBypass) {
                // Catch apps that talk to public resolvers directly; see Bypass.
                Bypass.DNS_IPV4.forEach { builder.addRoute(it, 32) }
                builder.addAddress(VPN_ADDRESS_V6, 128)
                Bypass.DNS_IPV6.forEach { builder.addRoute(it, 128) }
            }
            excludeApps(builder)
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
        _lockdown.value = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isLockdownEnabled
        refreshSessions()
    }

    /**
     * Lets the user's excepted apps (banking, games that refuse VPNs) skip the VPN.
     * Browsers and protected apps are checked again here, so a stale or edited
     * list can't open a hole.
     */
    private fun excludeApps(builder: Builder) {
        val excluded = BlocklistStore.excludedApps.value
        if (excluded.isEmpty()) return
        val browsers = Apps.browsers(this)
        for (pkg in excluded) {
            if (Apps.isProtected(pkg, browsers, packageName)) continue
            try {
                builder.addDisallowedApplication(pkg)
            } catch (_: PackageManager.NameNotFoundException) {
                // Uninstalled since; nothing to exclude.
            }
        }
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

    /** DNS over TCP on the routed addresses; its queries go through [answer] like UDP ones. */
    private val tcpDns = TcpDns { conn, message ->
        val question = Packets.readQuestion(message)
        if (question == null) {
            tcpRespond(conn, null)
            return@TcpDns
        }
        answer(message, question.first, question.second, overTcp = true) { dns -> tcpRespond(conn, dns) }
    }

    /** Sends [dns] on [conn], or, for null, drops that query (it wasn't a valid question). */
    private fun tcpRespond(conn: TcpDns.Conn, dns: ByteArray?) {
        val live = session ?: return
        if (dns == null) tcpDns.skip(conn, live::write) else tcpDns.respond(conn, dns, live::write)
    }

    /**
     * Decides what to do with a query for [domain] and sends the reply DNS message
     * to [reply]: NXDOMAIN when blocked, otherwise the upstream answer. Over TCP a
     * query that gets no answer is told SERVFAIL, so the connection doesn't hang.
     */
    private fun answer(payload: ByteArray, domain: String, questionEnd: Int, overTcp: Boolean, reply: (ByteArray) -> Unit) {
        if (BlocklistStore.restricted.value && Restricted.matches(domain)) {
            // Illegal and adult sites: no time limit or allow list opens them.
            reply(Packets.blockedDns(payload, questionEnd))
            return
        }
        if (BlocklistStore.shutBypass && Bypass.isDohHost(domain)) {
            reply(Packets.blockedDns(payload, questionEnd))
            return
        }
        val matched = BlocklistStore.matchingRule(domain)
        val openSite = if (matched != null) {
            Limits.isOpen(matched)
        } else {
            // A CDN of a site the user opened for a while: allowed with it, even in block-all mode.
            BlocklistStore.blockAll.value && BlocklistStore.relatedRule(domain)?.let(Limits::isOpen) == true
        }
        val rule = matched.takeUnless { openSite }
        if (matched == null && !openSite && BlocklistStore.blockedByAll(domain)) {
            // Block-all mode: refused quietly. Phones look up many names in the
            // background, so these are neither counted nor notified.
            reply(Packets.blockedDns(payload, questionEnd))
            return
        }
        if (rule != null) {
            Log.d(TAG, "blocked $domain")
            reply(Packets.blockedDns(payload, questionEnd))
            // Only a likely visit, with the screen on, is counted and notified;
            // embeds, SDKs and background sync are blocked quietly.
            if (!Visits.isVisit(domain, rule) || !powerManager.isInteractive) return
            val attempt = BlockEvents.record(rule)
            if (attempt != null) {
                History.recordBlock(rule)
                if (BlocklistStore.notifyOnBlock.value) notifier.notifyBlocked(attempt)
            }
            return
        }
        val failed = { if (overTcp) reply(Packets.failedDns(payload, questionEnd)) }
        try {
            executor.execute {
                try {
                    val dns = forward(payload, domain, if (openSite) OPEN_SITE_TTL else null)
                    if (dns != null) reply(dns) else failed()
                } catch (e: RuntimeException) {
                    // An uncaught exception here would crash the whole app.
                    Log.w(TAG, "forward failed for $domain", e)
                    failed()
                }
            }
        } catch (_: RejectedExecutionException) {
            failed()
        }
    }

    /**
     * Sends [query] to the first resolver, and to the next one too each time
     * [HEDGE_AFTER_MS] passes without an answer; the first matching reply wins.
     * A truncated reply is fetched again in full over TCP from the same resolver.
     * Returns the DNS answer, or null if no resolver answered in time.
     */
    private fun forward(query: ByteArray, domain: String, maxTtl: Int?): ByteArray? {
        val servers = upstreams.servers(family = BlocklistStore.restricted.value)
        val response = receiveBuffer.get()!!
        try {
            DatagramSocket().use { socket ->
                if (!protect(socket)) return null // never loop back into our own tun
                val asked = HashSet<InetAddress>()
                val start = SystemClock.elapsedRealtime()
                var next = 0
                while (true) {
                    val elapsed = SystemClock.elapsedRealtime() - start
                    if (elapsed >= FORWARD_DEADLINE_MS) break
                    if (next < servers.size && elapsed >= HEDGE_AFTER_MS * next) {
                        val server = servers[next++]
                        try {
                            socket.send(DatagramPacket(query, query.size, server, 53))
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
                    if (reply.address !in asked || !Packets.answers(query, response, reply.length)) continue
                    var dns = response.copyOf(reply.length)
                    if (Packets.isTruncated(dns)) dns = forwardTcp(query, reply.address) ?: dns
                    if (maxTtl != null) Packets.clampTtl(dns, maxTtl)
                    return dns
                }
                Log.d(TAG, "no answer for $domain")
            }
        } catch (e: IOException) {
            Log.d(TAG, "forward failed for $domain: ${e.message}")
        } catch (e: SecurityException) {
            Log.d(TAG, "forward refused: ${e.message}")
        }
        return null
    }

    /** Asks [server] for [query] over TCP, for answers too big for UDP; null on failure. */
    private fun forwardTcp(query: ByteArray, server: InetAddress): ByteArray? = try {
        SocketChannel.open().use { channel ->
            val socket = channel.socket()
            if (!protect(socket)) return null
            socket.soTimeout = TCP_TIMEOUT_MS
            socket.connect(InetSocketAddress(server, 53), TCP_TIMEOUT_MS)
            val out = DataOutputStream(socket.getOutputStream())
            out.writeShort(query.size)
            out.write(query)
            out.flush()
            val input = DataInputStream(socket.getInputStream())
            val dns = ByteArray(input.readUnsignedShort())
            input.readFully(dns)
            dns.takeIf { Packets.answers(query, it) }
        }
    } catch (e: IOException) {
        Log.d(TAG, "TCP query to $server failed: ${e.message}")
        null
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
                // DNS over TCP (a client retrying a truncated answer) is answered;
                // any other connection to a routed address (DoH, DNS over TLS, a
                // Private DNS probe) is refused at once so the app falls back to
                // plain DNS without waiting for a timeout. The rest is dropped.
                if (tcpDns.handle(buffer, length, SystemClock.elapsedRealtime(), ::write)) return
                Packets.buildTcpReset(buffer, length)?.let(::write)
                return
            }
            // What the client accepts, and what fits in one packet on the tun (IP + UDP headers).
            val headers = if (query.srcAddr.size == 4) 28 else 48
            val limit = minOf(Packets.udpLimit(query.payload), MTU - headers)
            answer(query.payload, query.domain, query.questionEnd, overTcp = false) { dns ->
                currentWrite(Packets.wrapResponse(query, Packets.fitResponse(dns, limit)))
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
