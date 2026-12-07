package io.github.literallyjoel.tvbacklight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerTest {
    private val minute = 60_000L

    @Test fun cyclingWalksTheOptionsAndWrapsToOff() {
        val t = SleepTimer()
        assertEquals(listOf(15, 30, 60, 90, 0, 15), List(6) { t.cycle(0) })
    }

    @Test fun nextHandlesUnknownValues() {
        assertEquals(0, SleepTimer.next(45))
        assertEquals(15, SleepTimer.next(0))
    }

    @Test fun offHasNoDeadline() {
        val t = SleepTimer()
        assertNull(t.remainingMs(0))
        assertNull(t.remainingMinutes(0))
        assertFalse(t.consumeIfDue(10 * minute))
    }

    @Test fun startingCountsDownFromThatMoment() {
        val t = SleepTimer()
        t.start(30, nowMs = 5_000)
        assertEquals(30 * minute, t.remainingMs(5_000))
        assertEquals(29 * minute, t.remainingMs(5_000 + minute))
        assertEquals(30, t.remainingMinutes(5_000))
    }

    @Test fun remainingMinutesRoundUpSoTheLastMinuteIsNeverZero() {
        val t = SleepTimer()
        t.start(15, 0)
        assertEquals(15, t.remainingMinutes(1))
        assertEquals(1, t.remainingMinutes(15 * minute - 1))
        val half = SleepTimer().also { it.start(30, 0) }
        assertEquals(24, half.remainingMinutes(6 * minute + 30_000)) // 23.5 min left
        assertEquals(23, half.remainingMinutes(7 * minute))
        assertEquals(0, t.remainingMinutes(15 * minute))
    }

    @Test fun firesExactlyOnceAtTheDeadline() {
        val t = SleepTimer()
        t.start(15, 0)
        assertFalse(t.consumeIfDue(15 * minute - 1))
        assertTrue(t.consumeIfDue(15 * minute))
        assertFalse(t.consumeIfDue(16 * minute)) // already used
        assertEquals(0, t.minutes)
        assertNull(t.remainingMs(16 * minute))
    }

    @Test fun cancelStopsIt() {
        val t = SleepTimer()
        t.start(60, 0); t.cancel()
        assertEquals(0, t.minutes)
        assertFalse(t.consumeIfDue(2 * 60 * minute))
    }

    @Test fun choosingAgainRestartsTheCountdown() {
        val t = SleepTimer()
        t.start(15, 0)
        t.cycle(10 * minute) // 15 -> 30, counted from minute 10
        assertEquals(30 * minute, t.remainingMs(10 * minute))
    }
}
