package io.github.literallyjoel.tvbacklight

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Colour maths for the controls: the swatches offered, which one matches what the light is showing,
 * and the soft tint the panel takes from the light (as Google Home tints a light's tile). Plain Kotlin so it is unit tested.
 */
object Colours {
    /** Twelve hues around the wheel at full saturation, starting at red. */
    val HUES: List<Int> = List(12) { hsvToRgb(it * 30f, 1f, 1f) }
    val HUE_NAMES = listOf("Red", "Orange", "Yellow", "Lime", "Green", "Mint", "Cyan", "Sky", "Blue", "Violet", "Magenta", "Rose")

    /** The whites offered, in kelvin, warm to cool. */
    val WHITES = listOf(2200, 2700, 3000, 4000, 5000, 6500)
    val WHITE_NAMES = listOf("Candle", "Warm", "Soft", "Neutral", "Day", "Cool")

    /** Rough black-body colour of a white (Tanner Helland's approximation), for swatches and the tint. */
    fun kelvinToRgb(kelvin: Int): Int {
        val t = kelvin / 100.0
        val r = if (t <= 66) 255.0 else 329.698727446 * (t - 60).pow(-0.1332047592)
        val g = if (t <= 66) 99.4708025861 * Math.log(t) - 161.1195681661 else 288.1221695283 * (t - 60).pow(-0.0755148492)
        val b = when {
            t >= 66 -> 255.0
            t <= 19 -> 0.0
            else -> 138.5177312231 * Math.log(t - 10) - 305.0447927307
        }
        fun c(v: Double) = v.coerceIn(0.0, 255.0).toInt()
        return (c(r) shl 16) or (c(g) shl 8) or c(b)
    }

    /** [h] in degrees, [s] and [v] in 0..1. */
    fun hsvToRgb(h: Float, s: Float, v: Float): Int {
        val sector = (((h % 360f) + 360f) % 360f) / 60f
        val c = v * s
        val x = c * (1f - abs(sector % 2f - 1f))
        val (r, g, b) = when (sector.toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val m = v - c
        fun ch(f: Float) = ((f + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    /** Hue in degrees, saturation and value in 0..1. */
    fun rgbToHsv(rgb: Int): FloatArray {
        val r = (rgb shr 16 and 0xFF) / 255f
        val g = (rgb shr 8 and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        val d = hi - lo
        val h = when {
            d == 0f -> 0f
            hi == r -> 60f * (((g - b) / d) % 6f)
            hi == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return floatArrayOf((h + 360f) % 360f, if (hi == 0f) 0f else d / hi, hi)
    }

    /** WCAG relative luminance, 0 (black) to 1 (white). */
    fun luminance(rgb: Int): Double {
        fun lin(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin(rgb shr 16 and 0xFF) + 0.7152 * lin(rgb shr 8 and 0xFF) + 0.0722 * lin(rgb and 0xFF)
    }

    /**
     * The tint the panel takes from the light's colour: the same hue, softened to a pastel bright enough
     * for dark text, so a blue light gives periwinkle, not navy. Always has [luminance] of at least [MIN_TINT_LUMINANCE].
     */
    fun tint(rgb: Int): Int {
        val (h, s0, _) = rgbToHsv(rgb)
        var s = min(s0, 0.62f)
        var out = hsvToRgb(h, s, 0.93f)
        while (luminance(out) < MIN_TINT_LUMINANCE && s > 0.05f) {
            s -= 0.04f
            out = hsvToRgb(h, max(s, 0f), 0.93f)
        }
        return 0xFF000000.toInt() or out // a drawable colour: without the alpha byte it is fully transparent
    }

    const val MIN_TINT_LUMINANCE = 0.4

    /** The [HUES] index the light's colour is showing, or null for a colour that is none of them (or a pale one). */
    fun matchHue(rgb: Int): Int? {
        val (h, s, _) = rgbToHsv(rgb)
        if (s < 0.5f) return null
        val index = ((h / 30f) + 0.5f).toInt() % HUES.size
        val distance = abs(((h - index * 30f + 540f) % 360f) - 180f)
        return index.takeIf { distance <= HUE_TOLERANCE_DEG }
    }

    /** The [WHITES] index a white is showing, compared in mireds (how whites are perceived), or null. */
    fun matchWhite(kelvin: Int): Int? {
        if (kelvin <= 0) return null
        val mired = 1_000_000.0 / kelvin
        val best = WHITES.indices.minByOrNull { abs(1_000_000.0 / WHITES[it] - mired) } ?: return null
        return best.takeIf { abs(1_000_000.0 / WHITES[best] - mired) <= WHITE_TOLERANCE_MIRED }
    }

    /** Less than the 15° halfway point between swatches, so a hue between two swatches shows neither as selected. */
    private const val HUE_TOLERANCE_DEG = 10f
    private const val WHITE_TOLERANCE_MIRED = 15.0
}
