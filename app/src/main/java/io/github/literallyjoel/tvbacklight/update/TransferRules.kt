package io.github.literallyjoel.tvbacklight.update

import java.net.MalformedURLException
import java.net.URL

/** The updater's download rules, as plain functions so they can be tested without a network. */
internal object TransferRules {
    /** The most a download may be when GitHub doesn't list the asset's size. */
    const val UNLISTED_SIZE_LIMIT = 256L * 1024 * 1024

    /** Bytes a download may reach: the size the release lists. Nothing beyond it is written. */
    fun byteLimit(listedSize: Long): Long = if (listedSize > 0) listedSize else UNLISTED_SIZE_LIMIT

    /**
     * Where a redirect from [from] to [location] leads. Only https is followed, so a redirect can't
     * send the download to plain HTTP or to a non-HTTP scheme such as `file:` or `jar:`.
     */
    fun redirectTarget(from: URL, location: String): URL {
        val target = try {
            URL(from, location)
        } catch (_: MalformedURLException) {
            throw redirectRefused()
        }
        if (target.protocol != "https") throw redirectRefused()
        return target
    }

    fun redirectRefused() = UpdateException("GitHub sent a redirect Backlight couldn't follow.")
}
