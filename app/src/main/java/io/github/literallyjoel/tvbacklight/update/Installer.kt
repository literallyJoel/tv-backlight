package io.github.literallyjoel.tvbacklight.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import java.io.File

/**
 * Hands a verified APK to PackageInstaller. The result (including "confirm on the TV") arrives at
 * [InstallResultReceiver]. Blocking file copy: call from a worker thread.
 */
internal object Installer {

    /** Throws [UpdateException] when the session can't be created or written. */
    fun commit(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
        }
        val sessionId = try {
            installer.createSession(params)
        } catch (_: SecurityException) {
            throw UpdateException("Installing isn't allowed yet. Run tools/install-tv.sh once from a computer.")
        }
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val result = Intent(context, InstallResultReceiver::class.java)
                    .setAction(InstallResultReceiver.ACTION)
                    .setPackage(context.packageName)
                // Android fills the result into this intent, so the PendingIntent must be mutable.
                val pending = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    result,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.openSession(sessionId).use { it.abandon() } }
            if (e is UpdateException) throw e
            throw UpdateException("Could not start the install.")
        }
    }
}
