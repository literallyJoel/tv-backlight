package io.github.literallyjoel.tvbacklight.hub

import org.json.JSONException
import org.json.JSONObject

/**
 * The pure parts of the TV ↔ hub protocol (docs/hub-protocol.md): SSE framing, the state the hub reports,
 * and the address the user may type in. No Android or network here, so it is unit tested on the JVM.
 */

/** The hub's port, also the default when an address has none. */
const val HUB_PORT = 8738

/** What the light is doing, as the hub reports it. [kelvin] is 0 unless a white is showing. */
data class HubState(val on: Boolean, val brightness: Int, val rgb: Int, val kelvin: Int) {
    val isWhite get() = kelvin > 0
}

/** One `event: state` payload. [state] is null until the hub has heard from the strip. */
data class StateEvent(val state: HubState?)

/** `GET /status`: the light's name, the hub's host name, and the light's state for a resync after a failed command. */
data class HubStatus(val name: String?, val host: String?, val state: HubState?)

/** One Server-Sent Event: its `event:` name (default "message") and its joined `data:` lines. */
data class SseEvent(val name: String, val data: String)

/**
 * Incremental SSE parser. Bytes arrive in arbitrary chunks, so [feed] keeps any unfinished line until
 * the rest turns up. Comment lines (`: ping`) produce no event; the caller treats any received bytes as
 * proof the connection is alive.
 */
class SseParser {
    private val line = StringBuilder()
    private var name = ""
    private val data = StringBuilder()
    private var hasData = false
    private var lastWasCr = false

    fun feed(chunk: CharSequence): List<SseEvent> {
        val out = ArrayList<SseEvent>()
        for (c in chunk) {
            if (c == '\n' && lastWasCr) { lastWasCr = false; continue } // second half of CRLF
            lastWasCr = c == '\r'
            if (c == '\n' || c == '\r') endLine(out) else line.append(c)
        }
        return out
    }

    private fun endLine(out: MutableList<SseEvent>) {
        val text = line.toString()
        line.setLength(0)
        if (text.isEmpty()) { // a blank line dispatches the event
            if (hasData) out.add(SseEvent(name.ifEmpty { "message" }, data.toString()))
            name = ""; data.setLength(0); hasData = false
            return
        }
        if (text.startsWith(":")) return
        val colon = text.indexOf(':')
        val field = if (colon < 0) text else text.substring(0, colon)
        var value = if (colon < 0) "" else text.substring(colon + 1)
        if (value.startsWith(" ")) value = value.substring(1)
        when (field) {
            "event" -> name = value
            "data" -> { if (hasData) data.append('\n'); data.append(value); hasData = true }
        }
    }
}

private fun objectOf(json: String): JSONObject? = try { JSONObject(json) } catch (_: JSONException) { null }

/** A whole number that fits an Int, or null (org.json gives Integer, Long, Double or BigDecimal). */
private fun JSONObject.int(name: String): Int? {
    val n = opt(name) as? Number ?: return null
    val d = n.toDouble()
    return if (d % 1.0 == 0.0 && d >= Int.MIN_VALUE && d <= Int.MAX_VALUE) d.toInt() else null
}

private fun JSONObject.text(name: String): String? = (opt(name) as? String)?.takeIf { it.isNotBlank() }

/**
 * A state object, leniently: `on` is required, the rest fall back to something harmless so a hub that
 * leaves a field out doesn't blank the panel. Brightness is clamped to the protocol's 1..100.
 */
private fun stateOf(f: JSONObject?): HubState? {
    val on = f?.opt("on") as? Boolean ?: return null
    return HubState(
        on = on,
        brightness = (f.int("brightness") ?: 100).coerceIn(1, 100),
        rgb = (f.int("rgb") ?: 0xFFFFFF) and 0xFFFFFF,
        kelvin = (f.int("kelvin") ?: 0).coerceAtLeast(0),
    )
}

/** Parses an `event: state` payload `{"state": {...} | null}`; null when it is not that shape. */
fun parseStateEvent(json: String): StateEvent? {
    val f = objectOf(json) ?: return null
    return when (val s = f.opt("state")) {
        JSONObject.NULL -> StateEvent(null)
        is JSONObject -> stateOf(s)?.let { StateEvent(it) }
        else -> null
    }
}

/** Parses a `/status` reply; null unless it says `"ok": true`. */
fun parseStatus(json: String): HubStatus? {
    val f = objectOf(json) ?: return null
    if (f.opt("ok") != true) return null
    return HubStatus(name = f.text("name"), host = f.text("host"), state = stateOf(f.optJSONObject("state")))
}

/** Parses `host:port` or a bare `host` (port defaults to [HUB_PORT]). Null when it is not usable. */
fun parseHubAddress(text: String): Pair<String, Int>? {
    val t = text.trim().removePrefix("http://").trimEnd('/')
    if (t.isEmpty()) return null
    val colon = t.lastIndexOf(':')
    if (colon < 0 || t.endsWith("]")) return t to HUB_PORT
    val port = t.substring(colon + 1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
    return t.substring(0, colon).takeIf { it.isNotEmpty() }?.let { it to port }
}
