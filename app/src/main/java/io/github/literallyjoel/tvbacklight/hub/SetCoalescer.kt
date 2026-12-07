package io.github.literallyjoel.tvbacklight.hub

import io.github.literallyjoel.tvbacklight.Colours
import org.json.JSONObject

/**
 * One `POST /set`: any subset of the light's fields; a null field is left as it is.
 * The hub's own rule is that `kelvin` wins over `rgb`, so a request carries a colour or a white, not both.
 */
data class SetRequest(val on: Boolean? = null, val brightness: Int? = null, val rgb: Int? = null, val kelvin: Int? = null) {
    val isEmpty get() = on == null && brightness == null && rgb == null && kelvin == null

    /**
     * This request followed by [later], as one: later fields win. A later colour or white replaces
     * an earlier one entirely, so "kelvin, then rgb" can't send both and have the hub pick the old one.
     */
    fun then(later: SetRequest): SetRequest {
        val laterColour = later.rgb != null || later.kelvin != null
        return SetRequest(
            on = later.on ?: on,
            brightness = later.brightness ?: brightness,
            rgb = if (laterColour) later.rgb else rgb,
            kelvin = if (laterColour) later.kelvin else kelvin,
        )
    }

    /** The state this request should lead to, for showing at once while the hub catches up. */
    fun applyTo(s: HubState): HubState {
        var out = s
        on?.let { out = out.copy(on = it) }
        brightness?.let { out = out.copy(brightness = it.coerceIn(1, 100)) }
        if (kelvin != null) out = out.copy(kelvin = kelvin, rgb = Colours.kelvinToRgb(kelvin))
        else if (rgb != null) out = out.copy(rgb = rgb and 0xFFFFFF, kelvin = 0)
        return out
    }

    /** The request body, with each field in the range the hub accepts. */
    fun toJson(): String = JSONObject().apply {
        on?.let { put("on", it) }
        brightness?.let { put("brightness", it.coerceIn(1, 100)) }
        if (kelvin != null) put("kelvin", kelvin.coerceIn(2000, 9000))
        else if (rgb != null) put("rgb", rgb and 0xFFFFFF)
    }.toString()
}

/**
 * Latest-wins queue for `POST /set`, so holding a key doesn't flood the hub: requests offered while one
 * waits are merged into it, a request is released at most once per [minIntervalMs], and the first one after
 * a quiet spell goes at once. The last value offered is always the last one sent. Time is passed in, so
 * the rules are testable; the owner does the waiting and the sending, and keeps its own lock around calls.
 */
class SetCoalescer(private val minIntervalMs: Long = 120L) {
    private var pending: SetRequest? = null
    private var lastSentAtMs: Long? = null

    fun offer(request: SetRequest) {
        if (request.isEmpty) return
        pending = pending?.then(request) ?: request
    }

    /** Milliseconds until [take] will release the pending request: null when nothing is waiting, 0 when it may go now. */
    fun waitMs(nowMs: Long): Long? {
        if (pending == null) return null
        val last = lastSentAtMs ?: return 0L
        return (last + minIntervalMs - nowMs).coerceIn(0L, minIntervalMs)
    }

    /** The merged request if one may be sent at [nowMs] (and counts it as sent), else null. */
    fun take(nowMs: Long): SetRequest? {
        if (waitMs(nowMs) != 0L) return null
        val out = pending
        pending = null
        lastSentAtMs = nowMs
        return out
    }

    fun clear() { pending = null }
}
