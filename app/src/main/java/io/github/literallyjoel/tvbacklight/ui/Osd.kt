package io.github.literallyjoel.tvbacklight.ui

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import io.github.literallyjoel.tvbacklight.Colours

/**
 * A small confirmation pill in the top-right corner, like the TV's own volume and input toasts: a card-style pill,
 * a dot in the light's colour, and a few words ("Backlight 60%"). It never takes focus or touches.
 */
class Osd(private val ctx: Context) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private lateinit var label: TextView
    private lateinit var dotView: View
    private val hideRunnable = Runnable { fadeOut() }

    /** Shows [text] with a dot in [rgb] (no dot when null). A new call replaces the one showing. */
    fun show(text: String, rgb: Int?) {
        val r = root ?: build().also { root = it }
        label.text = text
        if (rgb != null) {
            dotView.background = Ui.dot(ctx, Colours.tint(rgb))
            dotView.visibility = View.VISIBLE
        } else {
            dotView.visibility = View.GONE
        }
        r.animate().cancel() // stop a fade-out that may be running
        r.animate().alpha(1f).setDuration(120).start()
        handler.removeCallbacks(hideRunnable)
        handler.postDelayed(hideRunnable, 1800)
    }

    fun dismiss() {
        handler.removeCallbacks(hideRunnable)
        root?.let { it.animate().cancel(); runCatching { wm.removeView(it) } }
        root = null
    }

    private fun fadeOut() {
        val target = root ?: return
        target.animate().alpha(0f).setDuration(250).withEndAction {
            if (root === target) dismiss()
        }.start()
    }

    private fun build(): LinearLayout {
        val d = { v: Number -> Ui.dp(ctx, v) }
        val r = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.card(ctx, Ui.CONTAINER, Ui.OUTLINE, 100)
            Ui.cardPadding(this, 20, 12, 24, 12)
            alpha = 0f
        }
        dotView = View(ctx)
        label = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(Ui.TEXT)
            typeface = Ui.sans(ctx, 500)
            maxLines = 1
            maxWidth = d(360)
        }
        r.addView(dotView, LinearLayout.LayoutParams(d(14), d(14)).apply { marginEnd = d(12) })
        r.addView(label)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = d(48)
            y = d(40)
        }
        wm.addView(r, lp)
        return r
    }
}
