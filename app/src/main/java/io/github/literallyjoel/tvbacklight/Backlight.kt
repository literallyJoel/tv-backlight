package io.github.literallyjoel.tvbacklight

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.literallyjoel.tvbacklight.hub.HubClient
import io.github.literallyjoel.tvbacklight.hub.HubState
import io.github.literallyjoel.tvbacklight.hub.SetRequest

/**
 * The small façade that the panel, the remote's buttons, power sync and the sleep timer all call. It turns
 * "make it brighter" into a [SetRequest] for the hub, shows the on-screen confirmation, and owns the sleep
 * timer. It never decides anything on its own: the light only changes when somebody asks.
 *
 * Main thread only. When the hub isn't connected a command shows "Hub not connected" and does nothing, so a
 * button press is never silently lost and never queued to fire minutes later.
 */
class Backlight(private val hub: HubClient) {

    /** Set by the service: shows a short confirmation (text, light colour or null). */
    var onFeedback: ((String, Int?) -> Unit)? = null

    val state: HubState? get() = hub.state
    val connected get() = hub.isConnected
    val lightName get() = hub.name

    /** What to call the hub: its own host name once known, else the `host:port` being tried; null when neither is known. */
    val hubHost: String? get() = hub.hubName ?: hub.host

    /** For the panel: tries the hub again now instead of after the backoff. */
    fun retryHub() = hub.retryNow()

    fun addListener(l: () -> Unit) = hub.addListener(l)
    fun removeListener(l: () -> Unit) = hub.removeListener(l)

    /** True when commands can be sent; otherwise tells the user why not (unless [announce] is false). */
    private fun ready(announce: Boolean): Boolean {
        if (connected) return true
        if (announce) onFeedback?.invoke("Hub not connected", null)
        return false
    }

    private fun feedback(text: String) = onFeedback?.invoke(text, state?.takeIf { it.on }?.let(::lightRgb))

    // --- Power -------------------------------------------------------------------------------------

    fun togglePower() = setPower(state?.on != true)

    /** [announce] false is for power sync, which mustn't flash the screen at standby or complain at wake. */
    fun setPower(on: Boolean, announce: Boolean = true) {
        if (!ready(announce)) return
        hub.set(SetRequest(on = on))
        if (announce) feedback(if (on) "Backlight on" else "Backlight off")
    }

    // --- Brightness --------------------------------------------------------------------------------

    /** Sets the level without turning the light on (the hub's rule, and what the panel's slider needs). */
    fun setBrightness(percent: Int) {
        if (!ready(true)) return
        hub.set(SetRequest(brightness = percent.coerceIn(1, 100)))
        feedback("Backlight ${state?.brightness ?: percent}%")
    }

    /** One remote-button step up ([direction] > 0) or down. An off light comes on first, at the level it will return to. */
    fun stepBrightness(direction: Int) = moveBrightness { Brightness.step(it, direction) }

    /** Walks 100 → 60 → 30 → 10 → 100. */
    fun cycleBrightness() = moveBrightness { Brightness.cycle(it) }

    private fun moveBrightness(next: (Int) -> Int) {
        if (!ready(true)) return
        val s = state
        val level = next(s?.brightness ?: 100)
        hub.set(SetRequest(on = true.takeIf { s?.on != true }, brightness = level))
        feedback("Backlight $level%")
    }

    // --- Colour ------------------------------------------------------------------------------------

    fun setColour(rgb: Int) {
        if (!ready(true)) return
        hub.set(SetRequest(rgb = rgb and 0xFFFFFF))
    }

    fun setWhite(kelvin: Int) {
        if (!ready(true)) return
        hub.set(SetRequest(kelvin = kelvin))
    }

    /** What a remote button does. OPEN_PANEL is the service's job (it owns the overlay), so it is ignored here. */
    fun perform(action: Action) {
        when (action) {
            Action.TOGGLE_POWER -> togglePower()
            Action.BRIGHTNESS_UP -> stepBrightness(+1)
            Action.BRIGHTNESS_DOWN -> stepBrightness(-1)
            Action.CYCLE_BRIGHTNESS -> cycleBrightness()
            Action.OPEN_PANEL, Action.NONE -> Unit
        }
    }

    // --- Sleep timer -------------------------------------------------------------------------------

    private val sleepTimer = SleepTimer()
    private val main = Handler(Looper.getMainLooper())
    private val sleepDue = Runnable { onSleepDue() }

    private fun now() = SystemClock.elapsedRealtime()

    /** Whole minutes until the light goes off, or null when no timer runs. */
    fun sleepRemainingMinutes(): Int? = sleepTimer.remainingMinutes(now())

    /** Off → 15 → 30 → 60 → 90 → Off; each choice starts counting from now. */
    fun cycleSleepTimer() {
        sleepTimer.cycle(now())
        reschedule()
    }

    /** Stops the timer, e.g. when the TV goes to standby (the light is going off anyway). */
    fun cancelSleepTimer() {
        sleepTimer.cancel()
        reschedule()
    }

    private fun reschedule() {
        main.removeCallbacks(sleepDue)
        sleepTimer.remainingMs(now())?.let { main.postDelayed(sleepDue, it) }
    }

    private fun onSleepDue() {
        if (!sleepTimer.consumeIfDue(now())) return
        if (ready(true)) {
            hub.set(SetRequest(on = false))
            onFeedback?.invoke("Sleep timer: backlight off", null)
        }
    }

    companion object {
        /** The colour to show for a state: its rgb (for a white, the hub's calibrated one). */
        fun lightRgb(s: HubState): Int = if (s.isWhite && s.rgb == 0) Colours.kelvinToRgb(s.kelvin) else s.rgb
    }
}
