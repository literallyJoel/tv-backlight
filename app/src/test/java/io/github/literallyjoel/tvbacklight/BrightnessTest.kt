package io.github.literallyjoel.tvbacklight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrightnessTest {
    @Test fun stepsMoveBetweenNamedLevelsAndStopAtTheEnds() {
        assertEquals(10, Brightness.step(5, +1))
        assertEquals(30, Brightness.step(25, +1))
        assertEquals(100, Brightness.step(100, +1))
        assertEquals(5, Brightness.step(10, -1))
        assertEquals(1, Brightness.step(1, -1))
        assertEquals(60, Brightness.step(65, -1))
    }

    @Test fun cycleWalksDownAndWrapsToFull() {
        assertEquals(60, Brightness.cycle(100))
        assertEquals(30, Brightness.cycle(60))
        assertEquals(10, Brightness.cycle(30))
        assertEquals(100, Brightness.cycle(10))
        assertEquals(100, Brightness.cycle(1))
    }

    @Test fun cycleIgnoresAFewPercentOfDrift() {
        assertEquals(30, Brightness.cycle(61)) // 61% counts as "at 60"
    }

    @Test fun slideStepsAlongTheFivePercentGrid() {
        assertEquals(35, Brightness.slide(30, +1))
        assertEquals(25, Brightness.slide(30, -1))
        assertEquals(40, Brightness.slide(30, +1, step = 10))
        assertEquals(20, Brightness.slide(30, -1, step = 10))
    }

    @Test fun slideFromOffTheGridLandsOnItInThePressedDirection() {
        assertEquals(30, Brightness.slide(26, +1))
        assertEquals(25, Brightness.slide(26, -1))
        assertEquals(30, Brightness.slide(29, +1, step = 10))
        assertEquals(25, Brightness.slide(29, -1, step = 10))
    }

    @Test fun slideStaysWithinOneToAHundred() {
        assertEquals(5, Brightness.slide(1, +1))
        assertEquals(1, Brightness.slide(5, -1))
        assertEquals(1, Brightness.slide(1, -1))
        assertEquals(100, Brightness.slide(100, +1, step = 10))
        for (current in 1..100) for (step in listOf(5, 10)) {
            assertTrue(Brightness.slide(current, +1, step) in current..100)
            assertTrue(Brightness.slide(current, -1, step) in 1..current)
        }
    }
}
