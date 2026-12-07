package io.github.literallyjoel.tvbacklight.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import bandstand.Bandstand

/** Small custom-drawn controls for the light panel. They draw themselves, so there are no icon assets. */

private fun View.dp(v: Number) = Ui.dp(context, v)
private fun View.dpf(v: Number) = Ui.dpf(context, v)

/** A tick mark centred on ([cx], [cy]), about [size] wide. */
private fun Canvas.drawCheck(cx: Float, cy: Float, size: Float, paint: Paint) {
    val p = Path().apply {
        moveTo(cx - size * 0.5f, cy + size * 0.02f)
        lineTo(cx - size * 0.15f, cy + size * 0.38f)
        lineTo(cx + size * 0.5f, cy - size * 0.32f)
    }
    drawPath(p, paint)
}

/** The four colour bands side by side, as the stripe along the top of the panel and the settings screen. */
class BandStripe(ctx: Context) : View(ctx) {
    private val paint = Paint()
    private val bands = Bandstand.bands()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        bands.forEachIndexed { i, colour ->
            paint.color = colour
            canvas.drawRect(w * i / bands.size, 0f, w * (i + 1) / bands.size, height.toFloat(), paint)
        }
    }
}

/** A tile's icon, 24 dp, drawn in code. */
class IconView(ctx: Context, private val kind: Kind) : View(ctx) {
    enum class Kind { BULB, TV, MOON }

    var colour = Ui.TEXT
        set(v) { field = v; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height).toFloat()
        val ox = (width - s) / 2f
        val oy = (height - s) / 2f
        canvas.save()
        canvas.translate(ox, oy)
        paint.color = colour
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        when (kind) {
            Kind.BULB -> {
                // A glass circle on a neck and a small base: solid, so it reads at a glance.
                paint.style = Paint.Style.FILL
                canvas.drawCircle(s * 0.5f, s * 0.4f, s * 0.31f, paint)
                canvas.drawRoundRect(RectF(s * 0.36f, s * 0.64f, s * 0.64f, s * 0.78f), s * 0.04f, s * 0.04f, paint)
                canvas.drawRoundRect(RectF(s * 0.41f, s * 0.82f, s * 0.59f, s * 0.92f), s * 0.04f, s * 0.04f, paint)
            }
            Kind.TV -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = s * 0.09f
                canvas.drawRoundRect(RectF(s * 0.1f, s * 0.2f, s * 0.9f, s * 0.7f), s * 0.1f, s * 0.1f, paint)
                canvas.drawLine(s * 0.34f, s * 0.86f, s * 0.66f, s * 0.86f, paint)
            }
            Kind.MOON -> {
                // A crescent: a disc with a second, offset disc cut out of it.
                val disc = Path().apply { addCircle(s * 0.5f, s * 0.5f, s * 0.38f, Path.Direction.CW) }
                val cut = Path().apply { addCircle(s * 0.66f, s * 0.38f, s * 0.32f, Path.Direction.CW) }
                disc.op(cut, Path.Op.DIFFERENCE)
                paint.style = Paint.Style.FILL
                canvas.drawPath(disc, paint)
            }
        }
        canvas.restore()
    }
}

/** A switch showing [on]: pill track, round thumb. Not focusable itself; its row is. */
class SwitchView(ctx: Context, private val on: Boolean) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val line = Ui.line(context).toFloat()
        val track = RectF(line / 2f, line / 2f, w - line / 2f, h - line / 2f)
        paint.style = Paint.Style.FILL
        paint.color = if (on) Ui.TEAL else Ui.IDLE_FILL
        canvas.drawRoundRect(track, h / 2f, h / 2f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = line
        paint.color = if (on) Ui.INK_OUTLINE else Ui.OUTLINE
        canvas.drawRoundRect(track, h / 2f, h / 2f, paint)
        // The thumb is bigger and darker when on, so on/off is clear without colour.
        val radius = h * if (on) 0.38f else 0.28f
        val cx = if (on) w - h / 2f else h / 2f
        paint.style = Paint.Style.FILL
        paint.color = if (on) Ui.ON_TINT else Ui.TEXT_DIM
        canvas.drawCircle(cx, h / 2f, radius, paint)
        if (on) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dpf(2)
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = Ui.TEAL
            canvas.drawCheck(cx, h / 2f, radius, paint)
        }
    }
}

/**
 * The brightness control: a tall, fully rounded pill, outlined, with a hard offset shadow. The fill rises from
 * the bottom to [progress], in the light's own colour with an ink line on its top edge; a sun glyph sits near the
 * bottom (a small dot when the light is off). UP/DOWN adjust ([onAdjust] gets the direction and the key's repeat
 * count, so holding can speed up, and says whether it took the key); select presses it like a button (the panel
 * toggles power). The view includes the shadow's room on its right and bottom.
 */
class BrightnessPill(ctx: Context) : View(ctx) {
    var progress = 0
        set(v) { field = v.coerceIn(0, 100); invalidate() }
    var fillColour = Ui.IDLE_FILL
        set(v) { field = v; invalidate() }
    /** The light is off: no fill, a small dot instead of the sun. */
    var off = true
        set(v) { field = v; invalidate() }
    /** The hub is away: nothing but the empty track. */
    var away = false
        set(v) { field = v; invalidate() }

    /** Returns false for a DOWN press that should leave the pill (it is already at the bottom). */
    var onAdjust: ((direction: Int, repeat: Int) -> Boolean)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val shadow = dp(Ui.SHADOW_DP).toFloat()

    init { isClickable = true }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> onAdjust?.invoke(+1, event.repeatCount) ?: true
        KeyEvent.KEYCODE_DPAD_DOWN -> onAdjust?.invoke(-1, event.repeatCount) ?: false
        else -> super.onKeyDown(keyCode, event)
    }

    override fun onDraw(canvas: Canvas) {
        val line = Ui.line(context).toFloat()
        val w = width - shadow
        val h = height - shadow
        val r = minOf(w, h) / 2f // fully rounded at the narrow ends
        val face = RectF(0f, 0f, w, h)

        paint.style = Paint.Style.FILL
        paint.color = Ui.SHADOW
        canvas.drawRoundRect(RectF(shadow, shadow, w + shadow, h + shadow), r, r, paint)
        paint.color = Ui.IDLE_FILL
        canvas.drawRoundRect(face, r, r, paint)

        val fillHeight = if (off || away) 0f else h * progress / 100f
        if (fillHeight > 0f) {
            canvas.save()
            clip.reset()
            clip.addRoundRect(face, r, r, Path.Direction.CW)
            canvas.clipPath(clip)
            paint.color = fillColour
            canvas.drawRect(0f, h - fillHeight, w, h, paint)
            if (progress < 100) {
                paint.color = Ui.INK_OUTLINE
                canvas.drawRect(0f, h - fillHeight - line / 2f, w, h - fillHeight + line / 2f, paint)
            }
            canvas.restore()
        }

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = line
        paint.color = Ui.OUTLINE
        canvas.drawRoundRect(RectF(line / 2f, line / 2f, w - line / 2f, h - line / 2f), r, r, paint)

        val cx = w / 2f
        val cy = h - dp(27)
        when {
            away -> Unit
            off -> {
                paint.style = Paint.Style.FILL
                paint.color = Ui.TEXT_DIM
                canvas.drawCircle(cx, cy, dpf(3), paint)
            }
            else -> {
                // Ink on the fill; on the bare track (a very low level) the glyph would vanish, so it turns light.
                paint.color = if (fillHeight >= dp(27) + dpf(9)) Ui.ON_TINT else Ui.TEXT
                drawSun(canvas, cx, cy)
            }
        }
    }

    private fun drawSun(canvas: Canvas, cx: Float, cy: Float) {
        paint.style = Paint.Style.FILL
        canvas.drawCircle(cx, cy, dpf(4), paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dpf(1.6f)
        paint.strokeCap = Paint.Cap.ROUND
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            val c = Math.cos(a).toFloat()
            val s = Math.sin(a).toFloat()
            canvas.drawLine(cx + c * dpf(6.5f), cy + s * dpf(6.5f), cx + c * dpf(9f), cy + s * dpf(9f), paint)
        }
    }
}

/**
 * A round colour swatch: 1.5 dp ink outline. Selected: a 3 dp BACKGROUND gap, a 3 dp FOREGROUND ring outside it,
 * and an ink tick inside, so it doesn't rely on colour alone. The ring is drawn outside the view's bounds.
 */
class SwatchView(ctx: Context, val rgb: Int) : View(ctx) {
    var selectedLook = false
        set(v) { field = v; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(cx, cy)
        val line = Ui.line(context).toFloat()
        paint.style = Paint.Style.FILL
        paint.color = 0xFF000000.toInt() or rgb
        canvas.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = line
        paint.color = Ui.INK_OUTLINE
        canvas.drawCircle(cx, cy, r - line / 2f, paint)
        if (!selectedLook) return
        val gap = dpf(SELECT_GAP_DP)
        val ring = dpf(SELECT_RING_DP)
        paint.strokeWidth = gap
        paint.color = Ui.SURFACE
        canvas.drawCircle(cx, cy, r + gap / 2f, paint)
        paint.strokeWidth = ring
        paint.color = Ui.TEXT
        canvas.drawCircle(cx, cy, r + gap + ring / 2f, paint)
        paint.strokeWidth = dpf(2.2f)
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = Ui.ON_TINT
        canvas.drawCheck(cx, cy, r * 0.62f, paint)
    }

    companion object {
        const val SELECT_GAP_DP = 3f
        const val SELECT_RING_DP = 3f
    }
}

/**
 * A row of [SwatchNav.COLS] swatches that shares out the width it is given: the ideal size and spacing when
 * there is room, smaller swatches and tighter gaps on a narrower sheet ([SwatchSizing]). Holds [rows] rows.
 */
class SwatchGrid(ctx: Context, private val rows: Int) : ViewGroup(ctx) {
    private var size = 0
    private var gap = 0

    init { clipChildren = false; clipToPadding = false }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val fit = SwatchSizing.fit(w / resources.displayMetrics.density)
        size = Math.round(Ui.dpf(context, fit.sizeDp))
        gap = Math.round(Ui.dpf(context, fit.gapDp))
        val spec = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(spec, spec)
        setMeasuredDimension(w, rows * size + (rows - 1) * gap)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val x = (i % SwatchNav.COLS) * (size + gap)
            val y = (i / SwatchNav.COLS) * (size + gap)
            getChildAt(i).layout(x, y, x + size, y + size)
        }
    }
}

/**
 * One of the panel's tiles: an optional icon, a title and a value, on a card. [look] fills it with a colour (ink
 * text, ink outline) or leaves it as a plain card.
 */
class Tile(ctx: Context, kind: IconView.Kind?) : LinearLayout(ctx) {
    private val icon = kind?.let { IconView(ctx, it) }
    private val title = TextView(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Ui.sans(ctx, 500)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    private val value = TextView(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        typeface = Ui.mono(ctx)
        letterSpacing = 0.04f
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        Ui.noClip(this)
        Ui.cardPadding(this, 14, 5, 10, 5)
        isClickable = true
        if (icon != null) addView(icon, LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(10) })
        addView(LinearLayout(ctx).apply {
            orientation = VERTICAL
            addView(title)
            addView(value)
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        Ui.focusable(this, Ui.CARD_RADIUS_DP, shadowDp = Ui.SHADOW_DP)
        look("", "", null)
    }

    fun look(titleText: String, valueText: String, fill: Int?) {
        title.text = titleText
        value.text = valueText
        background = if (fill != null) Ui.card(context, fill, Ui.INK_OUTLINE) else Ui.card(context, Ui.CONTAINER)
        val ink = fill != null
        title.setTextColor(if (ink) Ui.ON_TINT else Ui.TEXT)
        value.setTextColor(if (ink) Ui.ON_TINT else Ui.TEXT_DIM)
        icon?.colour = if (ink) Ui.ON_TINT else Ui.TEXT
        contentDescription = "$titleText, $valueText"
    }
}
