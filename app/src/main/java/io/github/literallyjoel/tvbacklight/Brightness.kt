package io.github.literallyjoel.tvbacklight

/**
 * How brightness moves. A remote button press steps between named levels (fine near the dim end, where the eye
 * is most sensitive), "cycle" walks down a short list and wraps, and the panel's pill moves on a 5% grid.
 */
object Brightness {
    private val STEPS = listOf(1, 5, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100)
    private val CYCLE_LEVELS = listOf(100, 60, 30, 10)

    /** The next level up ([direction] > 0) or down from [current]; stays put at either end. */
    fun step(current: Int, direction: Int): Int =
        if (direction > 0) STEPS.firstOrNull { it > current } ?: STEPS.last()
        else STEPS.lastOrNull { it < current } ?: STEPS.first()

    /** The next lower cycle level, or the top one after the lowest. A little slack stops 61% reading as "already 60". */
    fun cycle(current: Int): Int = CYCLE_LEVELS.firstOrNull { it < current - 2 } ?: CYCLE_LEVELS.first()

    /**
     * The panel's next level up ([direction] > 0) or down: [step] (5 or 10) along the 5% grid, or, from a level
     * off the grid, just onto it in that direction. Never below 1 or above 100.
     */
    fun slide(current: Int, direction: Int, step: Int = 5): Int {
        val offGrid = current % 5
        val target = when {
            offGrid == 0 -> current + direction * step
            direction > 0 -> current + 5 - offGrid
            else -> current - offGrid
        }
        return target.coerceIn(1, 100)
    }
}
