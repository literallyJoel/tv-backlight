package io.github.literallyjoel.tvbacklight

/**
 * The sleep timer's arithmetic, with the clock passed in so it is testable. The user cycles through
 * [OPTIONS]; choosing one starts the countdown from that moment, and when it runs out the light goes off.
 * Scheduling the wake-up is the caller's job ([Backlight]).
 */
class SleepTimer {
    /** The chosen duration in minutes; 0 is off. Resets to 0 when the timer fires or is cancelled. */
    var minutes = 0
        private set
    private var deadlineMs: Long? = null

    fun start(minutes: Int, nowMs: Long) {
        this.minutes = minutes.coerceAtLeast(0)
        deadlineMs = if (this.minutes == 0) null else nowMs + this.minutes * 60_000L
    }

    /** Moves to the next option (Off → 15 → 30 → 60 → 90 → Off) and starts it from [nowMs]. */
    fun cycle(nowMs: Long): Int = next(minutes).also { start(it, nowMs) }

    fun cancel() = start(0, 0L)

    /** Milliseconds left, or null when no timer is running. */
    fun remainingMs(nowMs: Long): Long? = deadlineMs?.let { (it - nowMs).coerceAtLeast(0L) }

    /** Whole minutes left, rounded up so the last minute shows "1 min", never "0 min"; null when off. */
    fun remainingMinutes(nowMs: Long): Int? = remainingMs(nowMs)?.let { ((it + 59_999L) / 60_000L).toInt() }

    /** If the deadline has passed, ends the timer and returns true (exactly once). */
    fun consumeIfDue(nowMs: Long): Boolean {
        val left = remainingMs(nowMs) ?: return false
        if (left > 0L) return false
        cancel()
        return true
    }

    companion object {
        val OPTIONS = listOf(0, 15, 30, 60, 90)

        /** The option after [current], wrapping to Off after the last; a value that isn't an option goes to Off. */
        fun next(current: Int): Int = OPTIONS.getOrNull(OPTIONS.indexOf(current) + 1) ?: OPTIONS.first()
    }
}
