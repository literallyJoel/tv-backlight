package io.github.literallyjoel.tvbacklight.update

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import io.github.literallyjoel.tvbacklight.BuildConfig
import io.github.literallyjoel.tvbacklight.Prefs
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/**
 * In-app updates: looks for a newer build on GitHub, downloads and verifies it, then hands it to
 * PackageInstaller. One instance per process, shared by the settings screen and the background
 * checks. The current state lives in memory; the last-check time and the last
 * notice are kept in [Prefs].
 */
object Updates {
    enum class Phase { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, VERIFYING, INSTALLING, AWAITING_CONFIRM, ERROR }

    /**
     * [latest] is the release on offer (kept through a failed install so it can be retried).
     * [percent] is set while downloading; [message] explains the last failure, short enough for a TV.
     */
    data class Status(
        val phase: Phase = Phase.IDLE,
        val latest: Release? = null,
        val percent: Int? = null,
        val message: String? = null,
        val lastCheckedMs: Long = 0L,
    ) {
        /** A release is on offer and nothing is running: [install] would start. */
        val canInstall: Boolean get() = latest != null && (phase == Phase.AVAILABLE || phase == Phase.ERROR)

        /** True while a step is running, so another one must wait. */
        val busy: Boolean
            get() = phase == Phase.CHECKING || phase == Phase.DOWNLOADING || phase == Phase.VERIFYING ||
                phase == Phase.INSTALLING || phase == Phase.AWAITING_CONFIRM
    }

    /**
     * Shows the on-screen "Backlight update available" notice. Returns true when it was shown.
     * Set by the service. Called on the main thread.
     */
    @Volatile
    var announce: (() -> Boolean)? = null

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "backlight-updates").apply { isDaemon = true } }
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val dailyTick = Runnable { runCheck(background = true) }

    @Volatile private var current = Status()
    @Volatile private var prefs: Prefs? = null
    @Volatile private var app: Context? = null
    @Volatile private var dailyRunning = false

    /** Records the application context and preferences. Safe to call more than once. */
    @Synchronized
    fun attach(context: Context) {
        if (prefs != null) return
        val application = context.applicationContext
        val p = Prefs(application)
        app = application
        prefs = p
        current = Status(lastCheckedMs = p.updateLastCheckMs)
    }

    fun status(): Status = current

    /** Called on the main thread after every change. */
    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    /** Checks GitHub now. Ignored while another step is running. */
    fun check() = runCheck(background = false)

    /**
     * Downloads, verifies and installs the release on offer. Ignored unless one is on offer.
     * The install itself is confirmed on the TV.
     */
    fun install() {
        val release = synchronized(this) {
            val s = current
            if (!s.canInstall) return
            current = s.copy(phase = Phase.DOWNLOADING, percent = 0, message = null)
            s.latest!!
        }
        notifyListeners()
        worker.execute { downloadAndInstall(release) }
    }

    /**
     * Starts the daily background check, first when the last successful check is a day old (or
     * soon, if never checked). Runs on the main thread's Handler, so it stops with the service.
     */
    fun startDailyChecks() {
        dailyRunning = true
        val last = current.lastCheckedMs
        val due = if (last == 0L) 0L else last + DAY_MS - System.currentTimeMillis()
        main.removeCallbacks(dailyTick)
        main.postDelayed(dailyTick, due.coerceAtLeast(FIRST_CHECK_DELAY_MS))
    }

    fun stopDailyChecks() {
        dailyRunning = false
        main.removeCallbacks(dailyTick)
    }

    /** Called by [InstallResultReceiver] when the system asks the user to confirm on the TV. */
    fun onInstallPending(context: Context, confirmation: Intent?) {
        update { it.copy(phase = Phase.AWAITING_CONFIRM, percent = null, message = null) }
        if (confirmation == null) {
            fail("The install prompt was missing. Try again.")
            return
        }
        runCatching { context.startActivity(confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { fail("Couldn't show the install prompt on the TV.") }
    }

    /** The new build is installed. The process restarts shortly after, so there is little to show. */
    fun onInstallSucceeded() {
        update { Status(phase = Phase.UP_TO_DATE, lastCheckedMs = it.lastCheckedMs) }
    }

    fun onInstallFailed(message: String) = fail(message)

    private fun runCheck(background: Boolean) {
        val started = synchronized(this) {
            if (current.busy) false else {
                current = current.copy(phase = Phase.CHECKING, message = null)
                true
            }
        }
        if (!started) {
            // A background check that found another step running retries later instead of ending the daily loop.
            if (background) scheduleNext(RETRY_MS)
            return
        }
        notifyListeners()
        worker.execute {
            val release = try {
                GitHubClient(source()).latestRelease()
            } catch (e: UpdateException) {
                checkFailed(e.message, background)
                return@execute
            } catch (_: Exception) {
                checkFailed(null, background)
                return@execute
            }
            val now = System.currentTimeMillis()
            prefs?.updateLastCheckMs = now
            val newer = release.versionCode > BuildConfig.VERSION_CODE
            update {
                if (newer) it.copy(phase = Phase.AVAILABLE, latest = release, percent = null, message = null, lastCheckedMs = now)
                else it.copy(phase = Phase.UP_TO_DATE, latest = null, percent = null, message = null, lastCheckedMs = now)
            }
            if (background) {
                if (newer) announceOnce(release)
                scheduleNext(DAY_MS)
            }
        }
    }

    private fun checkFailed(message: String?, background: Boolean) {
        update {
            it.copy(
                phase = Phase.ERROR,
                latest = null,
                percent = null,
                message = message ?: "Couldn't check for updates.",
            )
        }
        if (background) scheduleNext(RETRY_MS)
    }

    /** Shows the notice for a release once. The version is recorded only when the notice really showed. */
    private fun announceOnce(release: Release) {
        main.post {
            val p = prefs ?: return@post
            if (release.versionCode <= p.updateNoticeCode) return@post
            if (announce?.invoke() == true) p.updateNoticeCode = release.versionCode
        }
    }

    private fun downloadAndInstall(release: Release) {
        val context = app ?: return
        val dir = File(context.cacheDir, "updates").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() } // leftovers from an earlier attempt
        }
        val apk = File(dir, "tv-backlight-${release.versionCode}.apk")
        try {
            val client = GitHubClient(source())
            client.download(release.apk, apk) { percent -> update { it.copy(percent = percent) } }

            update { it.copy(phase = Phase.VERIFYING, percent = null) }
            val expected = Checksum.parseExpected(client.readText(release.checksum))
                ?: throw UpdateException("The release's checksum file is unreadable.")
            val actual = apk.inputStream().use { Checksum.sha256Hex(it) }
            if (!Checksum.matches(expected, actual)) {
                throw UpdateException("The download didn't match its checksum, so nothing was installed.")
            }

            update { it.copy(phase = Phase.INSTALLING) }
            Installer.commit(context, apk)
        } catch (e: UpdateException) {
            fail(e.message)
        } catch (_: IOException) {
            fail("Couldn't read the download. Try again.")
        } catch (_: Exception) {
            fail("The install couldn't start.")
        } finally {
            // PackageInstaller copies the APK into its session during commit, so the cached copy can go either way.
            apk.delete()
        }
    }

    private fun fail(message: String?) {
        update { it.copy(phase = Phase.ERROR, percent = null, message = message ?: "Something went wrong.") }
    }

    private fun scheduleNext(delayMs: Long) {
        main.post {
            if (dailyRunning) {
                main.removeCallbacks(dailyTick)
                main.postDelayed(dailyTick, delayMs)
            }
        }
    }

    private fun source(): UpdateSource =
        UpdateSource.configured(prefs?.updateToken) // TEMP(private-repo): the token is read here and only here.

    private fun update(change: (Status) -> Status) {
        synchronized(this) { current = change(current) }
        notifyListeners()
    }

    private fun notifyListeners() {
        main.post { listeners.forEach { it() } }
    }

    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val RETRY_MS = 60L * 60 * 1000
    private const val FIRST_CHECK_DELAY_MS = 60_000L
}
