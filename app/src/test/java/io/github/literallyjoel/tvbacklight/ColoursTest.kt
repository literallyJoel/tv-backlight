package io.github.literallyjoel.tvbacklight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColoursTest {

    @Test fun twelveHuesStartAtRedAndGoAroundTheWheel() {
        assertEquals(12, Colours.HUES.size)
        assertEquals(0xFF0000, Colours.HUES[0])
        assertEquals(0xFFFF00, Colours.HUES[2])
        assertEquals(0x00FF00, Colours.HUES[4])
        assertEquals(0x00FFFF, Colours.HUES[6])
        assertEquals(0x0000FF, Colours.HUES[8])
        assertEquals(Colours.HUE_NAMES.size, Colours.HUES.size)
        assertEquals(Colours.WHITE_NAMES.size, Colours.WHITES.size)
    }

    @Test fun rgbToHsvInvertsHsvToRgb() {
        for (h in 0 until 360 step 15) {
            val back = Colours.rgbToHsv(Colours.hsvToRgb(h.toFloat(), 1f, 1f))
            assertEquals(h.toFloat(), back[0], 1.5f)
        }
    }

    @Test fun matchingAHueToleratesTheHubsRounding() {
        assertEquals(0, Colours.matchHue(0xFF0000))
        assertEquals(8, Colours.matchHue(0x0A14FF)) // blue, slightly off
        assertEquals(0, Colours.matchHue(0xFF0A00)) // red, a few degrees round the wheel
        assertEquals(0, Colours.matchHue(Colours.hsvToRgb(355f, 1f, 1f))) // wraps past 360
    }

    @Test fun inBetweenAndPaleColoursMatchNoSwatch() {
        assertNull(Colours.matchHue(Colours.hsvToRgb(45f, 1f, 1f))) // halfway between orange and yellow
        assertNull(Colours.matchHue(0xFFEEEE)) // nearly white
        assertNull(Colours.matchHue(0x000000))
    }

    @Test fun matchingAWhiteUsesMiredsAndTheHubsOddKelvins() {
        assertEquals(1, Colours.matchWhite(2703)) // the hub's 2700 via mireds
        assertEquals(0, Colours.matchWhite(2200))
        assertEquals(5, Colours.matchWhite(6500))
        assertNull(Colours.matchWhite(0))
        assertNull(Colours.matchWhite(3500)) // between swatches
    }

    @Test fun warmWhiteIsOrangeAndColdWhiteIsBlueish() {
        val warm = Colours.kelvinToRgb(2200)
        val cool = Colours.kelvinToRgb(6500)
        assertTrue((warm shr 16 and 0xFF) > (warm and 0xFF) + 100) // red far above blue
        assertTrue((cool and 0xFF) > (warm and 0xFF) + 100)       // far more blue than the warm one
    }

    @Test fun theTintIsAlwaysBrightEnoughForDarkText() {
        for (rgb in Colours.HUES + Colours.WHITES.map { Colours.kelvinToRgb(it) } + listOf(0x000000, 0x0000FF, 0x101010, 0xFFFFFF)) {
            assertTrue("tint of %06X".format(rgb), Colours.luminance(Colours.tint(rgb)) >= Colours.MIN_TINT_LUMINANCE)
        }
    }

    @Test fun theTintKeepsTheHue() {
        val blue = Colours.rgbToHsv(Colours.tint(0x0000FF))[0]
        assertEquals(240f, blue, 3f)
    }
}
