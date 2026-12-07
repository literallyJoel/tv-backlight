package io.github.literallyjoel.tvbacklight

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import io.github.literallyjoel.tvbacklight.hub.HubClient
import io.github.literallyjoel.tvbacklight.ui.Ui
import io.github.literallyjoel.tvbacklight.update.Updates

/**
 * Launcher entry, in the same Bandstand style as the light panel: where the hub connection stands,
 * which remote buttons do what, the TV power option, updates, and the version. The controls themselves are
 * in the panel ("Open light controls"); the hub is found automatically, and a fixed address is an adb extra.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var list: LinearLayout
    private lateinit var pageScroll: ScrollView
    private var learnDialog: AlertDialog? = null
    private var watchedHub: HubClient? = null
    private val uiHandler = Handler(Looper.getMainLooper())

    /** Redraws, keeping the scroll position and which row has focus. Changes arrive in bursts, so it waits a moment. */
    private val redraw = Runnable {
        if (!isFinishing && !isDestroyed) {
            val y = pageScroll.scrollY
            render(currentFocusIndex())
            pageScroll.post { pageScroll.scrollTo(0, y) }
        }
    }
    private fun scheduleRedraw(delayMs: Long) { uiHandler.removeCallbacks(redraw); uiHandler.postDelayed(redraw, delayMs) }

    private val hubListener: () -> Unit = { scheduleRedraw(250) }

    /** Update progress arrives from a worker thread through the listener. */
    private val updatesListener: () -> Unit = { scheduleRedraw(150) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        Updates.attach(this)
        val d = { v: Number -> Ui.dp(this, v) }
        pageScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            setPadding(d(24), d(48), d(24), d(48))
        }
        col.addView(Ui.heading(this, "Backlight", 32f))
        col.addView(Ui.subtitle(this, "Control the TV backlight from the remote", 15f).apply { setPadding(0, d(4), 0, d(16)) })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        col.addView(list)
        pageScroll.addView(col)
        val frame = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.SURFACE) }
        frame.addView(Ui.bandStripe(this))
        frame.addView(FrameLayout(this).apply {
            addView(pageScroll, FrameLayout.LayoutParams(d(720), FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(frame)
    }

    override fun onResume() {
        super.onResume()
        watchedHub = BacklightService.instance?.hub?.also { it.addListener(hubListener) }
        Updates.addListener(updatesListener)
        render()
    }

    override fun onPause() {
        super.onPause()
        watchedHub?.removeListener(hubListener)
        watchedHub = null
        Updates.removeListener(updatesListener)
        uiHandler.removeCallbacks(redraw)
        // A learn dialog must not outlive the screen: its dismiss listener also ends learning, so a
        // bound button can't fire while the dialog is still showing.
        learnDialog?.dismiss()
        BacklightService.learning = false
    }

    private fun render(focusIndex: Int = 0) {
        list.removeAllViews()
        val service = BacklightService.instance
        val hub = service?.hub

        list.addView(Ui.button(this, "Open light controls") {
            if (service != null) service.openPanel() else explainService()
        }.also { it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(this@SettingsActivity, 4) } })

        list.addView(Ui.section(this, "Connection"))
        list.addView(Ui.row(this, "Hub", connectionText(hub), subtitle = "The service that controls the light") { hub?.retryNow() })
        list.addView(Ui.row(this, "Light", lightText(service)))
        val manual = prefs.hubAddress
        list.addView(
            Ui.row(
                this, "Hub address", if (manual.isBlank()) "Automatic (zigpi)" else "Manual · $manual",
                subtitle = "Found on the network by name; to use a fixed address, set hub_address over adb (see the README)",
            ),
        )

        list.addView(Ui.section(this, "Remote buttons"))
        list.addView(
            Ui.row(this, "Button control", if (service != null) "Active" else "Not enabled") {
                if (service == null) explainService()
            },
        )
        prefs.bindings().toSortedMap().forEach { (code, b) ->
            val summary = buildString {
                append(b.press.label)
                if (b.hold != Action.NONE) append(" · hold: ${b.hold.label}")
            }
            list.addView(Ui.row(this, Keys.name(code), summary) { editBinding(code) })
        }
        list.addView(Ui.row(this, "Add another button…") { learnButton() })

        list.addView(Ui.section(this, "TV"))
        list.addView(Ui.row(this, "Turn on and off with TV", subtitle = "Off at standby; back on at wake only if it was on before", switchOn = prefs.powerSync) {
            prefs.powerSync = !prefs.powerSync; render(currentFocusIndex())
        })

        list.addView(Ui.section(this, "Updates"))
        renderUpdates()

        list.addView(Ui.section(this, "About"))
        list.addView(Ui.row(this, "Version", "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"))

        focusables().getOrNull(focusIndex)?.requestFocus()
    }

    private fun connectionText(hub: HubClient?): String = when {
        hub == null -> "Service not running"
        hub.connection == HubClient.Connection.CONNECTED -> "Connected · ${hub.host.orEmpty()}"
        hub.connection == HubClient.Connection.CONNECTING -> "Connecting… ${hub.host.orEmpty()}".trim()
        hub.connection == HubClient.Connection.SEARCHING -> "Searching…"
        hub.connection == HubClient.Connection.NOT_FOUND -> "Not found on this network"
        else -> "Off"
    }

    private fun lightText(service: BacklightService?): String {
        val s = service?.backlight?.state ?: return "Unknown"
        return if (s.on) "On · ${s.brightness}%" else "Off"
    }

    /** Version, the check-or-install row, and when the last successful check ran. */
    private fun renderUpdates() {
        val s = Updates.status()
        val label = when (s.phase) {
            Updates.Phase.CHECKING -> "Checking…"
            Updates.Phase.DOWNLOADING -> "Downloading… ${s.percent ?: 0}%"
            Updates.Phase.VERIFYING -> "Checking the download…"
            Updates.Phase.INSTALLING -> "Installing…"
            Updates.Phase.AWAITING_CONFIRM -> "Confirm the install on screen"
            Updates.Phase.UP_TO_DATE -> "Up to date"
            Updates.Phase.AVAILABLE -> "Update ${s.latest?.tag.orEmpty()} available → Install"
            Updates.Phase.ERROR -> (s.message ?: "Update failed") + (if (s.canInstall) " · Retry install" else "")
            Updates.Phase.IDLE -> "Not checked yet"
        }
        list.addView(Ui.row(this, "Check for updates", label) {
            // Read the status again: the row may have been drawn a moment ago. Progress redraws via the listener.
            val now = Updates.status()
            when {
                now.busy -> Unit
                now.canInstall -> Updates.install()
                else -> Updates.check()
            }
        })
        val last = if (s.lastCheckedMs > 0L) {
            java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                .format(java.util.Date(s.lastCheckedMs))
        } else {
            "Never"
        }
        list.addView(Ui.row(this, "Last checked", last))
    }

    private fun focusables() = (0 until list.childCount).map { list.getChildAt(it) }.filter { it.isFocusable }

    private fun currentFocusIndex() = focusables().indexOfFirst { it.hasFocus() }.coerceAtLeast(0)

    /** Shows why a change was refused (a limit, a reserved key). Null means it was saved. */
    private fun refused(reason: String?): Boolean {
        if (reason != null) Toast.makeText(this, "Not saved: $reason", Toast.LENGTH_LONG).show()
        return reason != null
    }

    // --- buttons ---------------------------------------------------------------------------------

    private fun editBinding(code: Int) {
        val keep = currentFocusIndex()
        val b = prefs.bindings()[code] ?: Binding(Action.NONE, Action.NONE)
        dialog(Keys.name(code))
            .setItems(arrayOf("When pressed: ${b.press.label}", "When held: ${b.hold.label}", "Test press", "Test hold", "Stop using this button")) { _, which ->
                when (which) {
                    0 -> pickAction("When pressed", b.press) { refused(prefs.setBinding(code, b.copy(press = it))); render(keep) }
                    1 -> pickAction("When held", b.hold) { refused(prefs.setBinding(code, b.copy(hold = it))); render(keep) }
                    2 -> testAction(b.press)
                    3 -> testAction(b.hold)
                    4 -> { refused(prefs.setBinding(code, null)); render(keep) }
                }
            }.show()
    }

    private fun testAction(action: Action) {
        val service = BacklightService.instance
        if (service != null) service.performAction(action) else explainService()
    }

    private fun pickAction(title: String, current: Action, onPick: (Action) -> Unit) {
        val actions = Action.entries
        dialog(title)
            .setSingleChoiceItems(actions.map { it.label }.toTypedArray(), actions.indexOf(current)) { dlg, which ->
                dlg.dismiss(); onPick(actions[which])
            }.show()
    }

    private fun learnButton() {
        BacklightService.learning = true
        learnDialog = dialog("Add a button")
            .setMessage("Press the remote button you want to use.\n\n(The arrows, OK, Back and Home can't be used.)")
            .setNegativeButton("Cancel", null)
            .setOnDismissListener { BacklightService.learning = false; learnDialog = null }
            .create().also { dlg ->
                dlg.setOnKeyListener { _, code, ev ->
                    if (ev.action == KeyEvent.ACTION_UP && code !in Keys.RESERVED) {
                        dlg.dismiss()
                        // A button that is already bound just opens its editor; a new one is added if there is room.
                        val notAdded = prefs.bindings()[code] == null &&
                            refused(prefs.setBinding(code, Binding(Action.TOGGLE_POWER, Action.NONE)))
                        render()
                        if (!notAdded) editBinding(code)
                        true
                    } else {
                        false
                    }
                }
                dlg.show()
            }
    }

    // --- dialogs ---------------------------------------------------------------------------------

    private fun dialog(title: String) =
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title)

    /** Shown when something needs the accessibility service, which isn't running. */
    private fun explainService() {
        dialog("Remote service required")
            .setMessage(
                "Run tools/install-tv.sh from the repo on a computer with adb. It enables the Backlight accessibility " +
                    "service, which shows the light controls and lets the remote's buttons work everywhere.",
            )
            .setPositiveButton("OK", null).show()
    }
}
