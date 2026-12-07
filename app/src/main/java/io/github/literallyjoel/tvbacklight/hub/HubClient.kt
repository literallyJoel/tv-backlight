package io.github.literallyjoel.tvbacklight.hub

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.github.literallyjoel.tvbacklight.Prefs
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet6Address
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * The TV's whole connection to the light (docs/hub-protocol.md). The hub, a Raspberry Pi, is the only thing
 * that talks to the strip; this keeps one Server-Sent Events stream open to it for the truth ([state]) and
 * sends changes with `POST /set`.
 *
 * Threading: the SSE reader, discovery and the sender run on daemon threads; [state], [connection] and the
 * listeners are only touched on the main thread, and [set] must be called from it.
 *
 * Optimistic state: [set] applies the change to [state] at once so the UI answers the button press, then the
 * hub's own `state` event is the truth. Events that arrive while our own changes are still in flight would
 * briefly show an older value (hold a key and the number would jitter back), so they are held back for a
 * moment and the last one is applied when things settle.
 */
class HubClient(private val context: Context, private val prefs: Prefs) {

    enum class Connection { OFF, SEARCHING, CONNECTING, CONNECTED, NOT_FOUND }

    private data class Target(val host: String, val port: Int) {
        val base get() = "http://$host:$port"
        override fun toString() = "$host:$port"
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /** The light as last known (including our own unconfirmed changes); null until the hub has heard from the strip. */
    @Volatile var state: HubState? = null
        private set
    @Volatile var connection = Connection.OFF
        private set

    /** `host:port` of the hub we are talking to or trying; null when not known. */
    @Volatile var host: String? = null
        private set

    /** The light's name from `/status`. */
    @Volatile var name = DEFAULT_NAME
        private set

    /** The hub's own host name from `/status` (e.g. "zigpi"), for showing instead of an address; null until known. */
    @Volatile var hubName: String? = null
        private set

    val isConnected get() = connection == Connection.CONNECTED

    /** Called on the main thread whenever [state], [connection] or [name] changes. */
    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    private fun notifyListeners() = listeners.forEach { runCatching(it) }

    private fun changed() {
        if (Looper.myLooper() === Looper.getMainLooper()) notifyListeners() else main.post(::notifyListeners)
    }

    // --- Lifecycle ---------------------------------------------------------------------------------

    @Volatile private var reader: Thread? = null
    @Volatile private var streamConn: HttpURLConnection? = null
    /** The hub we are streaming from; null while not connected, which is also when commands are dropped. */
    @Volatile private var live: Target? = null
    /** Last address NSD resolved; dropped after repeated failures so we look again. */
    @Volatile private var discovered: Target? = null
    /** Released to cut a reconnect backoff short. */
    private val retryNow = Semaphore(0)

    @Synchronized fun start() {
        stop()
        val me = object : Thread("Hub-events") { override fun run() = loop(this) }.apply { isDaemon = true }
        reader = me
        setConnection(Connection.SEARCHING, null)
        me.start()
    }

    @Synchronized fun stop() {
        val t = reader ?: return
        reader = null
        t.interrupt()
        runCatching { streamConn?.disconnect() }
        live = null
        synchronized(queue) { queue.clear() }
        setConnection(Connection.OFF, null)
    }

    /** Re-reads `hub_address` and reconnects (the address was changed). */
    fun reconfigure() { discovered = null; start() }

    /** Tries again now instead of after the backoff: the TV woke or the network changed. */
    fun retryNow() { if (!isConnected) retryNow.release() }

    private fun setConnection(c: Connection, host: String?) {
        if (connection == c && this.host == host) return
        connection = c
        this.host = host
        changed()
    }

    // --- Connection loop (reader thread) -----------------------------------------------------------

    private fun loop(me: Thread) {
        var backoff = BACKOFF_MIN_MS
        var failures = 0
        while (reader === me) {
            val target = resolveTarget(me)
            if (reader !== me) return
            if (target == null) {
                setConnection(Connection.NOT_FOUND, null)
            } else {
                setConnection(Connection.CONNECTING, target.toString())
                try {
                    stream(target, me) { backoff = BACKOFF_MIN_MS; failures = 0 }
                } catch (e: Exception) {
                    if (reader !== me) return
                    Log.w(TAG, "Hub stream to $target ended: ${e.message}")
                }
                live = null
                if (reader !== me) return
                failures++
                if (failures >= REDISCOVER_AFTER && prefs.hubAddress.isBlank()) { discovered = null; failures = 0 }
                setConnection(Connection.CONNECTING, target.toString())
            }
            try {
                retryNow.drainPermits()
                retryNow.tryAcquire(backoff, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) { return }
            backoff = (backoff * 2).coerceAtMost(BACKOFF_MAX_MS)
        }
    }

    private fun resolveTarget(me: Thread): Target? {
        parseHubAddress(prefs.hubAddress)?.let { return Target(it.first, it.second) }
        discovered?.let { return it }
        setConnection(Connection.SEARCHING, null)
        return discover(me)?.also { discovered = it; Log.i(TAG, "Found hub at $it") }
    }

    /** Reads the SSE stream until it ends, errors, or goes silent for [SILENCE_MS]. [onConnected] marks a good connection. */
    private fun stream(target: Target, me: Thread, onConnected: () -> Unit) {
        val conn = (URL("${target.base}/events").openConnection() as HttpURLConnection).apply {
            connectTimeout = 4_000
            readTimeout = SILENCE_MS // the hub pings every 15 s; 40 s of nothing means a dead link
            setRequestProperty("Accept", "text/event-stream")
        }
        streamConn = conn
        try {
            check(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
            live = target
            setConnection(Connection.CONNECTED, target.toString())
            onConnected()
            aux.execute { fetchStatus(target, takeState = false) }
            val parser = SseParser()
            val buf = CharArray(2048)
            conn.inputStream.reader(Charsets.UTF_8).use { input ->
                while (reader === me) {
                    val n = try { input.read(buf) } catch (e: SocketTimeoutException) { throw IOException("no data for ${SILENCE_MS / 1000}s") }
                    if (n < 0) return
                    for (event in parser.feed(String(buf, 0, n))) {
                        if (event.name != "state") continue
                        val parsed = parseStateEvent(event.data)
                        if (parsed == null) Log.w(TAG, "Ignoring malformed state event: ${event.data}") else main.post { onStateEvent(parsed.state) }
                    }
                }
            }
        } finally {
            conn.disconnect()
            if (streamConn === conn) streamConn = null
        }
    }

    // --- State: the hub is the truth, our own changes show first -------------------------------------

    /** Until this uptime (ms), incoming events are held back: our own changes are still travelling. */
    @Volatile private var holdUntil = 0L
    private var deferred: StateEvent? = null // main thread only
    private val flushDeferred: Runnable = object : Runnable {
        override fun run() {
            val d = deferred ?: return
            val wait = holdUntil - SystemClock.uptimeMillis()
            if (wait > 0) { main.postDelayed(this, wait); return } // more changes went out meanwhile
            deferred = null
            commit(d.state)
        }
    }

    private fun onStateEvent(s: HubState?) {
        val wait = holdUntil - SystemClock.uptimeMillis()
        if (wait > 0) {
            deferred = StateEvent(s)
            main.removeCallbacks(flushDeferred)
            main.postDelayed(flushDeferred, wait)
        } else {
            deferred = null
            commit(s)
        }
    }

    private fun commit(s: HubState?) {
        if (s == state) return
        state = s
        notifyListeners()
    }

    /** Takes [s] as the truth right now, whatever is in flight: used after a command failed. */
    private fun forceState(s: HubState?) {
        holdUntil = 0L
        deferred = null
        main.removeCallbacks(flushDeferred)
        commit(s)
    }

    private fun holdEventsFor(ms: Long) {
        holdUntil = maxOf(holdUntil, SystemClock.uptimeMillis() + ms)
    }

    // --- Commands -----------------------------------------------------------------------------------

    private val queue = SetCoalescer(SEND_INTERVAL_MS)
    private var drainScheduled = false // guarded by queue
    private val sender = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "Hub-set").apply { isDaemon = true } }
    private val aux = Executors.newSingleThreadExecutor { r -> Thread(r, "Hub-aux").apply { isDaemon = true } }

    /**
     * Sends a change to the hub, latest wins: changes made in quick succession are merged and sent at most
     * every [SEND_INTERVAL_MS], the last value always. Main thread only. Does nothing when not connected.
     */
    fun set(request: SetRequest) {
        if (request.isEmpty || live == null) return
        state = state?.let(request::applyTo)
        holdEventsFor(HOLD_AFTER_SET_MS)
        notifyListeners()
        synchronized(queue) {
            queue.offer(request)
            scheduleDrain()
        }
    }

    /** Holds [queue]'s lock. */
    private fun scheduleDrain() {
        if (drainScheduled) return
        val wait = queue.waitMs(SystemClock.elapsedRealtime()) ?: return
        drainScheduled = true
        sender.schedule({ drain() }, wait, TimeUnit.MILLISECONDS)
    }

    private fun drain() {
        val request = synchronized(queue) { drainScheduled = false; queue.take(SystemClock.elapsedRealtime()) }
        if (request != null) send(request)
        synchronized(queue) { scheduleDrain() }
    }

    private fun send(request: SetRequest) {
        val target = live ?: return
        val ok = try {
            post(target, "/set", request.toJson())
        } catch (e: Exception) {
            Log.w(TAG, "POST /set failed: ${e.message}")
            false
        }
        holdEventsFor(HOLD_AFTER_POST_MS)
        // The change we showed never happened: ask the hub what the light really is.
        if (!ok) aux.execute { fetchStatus(target, takeState = true) }
    }

    private fun post(target: Target, path: String, body: String): Boolean {
        val conn = (URL(target.base + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 3_000; readTimeout = 3_000; doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) Log.w(TAG, "POST $path -> HTTP $code")
            return code in 200..299
        } finally { conn.disconnect() }
    }

    /** `GET /status`: the light's name, and (after a failed command) its real state. Runs on [aux]. */
    private fun fetchStatus(target: Target, takeState: Boolean) {
        val conn = (URL("${target.base}/status").openConnection() as HttpURLConnection).apply {
            connectTimeout = 3_000; readTimeout = 3_000
        }
        try {
            if (conn.responseCode != 200) return
            val status = parseStatus(conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }) ?: return
            main.post {
                status.name?.let { if (it != name) { name = it; notifyListeners() } }
                status.host?.let { if (it != hubName) { hubName = it; notifyListeners() } }
                if (takeState) forceState(status.state)
            }
        } catch (e: Exception) {
            Log.w(TAG, "GET /status failed: ${e.message}")
        } finally { conn.disconnect() }
    }

    // --- Discovery ----------------------------------------------------------------------------------

    /** Blocks up to [DISCOVERY_MS] for the first `_tvbacklight-hub._tcp` service to resolve. */
    private fun discover(me: Thread): Target? {
        val nsd = context.getSystemService(NsdManager::class.java) ?: return null
        // Wi-Fi drivers drop multicast to save power unless something holds this lock.
        val lock = context.applicationContext.getSystemService(WifiManager::class.java)
            ?.createMulticastLock("tv-backlight-hub-mdns")?.apply { setReferenceCounted(false); acquire() }
        val latch = CountDownLatch(1)
        val found = AtomicReference<Target?>(null)
        val resolving = AtomicBoolean(false)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                if (!info.serviceType.startsWith(SERVICE_TYPE) || !resolving.compareAndSet(false, true)) return
                @Suppress("DEPRECATION") // the callback form needs API 34; minSdk is 26
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) { resolving.set(false) }
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val addr = info.host
                        val host = if (addr is Inet6Address) "[${addr.hostAddress}]" else addr?.hostAddress
                        if (host != null && info.port in 1..65535) { found.set(Target(host, info.port)); latch.countDown() } else resolving.set(false)
                    }
                })
            }
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, errorCode: Int) { latch.countDown() }
            override fun onStopDiscoveryFailed(type: String, errorCode: Int) = Unit
        }
        return try {
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            try { latch.await(DISCOVERY_MS, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { me.interrupt() }
            found.get()
        } catch (e: Exception) {
            Log.w(TAG, "Discovery failed", e); null
        } finally {
            runCatching { nsd.stopServiceDiscovery(listener) }
            runCatching { if (lock?.isHeld == true) lock.release() }
        }
    }

    companion object {
        private const val TAG = "TVBacklight"
        const val DEFAULT_NAME = "TV Backlight"
        private const val SERVICE_TYPE = "_tvbacklight-hub._tcp"
        private const val BACKOFF_MIN_MS = 1_000L
        private const val BACKOFF_MAX_MS = 15_000L
        private const val SILENCE_MS = 40_000
        private const val DISCOVERY_MS = 8_000L
        private const val REDISCOVER_AFTER = 3

        /** Commands go out at most this often; faster key repeats are merged. */
        private const val SEND_INTERVAL_MS = 120L
        /** After a change, hub events are held back this long (it answers within ~300 ms)… */
        private const val HOLD_AFTER_SET_MS = 600L
        /** …and for this long after the POST itself finishes. */
        private const val HOLD_AFTER_POST_MS = 400L
    }
}
