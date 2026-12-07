package io.github.literallyjoel.tvbacklight.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build

/**
 * PackageInstaller reports an update here. A pending-user-action result carries the system's
 * confirmation screen, which is shown on the TV. Declared in the manifest with exported=false.
 */
class InstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                Updates.onInstallPending(context, confirmationIntent(intent))
            PackageInstaller.STATUS_SUCCESS -> Updates.onInstallSucceeded()
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updates.onInstallFailed("The install was cancelled on the TV.")
            else -> {
                // The system's message can be long; keep the TV message short. It is never logged.
                val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.take(80)
                Updates.onInstallFailed(if (detail.isNullOrBlank()) "The install failed." else "The install failed: $detail")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun confirmationIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }

    companion object {
        const val ACTION = "io.github.literallyjoel.tvbacklight.update.INSTALL_RESULT"
    }
}
