package io.github.literallyjoel.tvbacklight.update

/**
 * Where updates come from. The GitHub owner and repository are named only here.
 *
 * [token] is a read-only GitHub token, needed only while the repository is private (see the
 * TEMP(private-repo) notes in README). A public repository works with no token.
 */
class UpdateSource(val owner: String, val repo: String, private val token: String?) { // TEMP(private-repo): token parameter

    val latestReleaseUrl: String get() = "$API/repos/$owner/$repo/releases/latest"

    /** The asset's API URL. With `Accept: application/octet-stream` this returns the file itself. */
    fun assetUrl(assetId: Long): String = "$API/repos/$owner/$repo/releases/assets/$assetId"

    /** `Authorization` header value, or null for an unauthenticated request. Never log this. */
    // TEMP(private-repo): delete this property with the token support.
    val authorization: String? get() = token?.let { "Bearer $it" }

    companion object {
        const val OWNER = "literallyjoel"
        const val REPO = "tv-backlight"
        private const val API = "https://api.github.com"

        /** The app's source. A blank [token] means no token. */
        fun configured(token: String?): UpdateSource = UpdateSource(OWNER, REPO, token?.takeIf { it.isNotBlank() }) // TEMP(private-repo)
    }
}
