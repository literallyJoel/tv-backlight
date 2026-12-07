package io.github.literallyjoel.tvbacklight

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import io.github.literallyjoel.tvbacklight.hub.HubClient
import io.github.literallyjoel.tvbacklight.ui.Osd
import io.github.literallyjoel.tvbacklight.ui.Panel
import io.github.literallyjoel.tvbacklight.update.Updates

/**
 * Runs all the time once enabled, and is the TV's whole presence: a thin client of the hub (which alone
 * controls the strip). As an accessibility service it can:
 *  - see remote button presses before any app does (so colour buttons work everywhere), and
 *  - draw overlays (the side panel and on-screen confirmations) without extra permissions.
 * It also turns the light off and on with the TV screen, and runs the sleep timer.
 */
class BacklightService : AccessibilityService() {

    private lateinit var prefs: Prefs
    lateinit var hub: HubClient
        private set
    lateinit var backlight: Backlight
        private set
    private lateinit var osd: Osd
    private lateinit var panel: Panel
    private lateinit var powerSync: PowerSync

    private val handler = Handler(Looper.getMainLooper())

    /** Bound buttons, kept here so a key press doesn't re-read preferences; refreshed when they change. */
    @Volatile private var bindings: Map<Int, Binding> = emptyMap()

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == Prefs.BINDINGS) bindings = prefs.bindings()
    }

    /** keyCode -> whether its hold action already fired during the current press. */
    private val holdFired = HashMap<Int, Boolean>()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> onScreenOff()
                Intent.ACTION_SCREEN_ON -> onScreenOn()
            }
        }
    }

    /** The network came back (or changed): don't sit out the reconnect backoff. */
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = hub.retryNow()
    }

    /**
     * Lets adb trigger things for testing (debug builds only):
     *   am broadcast -a <pkg>.ACTION --es action TOGGLE_POWER
     *   am broadcast -a <pkg>.ACTION --es hub_address 192.168.1.20:8738   (empty value goes back to discovery)
     *   am broadcast -a <pkg>.ACTION --es update_token <token>   (empty value clears it) TEMP(private-repo)
     */
    private val debugReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // TEMP(private-repo): stored only; never logged. Remove with the token support.
            if (intent.hasExtra("update_token")) prefs.updateToken = intent.getStringExtra("update_token") // TEMP(private-repo)
            if (intent.hasExtra("hub_address")) {
                prefs.hubAddress = intent.getStringExtra("hub_address").orEmpty()
                hub.reconfigure()
            }
            intent.getStringExtra("action")?.let { run(Action.parse(it)) }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = Prefs(this)
        bindings = prefs.bindings()
        hub = HubClient(this, prefs)
        backlight = Backlight(hub)
        osd = Osd(this)
        panel = Panel(this, backlight, prefs)
        powerSync = PowerSync(prefs.turnedOffByUs) { prefs.turnedOffByUs = it }
        // The panel shows everything itself, so no pill over it.
        backlight.onFeedback = { text, rgb -> if (!panel.isShowing) osd.show(text, rgb) }
        prefs.registerListener(prefsListener)
        Updates.attach(this)
        // Once per new release: the usual on-screen pill, unless the panel is covering the screen.
        Updates.announce = {
            val shown = !panel.isShowing
            if (shown) osd.show("Backlight update available", null)
            shown
        }
        Updates.startDailyChecks()

        registerCompat(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }, exported = false)
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(networkCallback)
        if (BuildConfig.DEBUG) registerCompat(debugReceiver, IntentFilter("$packageName.ACTION"), exported = true)

        backlight.addListener {
            // Our own "off" is in flight for a moment after standby, so only later reports count.
            val sinceOff = SystemClock.elapsedRealtime() - screenOffAt
            if (!screenOn && sinceOff > TAKEOVER_GRACE_MS && backlight.state?.on == true) powerSync.onLightOnDuringStandby()
        }
        instance = this
        hub.start()
    }

    override fun onDestroy() {
        instance = null
        handler.removeCallbacksAndMessages(null)
        if (::prefs.isInitialized) prefs.unregisterListener(prefsListener)
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { unregisterReceiver(debugReceiver) }
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkCallback) }
        Updates.stopDailyChecks()
        Updates.announce = null
        if (::backlight.isInitialized) backlight.cancelSleepTimer()
        if (::hub.isInitialized) hub.stop()
        if (::panel.isInitialized) panel.hide()
        if (::osd.isInitialized) osd.dismiss()
        super.onDestroy()
    }

    // --- TV power: the light follows the screen ------------------------------------------------------

    private var screenOn = true
    private var screenOffAt = 0L

    private fun onScreenOff() {
        screenOn = false
        screenOffAt = SystemClock.elapsedRealtime()
        panel.hide()
        wakeAttempts = 0
        handler.removeCallbacks(restoreTick)
        // Standby is what a sleep timer is waiting for: the light goes off here anyway.
        backlight.cancelSleepTimer()
        val off = powerSync.onScreenOff(enabled = prefs.powerSync, lightOn = backlight.connected && backlight.state?.on == true)
        if (off) backlight.setPower(false, announce = false)
    }

    private fun onScreenOn() {
        screenOn = true
        hub.retryNow() // the link may have dropped while the TV slept
        if (!powerSync.onScreenOn()) return
        // Only here when we turned it off. The network may take a few seconds to come back, so keep trying.
        wakeAttempts = WAKE_ATTEMPTS
        handler.removeCallbacks(restoreTick)
        restoreTick.run()
    }

    private var wakeAttempts = 0
    private val restoreTick = object : Runnable {
        override fun run() {
            if (wakeAttempts <= 0) return
            if (backlight.connected) {
                wakeAttempts = 0
                backlight.setPower(true, announce = false)
            } else {
                wakeAttempts--
                handler.postDelayed(this, WAKE_RETRY_MS)
            }
        }
    }

    // --- Remote buttons -----------------------------------------------------------------------------

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (learning) return false
        val code = event.keyCode
        if (code in Keys.RESERVED) return false
        val binding = bindings[code]?.takeIf { it.isActive } ?: return false

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    holdFired[code] = false
                    // No hold action: act immediately on press for the snappiest feel.
                    if (binding.hold == Action.NONE) run(binding.press)
                } else if (binding.hold != Action.NONE && holdFired[code] == false &&
                    event.eventTime - event.downTime >= HOLD_MS
                ) {
                    holdFired[code] = true
                    run(binding.hold)
                }
            }
            KeyEvent.ACTION_UP -> {
                if (binding.hold != Action.NONE && holdFired[code] == false) {
                    // Remotes that don't send key-repeat: decide by how long it was held.
                    run(if (event.eventTime - event.downTime >= HOLD_MS) binding.hold else binding.press)
                }
                holdFired.remove(code)
            }
        }
        return true // consume bound keys so the foreground app doesn't also react
    }

    private fun run(action: Action) {
        when (action) {
            Action.NONE -> Unit
            Action.OPEN_PANEL -> panel.toggle()
            else -> backlight.perform(action)
        }
    }

    /** Entry point for bound UI actions (the settings screen's "Test press"); OPEN_PANEL is handled by the overlay. */
    fun performAction(action: Action) = run(action)

    /** Opens the light controls over whatever is showing. */
    fun openPanel() = panel.show()

    // The service asks for key events only (see accessibility_service.xml), so there is nothing to do here.
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    private fun registerCompat(r: BroadcastReceiver, f: IntentFilter, exported: Boolean) {
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(r, f, if (exported) RECEIVER_EXPORTED else RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(r, f)
        }
    }

    companion object {
        private const val HOLD_MS = 600L
        /** After wake: how often, and how many times, to try before giving up on bringing the light back. */
        private const val WAKE_RETRY_MS = 1_000L
        private const val WAKE_ATTEMPTS = 30
        /** After standby, reports of the light being on are ignored this long: they may predate our "off". */
        private const val TAKEOVER_GRACE_MS = 5_000L

        @Volatile
        var instance: BacklightService? = null
            private set

        /** While true, every key passes straight through (the settings screen is learning a new button). */
        @Volatile
        var learning = false
    }
}
