package io.github.literallyjoel.tvbacklight.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Reads releases from the GitHub API over HTTPS. Blocking: call from a worker thread only.
 *
 * The token is sent only to api.github.com. Asset downloads redirect to a signed storage URL, and
 * that redirect is followed by hand without the token, because the storage host rejects a second
 * credential.
 */
class GitHubClient(private val source: UpdateSource) {

    fun latestRelease(): Release =
        ReleaseParser.parse(readText(source.latestReleaseUrl, ACCEPT_JSON, MAX_JSON_BYTES))

    /** A small text asset, such as a `.sha256` file. */
    fun readText(asset: ReleaseAsset): String = readText(source.assetUrl(asset.id), ACCEPT_OCTET, MAX_TEXT_BYTES)

    /**
     * Downloads [asset] to [dest] through a `.part` file, so a partial download never looks complete.
     * [onProgress] receives whole percentages, on the calling thread.
     */
    fun download(asset: ReleaseAsset, dest: File, onProgress: (Int) -> Unit) {
        val conn = connect(source.assetUrl(asset.id), ACCEPT_OCTET)
        val part = File(dest.parentFile, dest.name + ".part")
        try {
            var lastPercent = -1
            val done = conn.inputStream.use { input ->
                part.outputStream().use { out ->
                    copyLimited(input, out, TransferRules.byteLimit(asset.size), "The download is larger than the release lists.") { done ->
                        val percent = if (asset.size > 0) (done * 100 / asset.size).toInt() else return@copyLimited
                        if (percent != lastPercent) { lastPercent = percent; onProgress(percent) }
                    }
                }
            }
            if (asset.size > 0 && done != asset.size) throw IOException("Download ended early")
            dest.delete()
            if (!part.renameTo(dest)) throw IOException("Could not keep the download")
        } catch (e: UpdateException) {
            part.delete()
            throw e
        } catch (_: IOException) {
            part.delete()
            throw UpdateException("The download was interrupted. Check the TV's internet connection.")
        } finally {
            conn.disconnect()
        }
    }

    private fun readText(url: String, accept: String, limit: Long): String {
        val conn = connect(url, accept)
        try {
            val out = ByteArrayOutputStream()
            conn.inputStream.use { copyLimited(it, out, limit, "GitHub sent more data than expected.") }
            return out.toString(Charsets.UTF_8.name())
        } catch (_: IOException) {
            throw UpdateException(NETWORK_MESSAGE)
        } finally {
            conn.disconnect()
        }
    }

    /** Copies [input] to [out], refusing more than [limit] bytes (with [tooBig]); [onBytes] gets the running total. */
    private fun copyLimited(input: InputStream, out: OutputStream, limit: Long, tooBig: String, onBytes: (Long) -> Unit = {}): Long {
        val buffer = ByteArray(BUFFER_BYTES)
        var done = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return done
            if (done + read > limit) throw UpdateException(tooBig)
            out.write(buffer, 0, read)
            done += read
            onBytes(done)
        }
    }

    /** Opens [url], following redirects by hand. Returns a connection that answered 2xx. */
    private fun connect(url: String, accept: String): HttpURLConnection {
        var target = URL(url)
        for (hop in 0..MAX_REDIRECTS) {
            val authorized = target.host.equals(API_HOST, ignoreCase = true) // TEMP(private-repo)
            val conn = try {
                (target.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Accept", accept)
                    setRequestProperty("User-Agent", USER_AGENT)
                    if (authorized) source.authorization?.let { setRequestProperty("Authorization", it) } // TEMP(private-repo)
                }
            } catch (_: IOException) {
                throw UpdateException(NETWORK_MESSAGE)
            }
            val code = try {
                conn.responseCode
            } catch (_: IOException) {
                conn.disconnect()
                throw UpdateException(NETWORK_MESSAGE)
            }
            if (code in REDIRECT_CODES) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank() || hop == MAX_REDIRECTS) throw TransferRules.redirectRefused()
                target = TransferRules.redirectTarget(target, location)
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw failure(code, authorized)
            }
            return conn
        }
        throw UpdateException("GitHub redirected too many times.")
    }

    private fun failure(code: Int, authorized: Boolean): UpdateException = when (code) {
        401 -> UpdateException(
            if (authorized && source.authorization != null) "GitHub rejected the access token." else "GitHub refused the request.", // TEMP(private-repo): the token branch
        )
        403, 429 -> UpdateException("GitHub is limiting requests right now. Try again later.")
        404 -> UpdateException("No release was found. If the repository is private, it needs a token.")
        in 500..599 -> UpdateException("GitHub had a problem ($code). Try again later.")
        else -> UpdateException("GitHub returned an error ($code).")
    }

    private companion object {
        const val API_HOST = "api.github.com"
        const val USER_AGENT = "tv-backlight-updater"
        const val ACCEPT_JSON = "application/vnd.github+json"
        const val ACCEPT_OCTET = "application/octet-stream"
        const val NETWORK_MESSAGE = "Can't reach GitHub. Check the TV's internet connection."
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
        const val BUFFER_BYTES = 64 * 1024
        const val MAX_JSON_BYTES = 512 * 1024L
        const val MAX_TEXT_BYTES = 4 * 1024L
        const val MAX_REDIRECTS = 5
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
