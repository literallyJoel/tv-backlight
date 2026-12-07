package io.github.literallyjoel.tvbacklight

import io.github.literallyjoel.tvbacklight.hub.HubState
import io.github.literallyjoel.tvbacklight.ui.Dir
import io.github.literallyjoel.tvbacklight.ui.LightControls
import io.github.literallyjoel.tvbacklight.ui.LightText
import io.github.literallyjoel.tvbacklight.ui.PANEL_WIDTH_DP
import io.github.literallyjoel.tvbacklight.ui.SwatchNav
import io.github.literallyjoel.tvbacklight.ui.SwatchNav.Move
import io.github.literallyjoel.tvbacklight.ui.SwatchSizing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelLogicTest {
    private val count = 18

    private fun go(i: Int, d: Dir) = SwatchNav.move(i, d, count)

    @Test fun swatchesMoveAlongRowsAndColumns() {
        assertEquals(Move.To(1), go(0, Dir.RIGHT))
        assertEquals(Move.To(7), go(6, Dir.RIGHT))
        assertEquals(Move.To(6), go(0, Dir.DOWN))
        assertEquals(Move.To(12), go(6, Dir.DOWN))
        assertEquals(Move.To(0), go(6, Dir.UP))
        assertEquals(Move.To(8), go(9, Dir.LEFT))
    }

    @Test fun swatchesStayAtSideAndBottomEdges() {
        for (i in 0 until count) {
            if (i % 6 == 0) assertEquals(Move.Stay, go(i, Dir.LEFT))
            if (i % 6 == 5) assertEquals(Move.Stay, go(i, Dir.RIGHT))
            if (i >= 12) assertEquals(Move.Stay, go(i, Dir.DOWN))
        }
    }

    @Test fun upFromWhitesReturnsToControlsAbove() {
        for (i in 0..2) assertEquals(Move.ToPill, go(i, Dir.UP))
        for (i in 3..5) assertEquals(Move.ToLastTile, go(i, Dir.UP))
    }

    @Test fun fullWidthSwatchesFitThePanel() {
        val available = PANEL_WIDTH_DP - 2f * LightControls.SIDE_PAD_DP
        val fit = SwatchSizing.fit(available)
        assertTrue(fit.sizeDp >= 44f)
        assertTrue(fit.sizeDp * 6 + fit.gapDp * 5 <= available)
    }

    @Test fun swatchesKeepTheirIdealSizeWhenThereIsRoom() {
        val fit = SwatchSizing.fit(336f)
        assertEquals(46f, fit.sizeDp, 0.01f)
        assertEquals(12f, fit.gapDp, 0.01f)
    }

    @Test fun swatchesShrinkOnANarrowerSheet() {
        val tight = SwatchSizing.fit(248f)
        assertTrue(tight.sizeDp < 46f)
        assertTrue(tight.gapDp < 12f)
        assertTrue(tight.gapDp >= 8f)
        assertTrue(tight.sizeDp * 6 + tight.gapDp * 5 <= 248.01f)
        val slightlyNarrow = SwatchSizing.fit(300f)
        assertEquals(12f, slightlyNarrow.gapDp, 0.01f) // size gives way before the gap does
        assertTrue(slightlyNarrow.sizeDp in 36.8f..46f)
    }

    private fun white(k: Int) = HubState(on = true, brightness = 50, rgb = 0, kelvin = k)
    private fun colour(rgb: Int) = HubState(on = true, brightness = 50, rgb = rgb, kelvin = 0)

    @Test fun whitesAreNamedByTheNearestKelvin() {
        assertEquals("Warm white", LightText.whiteName(2700))
        assertEquals("Warm white", LightText.whiteName(2600))
        assertEquals("Candlelight", LightText.whiteName(1800))
        assertEquals("Soft white", LightText.whiteName(3200))
        assertEquals("Daylight", LightText.whiteName(5200))
        assertEquals("Cool white", LightText.whiteName(9000))
    }

    @Test fun coloursAreNamedByTheNearestHue() {
        assertEquals("Red", LightText.hueName(0xFF0000))
        assertEquals("Red", LightText.hueName(0xFF2010))
        assertEquals("Blue", LightText.hueName(0x0000FF))
        assertEquals("Green", LightText.hueName(0x00FF00))
        assertEquals("White", LightText.hueName(0xFFFFFE))
    }

    @Test fun subtitleFollowsTheState() {
        assertEquals("On · Warm white", LightText.subtitle(true, white(2700)))
        assertEquals("On · Red", LightText.subtitle(true, colour(0xFF0000)))
        assertEquals("Off", LightText.subtitle(true, white(2700).copy(on = false)))
        assertEquals("Can't reach the hub · retrying", LightText.subtitle(false, white(2700)))
        assertEquals("Can't reach the hub · retrying", LightText.subtitle(false, null))
        assertEquals("Waiting for the light", LightText.subtitle(true, null))
    }

    @Test fun tileValues() {
        assertEquals("ON · 26%", LightText.powerValue(true, 26))
        assertEquals("OFF", LightText.powerValue(false, 26))
        assertEquals("ON", LightText.onOff(true))
        assertEquals("OFF", LightText.sleepValue(null))
        assertEquals("30 MIN LEFT", LightText.sleepValue(30))
    }

    @Test fun hubChipShowsTheHostWithoutItsPort() {
        assertEquals("192.168.1.20", LightText.hubHost("192.168.1.20:8080"))
        assertEquals("[fe80::1]", LightText.hubHost("[fe80::1]:8080"))
        assertEquals("zigpi", LightText.hubHost(null))
        assertEquals("zigpi", LightText.hubHost(" "))
    }
}
