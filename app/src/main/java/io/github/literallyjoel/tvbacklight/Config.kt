package io.github.literallyjoel.tvbacklight

import android.content.Context
import android.content.SharedPreferences
import android.view.KeyEvent
import org.json.JSONException
import org.json.JSONObject

/**
 * Things a remote button can do. Names are what is stored, so an action that was removed in a later
 * version (favourites, ambient…) simply parses to [NONE].
 */
enum class Action(val label: String) {
    NONE("Do nothing"),
    TOGGLE_POWER("Light on/off"),
    OPEN_PANEL("Open light controls"),
    BRIGHTNESS_UP("Brighter"),
    BRIGHTNESS_DOWN("Dimmer"),
    CYCLE_BRIGHTNESS("Cycle brightness");

    companion object {
        fun parse(s: String?): Action = entries.firstOrNull { it.name == s } ?: NONE
    }
}

data class Binding(val press: Action, val hold: Action) {
    val isActive get() = press != Action.NONE || hold != Action.NONE
}

object Keys {
    /** What the remote's colour buttons do until the user changes them. */
    val DEFAULT_BINDINGS: Map<Int, Binding> = mapOf(
        KeyEvent.KEYCODE_PROG_RED to Binding(Action.TOGGLE_POWER, Action.NONE),
        KeyEvent.KEYCODE_PROG_GREEN to Binding(Action.OPEN_PANEL, Action.NONE),
        KeyEvent.KEYCODE_PROG_YELLOW to Binding(Action.CYCLE_BRIGHTNESS, Action.NONE),
        KeyEvent.KEYCODE_PROG_BLUE to Binding(Action.BRIGHTNESS_UP, Action.BRIGHTNESS_DOWN),
    )

    fun name(keyCode: Int): String = when (keyCode) {
        KeyEvent.KEYCODE_PROG_RED -> "Red button"
        KeyEvent.KEYCODE_PROG_GREEN -> "Green button"
        KeyEvent.KEYCODE_PROG_YELLOW -> "Yellow button"
        KeyEvent.KEYCODE_PROG_BLUE -> "Blue button"
        else -> KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_").replace('_', ' ')
            .lowercase().replaceFirstChar { it.uppercase() } + " button"
    }

    /** Keys that must keep working normally, so they can't be bound. */
    val RESERVED = setOf(
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_POWER,
    )
}

/**
 * The saved button bindings as JSON: `{"183":{"press":"TOGGLE_POWER","hold":"NONE"}}`, the format earlier
 * versions used, so a TV that is updated keeps its buttons. Unusable entries are skipped, not fatal.
 */
object BindingsCodec {
    /** The most buttons that can be bound. */
    const val MAX = 16

    fun encode(bindings: Map<Int, Binding>): String = JSONObject().apply {
        for ((code, b) in bindings.toSortedMap()) put(code.toString(), JSONObject().put("press", b.press.name).put("hold", b.hold.name))
    }.toString()

    /** The bindings in [text], or null when it isn't a JSON object at all (then the defaults apply). */
    fun decode(text: String): Map<Int, Binding>? {
        val obj = try { JSONObject(text) } catch (_: JSONException) { return null }
        val out = LinkedHashMap<Int, Binding>()
        for (key in obj.keys()) {
            val code = key.toIntOrNull()?.takeIf { it in 1..1000 && it.toString() == key && it !in Keys.RESERVED } ?: continue
            val f = obj.optJSONObject(key) ?: continue
            out[code] = Binding(Action.parse(f.opt("press") as? String), Action.parse(f.opt("hold") as? String))
            if (out.size == MAX) break
        }
        return out
    }
}

class Prefs(private val sp: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("tvbacklight", Context.MODE_PRIVATE))

    // Keys written by earlier versions (favourites, ambient, automation…) are simply never read.

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = sp.registerOnSharedPreferenceChangeListener(listener)
    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = sp.unregisterOnSharedPreferenceChangeListener(listener)

    /** Switch the light off at standby and back on at wake. Default on. */
    var powerSync: Boolean
        get() = sp.getBoolean(POWER_SYNC, true)
        set(v) = sp.edit().putBoolean(POWER_SYNC, v).apply()

    /** True while the light is off because *we* turned it off at standby, so wake knows to restore it. */
    var turnedOffByUs: Boolean
        get() = sp.getBoolean(TURNED_OFF_BY_US, false)
        // commit, not apply: this is written just before the TV may suspend.
        set(v) { sp.edit().putBoolean(TURNED_OFF_BY_US, v).commit() }

    /** `host` or `host:port` of the hub, or empty to find it automatically (DNS-SD). Set over adb. */
    var hubAddress: String
        get() = sp.getString(HUB_ADDRESS, "").orEmpty().trim()
        set(v) = sp.edit().putString(HUB_ADDRESS, v.trim()).apply()

    /** Button bindings. Until the user saves some, [Keys.DEFAULT_BINDINGS]. */
    fun bindings(): Map<Int, Binding> =
        sp.getString(BINDINGS, null)?.let(BindingsCodec::decode) ?: Keys.DEFAULT_BINDINGS

    /** Saves a binding (or removes it with null). Returns why it was refused, or null when saved. */
    fun setBinding(keyCode: Int, binding: Binding?): String? {
        if (keyCode in Keys.RESERVED) return "The arrows, OK, Back, Home and Power can't be used"
        val all = bindings().toMutableMap()
        if (binding == null) all.remove(keyCode) else all[keyCode] = binding
        if (all.size > BindingsCodec.MAX) return "At most ${BindingsCodec.MAX} buttons can be used"
        sp.edit().putString(BINDINGS, BindingsCodec.encode(all)).apply()
        return null
    }

    // --- In-app updates ---

    // TEMP(private-repo): GitHub token for reading a private repo's releases. Set from adb only; nothing
    // returns its value. Remove with the rest of the TEMP(private-repo) code (see README).
    var updateToken: String?
        get() = sp.getString("update_token", null)?.takeIf { it.isNotBlank() } // TEMP(private-repo)
        set(v) { sp.edit().putString("update_token", v?.trim()?.takeIf { it.isNotEmpty() }).apply() } // TEMP(private-repo)

    /** Epoch millis of the last finished update check (background or manual); 0 when never. */
    var updateLastCheckMs: Long
        get() = sp.getLong("update_last_check_ms", 0L)
        set(v) = sp.edit().putLong("update_last_check_ms", v).apply()

    /** Version code of the newest release the on-screen "update available" notice was shown for. */
    var updateNoticeCode: Int
        get() = sp.getInt("update_notice_code", 0)
        set(v) = sp.edit().putInt("update_notice_code", v).apply()

    companion object {
        const val POWER_SYNC = "power_sync"
        const val HUB_ADDRESS = "hub_address"
        const val BINDINGS = "bindings"
        private const val TURNED_OFF_BY_US = "turned_off_by_us"
    }
}
