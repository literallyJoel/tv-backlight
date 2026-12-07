package io.github.literallyjoel.tvbacklight.ui

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import io.github.literallyjoel.tvbacklight.Backlight
import io.github.literallyjoel.tvbacklight.Prefs

/** Two thirds of the original 568 dp sheet, rounded to 380 dp. */
const val PANEL_WIDTH_DP = 380

/**
 * The light controls as a sheet that slides in from the right over whatever is playing, driven by the D-pad.
 * The content is [LightControls]; this is only the overlay: the window, the slide, closing on Back, and
 * closing itself after a quiet spell. It is an accessibility overlay, so it needs no extra permission.
 */
class Panel(
    private val ctx: Context,
    private val backlight: Backlight,
    private val prefs: Prefs,
) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val autoHide = Runnable { hide() }
    private val width get() = Ui.dp(ctx, PANEL_WIDTH_DP).coerceAtMost(ctx.resources.displayMetrics.widthPixels)

    private var root: KeyFrame? = null
    private var controls: LightControls? = null
    private val onChange: () -> Unit = { controls?.refresh() }

    val isShowing get() = root != null

    fun toggle() = if (isShowing) hide() else show()

    fun show() {
        if (root != null) return
        val r = KeyFrame(ctx).apply {
            background = ColorDrawable(Ui.PANEL)
            Ui.noClip(this)
            onKey = ::onKey
        }
        val c = LightControls(ctx, backlight, prefs)
        controls = c
        // Taller than the screen on a small TV, so it scrolls; focus changes scroll it into view.
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            isSmoothScrollingEnabled = true
            clipChildren = false
            clipToPadding = false
            isFillViewport = true
            addView(c)
        }
        r.addView(
            LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                Ui.noClip(this)
                addView(Ui.bandStripe(ctx))
                addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            },
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )
        // A 1.5 dp OUTLINE line down the sheet's left edge.
        r.addView(
            View(ctx).apply { setBackgroundColor(Ui.OUTLINE) },
            FrameLayout.LayoutParams(Ui.line(ctx), FrameLayout.LayoutParams.MATCH_PARENT, Gravity.START),
        )

        val lp = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.END or Gravity.TOP
            dimAmount = 0.35f
        }
        wm.addView(r, lp)
        root = r
        backlight.addListener(onChange)
        c.initialFocus()
        r.translationX = width.toFloat()
        r.animate().translationX(0f).setDuration(200).start()
        bump()
    }

    fun hide() {
        val r = root ?: return
        root = null
        controls = null
        backlight.removeListener(onChange)
        handler.removeCallbacks(autoHide)
        r.animate().translationX(width.toFloat()).setDuration(160).withEndAction {
            runCatching { wm.removeView(r) }
        }.start()
    }

    private fun bump() {
        handler.removeCallbacks(autoHide)
        handler.postDelayed(autoHide, AUTO_HIDE_MS)
    }

    private fun onKey(ev: KeyEvent): Boolean {
        bump()
        if (ev.keyCode == KeyEvent.KEYCODE_BACK) {
            if (ev.action == KeyEvent.ACTION_UP) hide()
            return true
        }
        return false
    }

    /** Root view that sees every key first (for Back and the inactivity timer). */
    private class KeyFrame(ctx: Context) : FrameLayout(ctx) {
        var onKey: ((KeyEvent) -> Boolean)? = null
        override fun dispatchKeyEvent(event: KeyEvent): Boolean =
            onKey?.invoke(event) == true || super.dispatchKeyEvent(event)
    }

    companion object {
        private const val AUTO_HIDE_MS = 15_000L
    }
}
