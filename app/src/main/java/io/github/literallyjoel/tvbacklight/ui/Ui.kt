package io.github.literallyjoel.tvbacklight.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import bandstand.Bandstand

/**
 * Shared look for the panel, the settings screen and the on-screen pill: the Bandstand theme (dark), mapped to
 * roles. Colours come only from the generated `bandstand/Bandstand.kt`, never hand-picked. Everything is drawn in
 * code: no resources, no icon libraries.
 *
 * Cards are outlined (1.5 dp) with a hard 3 dp offset shadow ([card]). Focus matters most on a TV, so every
 * focusable thing gets the same treatment from [focusable]: a 3 dp RING outline 4 dp outside the item and a
 * slight, quick scale-up. The outline means focus never relies on colour alone.
 */
object Ui {
    const val SURFACE = Bandstand.Dark.BACKGROUND
    /** The side panel: the surface a touch see-through, so the video shows faintly behind it. */
    val PANEL = Bandstand.withAlpha(Bandstand.Dark.BACKGROUND, 0.96f)
    const val CONTAINER = Bandstand.Dark.CARD
    const val TEXT = Bandstand.Dark.FOREGROUND
    /** Secondary text. */
    const val TEXT_DIM = Bandstand.Dark.MUTED_FOREGROUND
    const val OUTLINE = Bandstand.Dark.OUTLINE
    const val PRIMARY = Bandstand.Dark.PRIMARY
    const val ON_PRIMARY = Bandstand.Dark.PRIMARY_FOREGROUND
    /** Text on a tinted (band-coloured or light-coloured) fill. */
    const val ON_TINT = Bandstand.Ink.INK
    /** The outline of a tinted fill. */
    const val INK_OUTLINE = Bandstand.Ink.INK_OUTLINE
    /** The focus outline. */
    const val FOCUS = Bandstand.Dark.RING
    /** A track with nothing to show: the light is off or the hub is away. */
    const val IDLE_FILL = Bandstand.Dark.MUTED
    const val SHADOW = Bandstand.Dark.SHADOW
    /** The dark instrument-panel box for live values, and its text. */
    const val READOUT = Bandstand.Dark.READOUT
    const val READOUT_INK = Bandstand.Dark.READOUT_INK
    const val POSITIVE = Bandstand.Dark.POSITIVE
    const val SUN = Bandstand.Dark.SUN
    const val TEAL = Bandstand.Dark.TEAL
    const val PINK = Bandstand.Dark.PINK

    /** Cards use the controls' radius plus 4 dp. */
    const val CARD_RADIUS_DP = Bandstand.RADIUS_DP + 4f
    const val BORDER_DP = 1.5f
    const val SHADOW_DP = 3f
    const val FOCUS_RING_DP = 3f
    const val FOCUS_GAP_DP = 4f

    private const val FOCUS_SCALE = 1.04f
    private const val FOCUS_MS = 120L

    fun dp(ctx: Context, v: Number): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    /** Like [dp] for fractional sizes (1.5 dp lines): float pixels. */
    fun dpf(ctx: Context, v: Number): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics)

    /** A line width of [v] dp that never rounds away to nothing on a low-density screen. */
    fun line(ctx: Context, v: Number = BORDER_DP): Int = Math.round(dpf(ctx, v)).coerceAtLeast(1)

    fun sans(ctx: Context, weight: Int = 500): Typeface = Bandstand.sans(ctx, weight)
    fun mono(ctx: Context, bold: Boolean = false): Typeface = Bandstand.mono(ctx, bold)

    /**
     * A card background: a [fill] rounded rectangle with a 1.5 dp [border], over a hard SHADOW copy offset 3 dp
     * down and right (no blur). The shadow lives in the drawable's right and bottom 3 dp, so the view that uses
     * this must leave that much padding ([cardPadding]).
     */
    fun card(ctx: Context, fill: Int, border: Int = OUTLINE, radiusDp: Number = CARD_RADIUS_DP): Drawable {
        val r = dpf(ctx, radiusDp)
        val s = dp(ctx, SHADOW_DP)
        val shadow = GradientDrawable().apply { setColor(SHADOW); cornerRadius = r }
        val face = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = r
            setStroke(line(ctx), border)
        }
        return LayerDrawable(arrayOf(shadow, face)).apply {
            setLayerInset(0, s, s, 0, 0)
            setLayerInset(1, 0, 0, s, s)
        }
    }

    /** Padding for a view with a [card] background: [dp] each side, plus the shadow's room right and bottom. */
    fun cardPadding(v: View, left: Int, top: Int, right: Int, bottom: Int) {
        val s = dp(v.context, SHADOW_DP)
        v.setPadding(dp(v.context, left), dp(v.context, top), dp(v.context, right) + s, dp(v.context, bottom) + s)
    }

    /** Lets [g] and everything it draws overflow its own bounds, so focus rings and shadows are not clipped. */
    fun <G : ViewGroup> noClip(g: G): G {
        g.clipChildren = false
        g.clipToPadding = false
        return g
    }

    /** The 6 dp four-band stripe along the top of the panel and the settings screen. */
    fun bandStripe(ctx: Context): View = BandStripe(ctx).also {
        it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 6))
    }

    /**
     * The focus outline as a foreground: a [FOCUS_RING_DP] RING line, [gapDp] outside the item (not counting the
     * item's own [shadowDp] on the right and bottom). It draws outside the view's bounds, so ancestors must not clip.
     */
    class FocusRing(
        private val ctx: Context,
        private val radiusDp: Float,
        private val oval: Boolean,
        private val shadowDp: Float,
        private val gapDp: () -> Float,
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = FOCUS }
        private val rect = RectF()
        private var focused = false

        override fun isStateful() = true

        override fun onStateChange(state: IntArray): Boolean {
            val f = state.contains(android.R.attr.state_focused)
            if (f == focused) return false
            focused = f
            invalidateSelf()
            return true
        }

        private fun outset() = dpf(ctx, gapDp() + FOCUS_RING_DP)

        override fun getDirtyBounds(): Rect {
            val o = Math.ceil(outset().toDouble()).toInt() + 1
            return Rect(bounds.left - o, bounds.top - o, bounds.right + o, bounds.bottom + o)
        }

        override fun draw(canvas: Canvas) {
            if (!focused) return
            val w = dpf(ctx, FOCUS_RING_DP)
            val gap = dpf(ctx, gapDp())
            val s = dpf(ctx, shadowDp)
            // The ring's centre line runs half a stroke inside its outer edge.
            val grow = gap + w / 2f
            rect.set(bounds.left - grow, bounds.top - grow, bounds.right - s + grow, bounds.bottom - s + grow)
            paint.strokeWidth = w
            if (oval) {
                canvas.drawOval(rect, paint)
            } else {
                val r = minOf(dpf(ctx, radiusDp) + grow, minOf(rect.width(), rect.height()) / 2f)
                canvas.drawRoundRect(rect, r, r, paint)
            }
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Required by Drawable")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /**
     * Makes [v] a D-pad target: focusable, with the ring and the animated scale. [radiusDp] must match the
     * view's own corner radius; [shadowDp] is the hard shadow inside the view's bounds (the ring hugs the card, not
     * the shadow); [focusScale] is how much it grows; [gapDp] lets a view move the ring outward (a selected swatch
     * has its own ring).
     */
    fun <V : View> focusable(
        v: V,
        radiusDp: Number,
        oval: Boolean = false,
        shadowDp: Number = 0,
        focusScale: Float = FOCUS_SCALE,
        gapDp: () -> Float = { FOCUS_GAP_DP },
    ): V {
        v.isFocusable = true
        v.foreground = FocusRing(v.context, radiusDp.toFloat(), oval, shadowDp.toFloat(), gapDp)
        v.setOnFocusChangeListener { view, focused ->
            val s = if (focused) focusScale else 1f
            view.animate().scaleX(s).scaleY(s).setDuration(FOCUS_MS).start()
        }
        return v
    }

    /**
     * A settings row, as a card: title, an optional second line, the current value on the right, and a switch
     * showing [switchOn] when that is given. Selecting it calls [onClick]; rows without one are plain,
     * unfocusable information.
     */
    fun row(
        ctx: Context,
        title: String,
        value: String = "",
        subtitle: String = "",
        switchOn: Boolean? = null,
        onClick: (() -> Unit)? = null,
    ): View {
        val v = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = card(ctx, CONTAINER)
            cardPadding(this, 20, 14, 20, 14)
            minimumHeight = dp(ctx, 64) + dp(ctx, SHADOW_DP)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(ctx, 10) }
        }
        val texts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val t = TextView(ctx).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(TEXT)
            typeface = sans(ctx, 500)
        }
        val sub = TextView(ctx).apply {
            text = subtitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(TEXT_DIM)
            typeface = sans(ctx, 400)
            visibility = if (subtitle.isEmpty()) View.GONE else View.VISIBLE
        }
        texts.addView(t)
        texts.addView(sub)
        val valueText = TextView(ctx).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(TEXT_DIM)
            typeface = mono(ctx)
            gravity = Gravity.END
            maxWidth = dp(ctx, 300)
            setPadding(dp(ctx, 12), 0, 0, 0)
        }
        v.addView(texts)
        v.addView(valueText)
        if (switchOn != null) {
            v.addView(SwitchView(ctx, switchOn), LinearLayout.LayoutParams(dp(ctx, 52), dp(ctx, 32)).apply { marginStart = dp(ctx, 12) })
        }
        if (onClick != null) {
            focusable(v, CARD_RADIUS_DP, shadowDp = SHADOW_DP)
            v.isClickable = true
            v.setOnClickListener { onClick() }
        }
        return v
    }

    /** A filled primary button with the card border and shadow, e.g. "Open light controls". */
    fun button(ctx: Context, text: String, onClick: () -> Unit): TextView = TextView(ctx).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(ON_PRIMARY)
        typeface = sans(ctx, 600)
        gravity = Gravity.CENTER
        background = card(ctx, PRIMARY, INK_OUTLINE, Bandstand.RADIUS_DP)
        cardPadding(this, 28, 14, 28, 14)
        focusable(this, Bandstand.RADIUS_DP, shadowDp = SHADOW_DP)
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** A section label: small, upper case, spaced mono, like the panel's WHITES and COLOURS. */
    fun section(ctx: Context, text: String): TextView = label(ctx, text).apply {
        setPadding(dp(ctx, 8), dp(ctx, 24), dp(ctx, 8), dp(ctx, 10))
    }

    /** A small upper-case caption in spaced Space Mono. */
    fun label(ctx: Context, text: String, sizeSp: Float = 11f): TextView = TextView(ctx).apply {
        this.text = text.uppercase()
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(TEXT_DIM)
        typeface = mono(ctx)
        letterSpacing = 0.12f
    }

    fun heading(ctx: Context, text: String, sizeSp: Float = 26f): TextView = TextView(ctx).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(TEXT)
        typeface = sans(ctx, 600)
    }

    fun subtitle(ctx: Context, text: String = "", sizeSp: Float = 14f): TextView = TextView(ctx).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(TEXT_DIM)
        typeface = sans(ctx, 400)
    }

    /** A round dot with the ink outline (the on-screen pill's light colour). */
    fun dot(ctx: Context, rgb: Int): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.BLACK or (rgb and 0xFFFFFF))
        setStroke(line(ctx, 1f), INK_OUTLINE)
    }
}
