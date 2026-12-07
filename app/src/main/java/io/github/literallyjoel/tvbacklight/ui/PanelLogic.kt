package io.github.literallyjoel.tvbacklight.ui

import io.github.literallyjoel.tvbacklight.Colours
import io.github.literallyjoel.tvbacklight.hub.HubState
import kotlin.math.abs

/** The four D-pad directions, so the navigation maths below needs no Android types. */
enum class Dir { LEFT, RIGHT, UP, DOWN }

/**
 * Where a D-pad press goes on the panel's swatch grid: whites on row 0, hues on rows 1 and 2, six columns,
 * numbered row by row. Pure, so the grid's behaviour is unit tested; [LightControls] turns it into focus ids.
 */
object SwatchNav {
    const val COLS = 6

    sealed interface Move {
        /** Focus another swatch. */
        data class To(val index: Int) : Move
        /** Above the left half of the whites: back to brightness. */
        data object ToPill : Move
        /** Above the right half of the whites: back to the bottom tile. */
        data object ToLastTile : Move
        /** At an edge with nowhere to go: stay put (and swallow the press). */
        data object Stay : Move
    }

    fun move(index: Int, dir: Dir, count: Int, cols: Int = COLS): Move {
        val col = index % cols
        val row = index / cols
        val lastRow = (count - 1) / cols
        return when (dir) {
            Dir.LEFT -> if (col == 0) Move.Stay else Move.To(index - 1)
            Dir.RIGHT -> if (col == cols - 1 || index + 1 >= count) Move.Stay else Move.To(index + 1)
            Dir.UP -> if (row == 0) {
                if (col < cols / 2) Move.ToPill else Move.ToLastTile
            } else Move.To(index - cols)
            Dir.DOWN -> if (row >= lastRow || index + cols >= count) Move.Stay else Move.To(index + cols)
        }
    }
}

/** How big swatches are, and how far apart, in a row that has [fit] dp to fit [SwatchNav.COLS] of them. */
object SwatchSizing {
    const val IDEAL_DP = 46f
    private val GAPS = listOf(12f, 10f, 8f)

    data class Fit(val sizeDp: Float, val gapDp: Float)

    /**
     * 46 dp swatches 12 dp apart when there is room. When the sheet is narrower the swatches shrink first, then
     * the gaps, down to 8 dp (a selected swatch's ring needs that much room).
     */
    fun fit(availDp: Float, cols: Int = SwatchNav.COLS): Fit {
        for (gap in GAPS) {
            val size = (availDp - gap * (cols - 1)) / cols
            if (size >= IDEAL_DP * 0.8f || gap == GAPS.last()) return Fit(minOf(size, IDEAL_DP).coerceAtLeast(0f), gap)
        }
        error("unreachable")
    }
}

/** The words the panel shows about the light. */
object LightText {
    /** "Warm white", "Daylight"…: the nearest named white, compared in mireds, as people see whites. */
    fun whiteName(kelvin: Int): String {
        val mired = 1_000_000.0 / kelvin.coerceAtLeast(1000)
        val i = Colours.WHITES.indices.minByOrNull { abs(1_000_000.0 / Colours.WHITES[it] - mired) } ?: 0
        return when (val n = Colours.WHITE_NAMES[i]) {
            "Candle" -> "Candlelight"
            "Day" -> "Daylight"
            else -> "$n white"
        }
    }

    /** The nearest of the twelve hue names; "White" for a colour with almost no saturation. */
    fun hueName(rgb: Int): String {
        val (h, s, _) = Colours.rgbToHsv(rgb)
        if (s < 0.12f) return "White"
        return Colours.HUE_NAMES[((h / 30f) + 0.5f).toInt() % Colours.HUE_NAMES.size]
    }

    fun colourName(s: HubState): String = if (s.isWhite) whiteName(s.kelvin) else hueName(s.rgb)

    /** The header's second line. */
    fun subtitle(connected: Boolean, state: HubState?): String = when {
        !connected -> "Can't reach the hub · retrying"
        state == null -> "Waiting for the light"
        state.on -> "On · ${colourName(state)}"
        else -> "Off"
    }

    fun powerValue(on: Boolean, brightness: Int) = if (on) "ON · $brightness%" else "OFF"

    fun onOff(on: Boolean) = if (on) "ON" else "OFF"

    /** "30 MIN LEFT" while a sleep timer runs, "OFF" otherwise. */
    fun sleepValue(remainingMinutes: Int?) = if (remainingMinutes == null) "OFF" else "$remainingMinutes MIN LEFT"

    /** The host to show on the hub chip: the address without its port, or the hub's usual name when none is known yet. */
    fun hubHost(hostPort: String?): String {
        val h = hostPort?.takeIf { it.isNotBlank() } ?: return "zigpi"
        return when {
            h.startsWith("[") -> h.substringBefore(']') + "]"
            h.count { it == ':' } == 1 -> h.substringBefore(':')
            else -> h
        }
    }
}
