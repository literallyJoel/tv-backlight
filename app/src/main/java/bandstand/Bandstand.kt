// Bandstand: generated from src/palette.mjs in the bandstand repo. Do not edit by hand.
package bandstand

import android.content.Context
import android.graphics.Typeface

/**
 * The Bandstand palette for Android views drawn in code. All colours are opaque ARGB ints.
 *
 * [Dark] and [Light] hold the same tokens. Their names are Stack Orchestrator's CSS variables in
 * SCREAMING_CASE (`--card-foreground` is CARD_FOREGROUND), so designs translate one to one.
 * The look: outlined cards (1.5dp [Dark.OUTLINE]), hard offset shadows (3dp, no blur, [Dark.SHADOW]),
 * the four [bands] as a stripe along the top of a hero card, and band-coloured fills with [Ink.INK] text.
 */
object Bandstand {
    /** Corner radius of controls. Cards use this plus 4dp. */
    const val RADIUS_DP: Float = 10.4f

    /** Dark mode. */
    object Dark {
        /** Page background. */
        const val BACKGROUND: Int = 0xFF251B2B.toInt()
        const val FOREGROUND: Int = 0xFFFAEACD.toInt()
        /** Raised panels and cards. */
        const val CARD: Int = 0xFF35263B.toInt()
        const val CARD_FOREGROUND: Int = 0xFFFAEACD.toInt()
        /** Menus, dialogs and anything floating above cards. */
        const val POPOVER: Int = 0xFF3E2C42.toInt()
        const val POPOVER_FOREGROUND: Int = 0xFFFAEACD.toInt()
        /** The main action colour (orange). Text on it uses PRIMARY_FOREGROUND. */
        const val PRIMARY: Int = 0xFFFF9862.toInt()
        const val PRIMARY_FOREGROUND: Int = 0xFF311B2B.toInt()
        const val SECONDARY: Int = 0xFFEBC069.toInt()
        const val SECONDARY_FOREGROUND: Int = 0xFF311D2A.toInt()
        /** Hover and quiet fills. */
        const val MUTED: Int = 0xFF43324B.toInt()
        const val MUTED_FOREGROUND: Int = 0xFFD4BED4.toInt()
        /** Selected items (plum in dark, blush in light). */
        const val ACCENT: Int = 0xFF674256.toInt()
        const val ACCENT_FOREGROUND: Int = 0xFFFFF0DB.toInt()
        const val DESTRUCTIVE: Int = 0xFFFFA59E.toInt()
        const val BORDER: Int = 0xFFB19AB1.toInt()
        /** Graph-paper lines: draw at about 23% alpha, every 24dp. */
        const val GRID_LINE: Int = 0xFF8D7391.toInt()
        const val INPUT: Int = 0xFF95738D.toInt()
        const val RING: Int = 0xFFF9BF83.toInt()
        /** The 1.5dp outline around cards and controls. */
        const val OUTLINE: Int = 0xFFD4B5CD.toInt()
        /** Hard offset shadow, drawn 3dp right and down, with no blur. */
        const val SHADOW: Int = 0xFF150E1B.toInt()
        const val LINK: Int = 0xFFFFAD94.toInt()
        /** Header band at the top of a card. */
        const val HERO: Int = 0xFF472C42.toInt()
        /** An alternative quiet panel. */
        const val PANEL_ALT: Int = 0xFF453A46.toInt()
        /** Band colour. Use as a fill with Ink.INK on top. */
        const val SUN: Int = 0xFFEEBC64.toInt()
        /** Band colour. Use as a fill with Ink.INK on top. */
        const val ORANGE: Int = 0xFFF18A65.toInt()
        /** Band colour. Use as a fill with Ink.INK on top. */
        const val PINK: Int = 0xFFDC91B0.toInt()
        /** Band colour. Use as a fill with Ink.INK on top. */
        const val TEAL: Int = 0xFF84C4B1.toInt()
        /** Accent fill, used like the band colours. */
        const val PURPLE: Int = 0xFFB69AD8.toInt()
        /** The dark instrument-panel surface, dark in both modes (terminals, live values). */
        const val READOUT: Int = 0xFF261C30.toInt()
        /** Text on READOUT. */
        const val READOUT_INK: Int = 0xFFFFEBCE.toInt()
        /** Success text. POSITIVE_FILL is its background. */
        const val POSITIVE: Int = 0xFFA8DDBB.toInt()
        const val POSITIVE_FILL: Int = 0xFF29473F.toInt()
    }

    /** Light mode. */
    object Light {
        /** Page background. */
        const val BACKGROUND: Int = 0xFFF8E9CC.toInt()
        const val FOREGROUND: Int = 0xFF332235.toInt()
        /** Raised panels and cards. */
        const val CARD: Int = 0xFFFFF6E4.toInt()
        const val CARD_FOREGROUND: Int = 0xFF332235.toInt()
        /** Menus, dialogs and anything floating above cards. */
        const val POPOVER: Int = 0xFFFFF4DC.toInt()
        const val POPOVER_FOREGROUND: Int = 0xFF332235.toInt()
        /** The main action colour (orange). Text on it uses PRIMARY_FOREGROUND. */
        const val PRIMARY: Int = 0xFFF47745.toInt()
        const val PRIMARY_FOREGROUND: Int = 0xFF2B1B28.toInt()
        const val SECONDARY: Int = 0xFFF7D172.toInt()
        const val SECONDARY_FOREGROUND: Int = 0xFF382532.toInt()
        /** Hover and quiet fills. */
        const val MUTED: Int = 0xFFECDFC4.toInt()
        const val MUTED_FOREGROUND: Int = 0xFF635063.toInt()
        /** Selected items (plum in dark, blush in light). */
        const val ACCENT: Int = 0xFFF5C0B8.toInt()
        const val ACCENT_FOREGROUND: Int = 0xFF382532.toInt()
        const val DESTRUCTIVE: Int = 0xFFA62D35.toInt()
        const val BORDER: Int = 0xFFB9A386.toInt()
        /** Graph-paper lines: draw at about 23% alpha, every 24dp. */
        const val GRID_LINE: Int = 0xFFB9A386.toInt()
        const val INPUT: Int = 0xFFAD947E.toInt()
        const val RING: Int = 0xFF6C365F.toInt()
        /** The 1.5dp outline around cards and controls. */
        const val OUTLINE: Int = 0xFF523647.toInt()
        /** Hard offset shadow, drawn 3dp right and down, with no blur. */
        const val SHADOW: Int = 0xFF78505E.toInt()
        const val LINK: Int = 0xFF9A342C.toInt()
        /** Header band at the top of a card. */
        const val HERO: Int = 0xFFF8D8AB.toInt()
        /** An alternative quiet panel. */
        const val PANEL_ALT: Int = 0xFFF1E3B1.toInt()
        /** Band colour. Use as a fill with Ink.INK on top. */
        const val SUN: Int = 0xFFF9BF54.toInt()
        /** Band colour. Use as a fill with Ink.INK on top. */
        const val ORANGE: Int = 0xFFEF7843.toInt()
        /** Band colour. Use as a fill with Ink.INK on top. */
        const val PINK: Int = 0xFFE99AAC.toInt()
        /** Band colour. Use as a fill with Ink.INK on top. */
        const val TEAL: Int = 0xFF7ABEB0.toInt()
        /** Accent fill, used like the band colours. */
        const val PURPLE: Int = 0xFFB9A0D9.toInt()
        /** The dark instrument-panel surface, dark in both modes (terminals, live values). */
        const val READOUT: Int = 0xFF3C2A42.toInt()
        /** Text on READOUT. */
        const val READOUT_INK: Int = 0xFFFFF0CF.toInt()
        /** Success text. POSITIVE_FILL is its background. */
        const val POSITIVE: Int = 0xFF226552.toInt()
        const val POSITIVE_FILL: Int = 0xFFD5E9D8.toInt()
    }

    /** Dark text and outline for anything on a band-coloured fill. The same in both modes. */
    object Ink {
        const val INK: Int = 0xFF311B2B.toInt()
        const val INK_OUTLINE: Int = 0xFF523647.toInt()
        const val INK_PAPER: Int = 0xFFFFF1D4.toInt()
    }

    /** The four colour bands, in stripe order: orange, sun, pink, teal. */
    fun bands(dark: Boolean = true): IntArray = if (dark) intArrayOf(Dark.ORANGE, Dark.SUN, Dark.PINK, Dark.TEAL) else intArrayOf(Light.ORANGE, Light.SUN, Light.PINK, Light.TEAL)

    /** [colour] with its alpha replaced, e.g. a see-through panel over video: withAlpha(Dark.CARD, 0.96f). */
    fun withAlpha(colour: Int, alpha: Float): Int = ((alpha.coerceIn(0f, 1f) * 255 + 0.5f).toInt() shl 24) or (colour and 0xFFFFFF)

    private val fonts = HashMap<String, Typeface>()

    /** Space Grotesk at [weight] (300..700), from assets/bandstand. Falls back to the system sans. */
    fun sans(ctx: Context, weight: Int = 400): Typeface = font("sans-$weight") {
        Typeface.Builder(ctx.assets, "bandstand/SpaceGrotesk-Variable.ttf")
            .setFontVariationSettings("'wght' ${weight.coerceIn(300, 700)}")
            .setWeight(weight.coerceIn(300, 700))
            .build()
    } ?: Typeface.create(Typeface.SANS_SERIF, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)

    /** Space Mono, regular or bold, from assets/bandstand. Falls back to the system monospace. */
    fun mono(ctx: Context, bold: Boolean = false): Typeface = font(if (bold) "mono-bold" else "mono") {
        Typeface.createFromAsset(ctx.assets, if (bold) "bandstand/SpaceMono-Bold.ttf" else "bandstand/SpaceMono-Regular.ttf")
    } ?: Typeface.create(Typeface.MONOSPACE, if (bold) Typeface.BOLD else Typeface.NORMAL)

    private fun font(key: String, load: () -> Typeface): Typeface? =
        synchronized(fonts) { fonts[key] ?: runCatching(load).getOrNull()?.also { fonts[key] = it } }
}
