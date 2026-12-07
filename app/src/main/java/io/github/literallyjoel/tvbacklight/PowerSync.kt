package io.github.literallyjoel.tvbacklight

/**
 * Turning the light off and on with the TV, as pure decisions. The one rule that matters: only switch the
 * light back on at wake if *we* switched it off at standby. If it was already off (the user turned it off,
 * or Google Home did), waking the TV must leave it off. The flag survives a service restart through [persist].
 */
class PowerSync(initialTurnedOff: Boolean = false, private val persist: (Boolean) -> Unit = {}) {
    var turnedOffByUs = initialTurnedOff
        private set

    private fun remember(v: Boolean) {
        if (turnedOffByUs == v) return
        turnedOffByUs = v
        persist(v)
    }

    /**
     * The screen went off. [enabled] is the user's setting and [lightOn] whether the light is known to be on.
     * Returns true when the caller should send "off"; it is then remembered so that wake restores it.
     */
    fun onScreenOff(enabled: Boolean, lightOn: Boolean): Boolean {
        val turnOff = enabled && lightOn
        remember(turnOff)
        return turnOff
    }

    /**
     * The light was reported on while the screen was off: somebody (Google Home, the Govee app) took over,
     * so wake no longer owes a restore. If they then turn it off again, it stays off at wake.
     */
    fun onLightOnDuringStandby() = remember(false)

    /**
     * The screen came on. Returns true when the caller should send "on" (we turned it off, and nothing since has said otherwise).
     * It is restored even if the setting was switched off in between: we owe the user their light back.
     */
    fun onScreenOn(): Boolean {
        val turnOn = turnedOffByUs
        remember(false)
        return turnOn
    }
}
