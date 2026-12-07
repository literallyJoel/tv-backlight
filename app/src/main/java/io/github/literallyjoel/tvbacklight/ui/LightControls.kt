package io.github.literallyjoel.tvbacklight.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import bandstand.Bandstand
import io.github.literallyjoel.tvbacklight.Backlight
import io.github.literallyjoel.tvbacklight.Brightness
import io.github.literallyjoel.tvbacklight.Colours
import io.github.literallyjoel.tvbacklight.Prefs

/**
 * Compact sheet: brightness beside a readout and stacked tiles, with full-width swatches below.
 * RIGHT leaves brightness for the tiles; DOWN at minimum brightness enters the swatches.
 * Tiles move vertically, LEFT returns to brightness, and DOWN enters the swatches.
 * UP from the whites returns to brightness or the last tile according to the column.
 */
class LightControls(
    ctx: Context,
    private val backlight: Backlight,
    private val prefs: Prefs,
) : LinearLayout(ctx) {

    private val handler = Handler(Looper.getMainLooper())
    private val d = { v: Number -> Ui.dp(ctx, v) }

    // --- Header ------------------------------------------------------------------------------------

    private val title = Ui.heading(ctx, backlight.lightName, 22f).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val status = Ui.subtitle(ctx, sizeSp = 12f).apply { setPadding(0, d(2), 0, 0); maxLines = 1 }
    private val chipDot = View(ctx)
    private val chipHost = TextView(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(Ui.TEXT)
        typeface = Ui.mono(ctx)
        maxLines = 1
    }
    private val chip = LinearLayout(ctx).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            setColor(Ui.CONTAINER)
            cornerRadius = d(100).toFloat()
            setStroke(Ui.line(ctx), Ui.INK_OUTLINE)
        }
        setPadding(d(10), d(5), d(12), d(5))
        addView(chipDot, LayoutParams(d(8), d(8)).apply { marginEnd = d(7) })
        addView(chipHost)
    }

    // --- Brightness: the pill and its readout --------------------------------------------------------

    val pill = BrightnessPill(ctx).apply {
        id = View.generateViewId()
        Ui.focusable(this, PILL_W_DP / 2f, shadowDp = Ui.SHADOW_DP, focusScale = 1.03f)
        setOnClickListener { backlight.togglePower() }
        onAdjust = { direction, repeat -> adjustBrightness(direction, repeat) }
    }
    private val readout = TextView(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
        setTextColor(Ui.READOUT_INK)
        typeface = Ui.mono(ctx, bold = true)
        gravity = Gravity.CENTER
        maxLines = 1
        background = GradientDrawable().apply {
            setColor(Ui.READOUT)
            cornerRadius = Ui.dpf(ctx, Bandstand.RADIUS_DP)
            setStroke(Ui.line(ctx), Ui.INK_OUTLINE)
        }
    }
    private val caption = Ui.label(ctx, "Brightness", 11f).apply { gravity = Gravity.CENTER; maxLines = 1 }

    // --- Swatches, full width -----------------------------------------------------------------------

    private val whiteGrid = SwatchGrid(ctx, 1)
    private val hueGrid = SwatchGrid(ctx, 2)
    /** Whites first, then hues: the numbering [SwatchNav] uses. */
    private val swatches = ArrayList<SwatchView>()
    private val swatchBox = Ui.noClip(LinearLayout(ctx)).apply { orientation = VERTICAL }

    // --- Tiles -------------------------------------------------------------------------------------

    private val powerTile = Tile(ctx, IconView.Kind.BULB).apply {
        id = View.generateViewId()
        setOnClickListener { backlight.togglePower() }
    }
    private val syncTile = Tile(ctx, IconView.Kind.TV).apply {
        id = View.generateViewId()
        setOnClickListener { prefs.powerSync = !prefs.powerSync; refresh() }
    }
    private val sleepTile = Tile(ctx, IconView.Kind.MOON).apply {
        id = View.generateViewId()
        setOnClickListener { backlight.cycleSleepTimer(); refresh() }
    }
    private val tiles = listOf(powerTile, syncTile, sleepTile)
    private val tileRow = Ui.noClip(LinearLayout(ctx)).apply { orientation = VERTICAL }
    private val pausedTile = Tile(ctx, null).apply {
        id = View.generateViewId()
        setOnClickListener { backlight.retryHub() }
    }

    private val body = Ui.noClip(LinearLayout(ctx)).apply { orientation = HORIZONTAL }

    private val ticker = object : Runnable {
        override fun run() { refresh(); handler.postDelayed(this, TICK_MS) }
    }

    init {
        orientation = VERTICAL
        Ui.noClip(this)
        setPadding(d(SIDE_PAD_DP), d(14), d(SIDE_PAD_DP), d(14))

        // Header
        val texts = Ui.noClip(LinearLayout(ctx)).apply {
            orientation = VERTICAL
            addView(title)
            addView(status)
        }
        addView(Ui.noClip(LinearLayout(ctx)).apply {
            orientation = HORIZONTAL
            addView(texts, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(chip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = d(6); marginStart = d(12) })
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = d(12) })

        // Upper body: brightness at left; readout and three stacked tiles at right.
        body.addView(pill, LayoutParams(d(PILL_W_DP) + d(Ui.SHADOW_DP), d(PILL_H_DP) + d(Ui.SHADOW_DP)).apply { marginEnd = d(20) })
        val right = Ui.noClip(LinearLayout(ctx)).apply {
            orientation = VERTICAL
            addView(readout, LayoutParams(LayoutParams.MATCH_PARENT, d(34)))
            addView(caption, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = d(3); bottomMargin = d(8) })
            tiles.forEachIndexed { i, t ->
                tileRow.addView(t, LayoutParams(LayoutParams.MATCH_PARENT, d(TILE_H_DP) + d(Ui.SHADOW_DP)).apply { if (i > 0) topMargin = d(7) })
            }
            addView(tileRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        body.addView(right, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = d(12) })

        buildSwatches()
        swatchBox.addView(Ui.label(ctx, "Whites"), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = d(8) })
        swatchBox.addView(whiteGrid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        swatchBox.addView(Ui.label(ctx, "Colours"), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = d(12); bottomMargin = d(8) })
        swatchBox.addView(hueGrid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(swatchBox, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(pausedTile, LayoutParams(LayoutParams.MATCH_PARENT, d(64) + d(Ui.SHADOW_DP)).apply { topMargin = d(12) })

        wireFocus()
        refresh()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.postDelayed(ticker, TICK_MS) // keeps "N MIN LEFT" honest while the panel stays open
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    // --- Building ----------------------------------------------------------------------------------

    private fun buildSwatches() {
        fun add(grid: SwatchGrid, rgb: Int, description: String, onPick: () -> Unit) {
            val sw = SwatchView(context, rgb)
            sw.id = View.generateViewId()
            sw.contentDescription = description
            sw.isClickable = true
            sw.setOnClickListener { onPick() }
            Ui.focusable(sw, Ui.dp(context, SwatchSizing.IDEAL_DP / 2), oval = true, gapDp = {
                // A selected swatch has its own ring outside it; the focus ring goes 4 dp beyond that.
                Ui.FOCUS_GAP_DP + if (sw.selectedLook) SwatchView.SELECT_GAP_DP + SwatchView.SELECT_RING_DP else 0f
            })
            swatches += sw
            grid.addView(sw)
        }
        Colours.WHITES.forEachIndexed { i, kelvin ->
            add(whiteGrid, Colours.kelvinToRgb(kelvin), "${Colours.WHITE_NAMES[i]}, $kelvin K") { backlight.setWhite(kelvin) }
        }
        Colours.HUES.forEachIndexed { i, rgb ->
            add(hueGrid, rgb, Colours.HUE_NAMES[i]) { backlight.setColour(rgb) }
        }
    }

    /** The whole D-pad map, as explicit ids (see the class comment). */
    private fun wireFocus() {
        // UP/DOWN adjust brightness; RIGHT goes to the adjacent tile stack.
        pill.nextFocusLeftId = pill.id
        pill.nextFocusUpId = pill.id
        pill.nextFocusRightId = powerTile.id
        pill.nextFocusDownId = swatches.first().id // DOWN at minimum brightness

        swatches.forEachIndexed { i, sw ->
            fun target(move: SwatchNav.Move): Int = when (move) {
                is SwatchNav.Move.To -> swatches[move.index].id
                SwatchNav.Move.ToPill -> pill.id
                SwatchNav.Move.ToLastTile -> tiles.last().id
                SwatchNav.Move.Stay -> sw.id
            }
            sw.nextFocusLeftId = target(SwatchNav.move(i, Dir.LEFT, swatches.size))
            sw.nextFocusRightId = target(SwatchNav.move(i, Dir.RIGHT, swatches.size))
            sw.nextFocusUpId = target(SwatchNav.move(i, Dir.UP, swatches.size))
            sw.nextFocusDownId = target(SwatchNav.move(i, Dir.DOWN, swatches.size))
        }

        tiles.forEachIndexed { i, t ->
            t.nextFocusLeftId = pill.id
            t.nextFocusRightId = t.id
            t.nextFocusUpId = tiles.getOrNull(i - 1)?.id ?: t.id
            t.nextFocusDownId = tiles.getOrNull(i + 1)?.id ?: swatches[SwatchNav.COLS - 1].id
        }
        pausedTile.nextFocusLeftId = pausedTile.id
        pausedTile.nextFocusRightId = pausedTile.id
        pausedTile.nextFocusUpId = pausedTile.id
        pausedTile.nextFocusDownId = pausedTile.id
    }

    // --- Actions -----------------------------------------------------------------------------------

    /**
     * UP/DOWN on the pill. Holding speeds up a little: 5% a step, then 10% once the key has repeated a while.
     * Returns false only for a fresh DOWN press with nothing left to lower (light off, or at the minimum): the
     * pill then lets focus drop to the whites. A held key never leaves, so a long press can't overshoot.
     */
    private fun adjustBrightness(direction: Int, repeat: Int): Boolean {
        val s = backlight.state
        val on = s?.on == true && backlight.connected
        if (!on || s == null) return !(direction < 0 && repeat == 0) // select turns the light on; DOWN goes to the whites
        if (direction < 0 && repeat == 0 && s.brightness <= MIN_BRIGHTNESS) return false
        val step = if (repeat >= FAST_AFTER_REPEATS) 10 else 5
        backlight.setBrightness(Brightness.slide(s.brightness, direction, step))
        return true
    }

    /** Focus for when the panel opens: the pill, or the "paused" tile when there is nothing to adjust. */
    fun initialFocus() {
        (if (reachable()) pill else pausedTile).requestFocus()
    }

    private fun reachable() = backlight.connected && backlight.state != null

    // --- Drawing -----------------------------------------------------------------------------------

    /** Re-reads everything from the [Backlight]. Cheap; call after any change. */
    fun refresh() {
        val s = backlight.state
        val connected = backlight.connected
        val reachable = connected && s != null
        val on = reachable && s?.on == true
        val tint = if (on && s != null) Colours.tint(Backlight.lightRgb(s)) else null

        title.text = backlight.lightName
        status.text = LightText.subtitle(connected, s)
        chipHost.text = LightText.hubHost(backlight.hubHost)
        chipDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (connected) Ui.POSITIVE else Ui.SUN)
        }

        // Pill and readout.
        pill.away = !reachable
        pill.off = !on
        pill.fillColour = tint ?: Ui.IDLE_FILL
        pill.progress = s?.brightness ?: 0
        pill.contentDescription = if (reachable) "Brightness ${s?.brightness ?: 0} percent, ${if (on) "on" else "off"}" else "Brightness, unavailable"
        readout.text = when {
            !reachable -> "—"
            on -> "${s?.brightness}%"
            else -> "OFF"
        }
        caption.text = (if (reachable && !on) "OK to turn on" else "Brightness").uppercase()

        // Swatches: the matching one is marked; the whole block dims while the light is off.
        val match = when {
            s == null -> null
            s.isWhite -> Colours.matchWhite(s.kelvin)
            else -> Colours.matchHue(s.rgb)?.let { Colours.WHITES.size + it }
        }
        swatches.forEachIndexed { i, sw -> sw.selectedLook = i == match }
        swatchBox.alpha = if (!reachable) DIM_AWAY else if (on) 1f else DIM_OFF
        body.alpha = if (reachable) 1f else DIM_AWAY
        pill.isFocusable = reachable
        swatches.forEach { it.isFocusable = reachable }

        // Tiles.
        tileRow.visibility = if (reachable) View.VISIBLE else View.GONE
        pausedTile.visibility = if (reachable) View.GONE else View.VISIBLE
        powerTile.look("Backlight", LightText.powerValue(on, s?.brightness ?: 0), tint)
        val sync = prefs.powerSync
        syncTile.look("With TV", LightText.onOff(sync), if (sync) Ui.TEAL else null)
        val remaining = backlight.sleepRemainingMinutes()
        sleepTile.look("Sleep timer", LightText.sleepValue(remaining), if (remaining != null) Ui.PINK else null)
        pausedTile.look(
            "Controls are paused",
            if (connected) "BACK WHEN THE LIGHT ANSWERS" else "BACK WHEN THE PI ANSWERS",
            null,
        )

        // Keep focus somewhere real when the hub comes and goes.
        if (!reachable && (pill.hasFocus() || swatches.any { it.hasFocus() } || tiles.any { it.hasFocus() })) pausedTile.requestFocus()
        if (reachable && pausedTile.hasFocus()) pill.requestFocus()
    }

    companion object {
        /** The sheet's content padding on each side. */
        const val SIDE_PAD_DP = 24
        const val PILL_W_DP = 100
        const val PILL_H_DP = 220
        const val TILE_H_DP = 48
        private const val MIN_BRIGHTNESS = 1
        private const val DIM_OFF = 0.45f
        private const val DIM_AWAY = 0.38f
        private const val TICK_MS = 15_000L
        private const val FAST_AFTER_REPEATS = 8
    }
}
