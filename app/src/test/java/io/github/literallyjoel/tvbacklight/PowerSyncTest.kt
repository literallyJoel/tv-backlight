package io.github.literallyjoel.tvbacklight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerSyncTest {

    @Test fun standbyTurnsAnOnLightOffAndWakeTurnsItBackOn() {
        val p = PowerSync()
        assertTrue(p.onScreenOff(enabled = true, lightOn = true))
        assertTrue(p.onScreenOn())
    }

    @Test fun aLightThatWasAlreadyOffStaysOffAtWake() {
        // Turned off by the user or by Google Home before standby: wake must not switch it on.
        val p = PowerSync()
        assertFalse(p.onScreenOff(enabled = true, lightOn = false))
        assertFalse(p.onScreenOn())
    }

    @Test fun nothingHappensWhenThePowerOptionIsOff() {
        val p = PowerSync()
        assertFalse(p.onScreenOff(enabled = false, lightOn = true))
        assertFalse(p.onScreenOn())
    }

    @Test fun wakeRestoresOnlyOncePerStandby() {
        val p = PowerSync()
        p.onScreenOff(true, true)
        assertTrue(p.onScreenOn())
        assertFalse(p.onScreenOn()) // a second screen-on without a standby does nothing
    }

    @Test fun aLaterStandbyForgetsAnEarlierOne() {
        val p = PowerSync()
        p.onScreenOff(true, true)
        // woke without us seeing it, then standby again with the light off (e.g. turned off meanwhile)
        assertFalse(p.onScreenOff(true, false))
        assertFalse(p.onScreenOn())
    }

    @Test fun theFlagIsPersistedAndSurvivesARestart() {
        val saved = ArrayList<Boolean>()
        val p = PowerSync(false) { saved += it }
        p.onScreenOff(true, true)
        assertEquals(listOf(true), saved)
        val afterRestart = PowerSync(initialTurnedOff = true) { saved += it }
        assertTrue(afterRestart.onScreenOn())
        assertEquals(listOf(true, false), saved)
    }

    @Test fun unchangedStateIsNotRewritten() {
        val saved = ArrayList<Boolean>()
        val p = PowerSync(false) { saved += it }
        p.onScreenOff(true, false); p.onScreenOn(); p.onScreenOff(false, true)
        assertEquals(emptyList<Boolean>(), saved)
    }

    @Test fun someoneElseTurningItOnDuringStandbyCancelsTheRestore() {
        // Off at standby, then on and off again from Google Home: the last word was "off", so wake leaves it.
        val p = PowerSync()
        assertTrue(p.onScreenOff(enabled = true, lightOn = true))
        p.onLightOnDuringStandby()
        assertFalse(p.onScreenOn())
    }
}
