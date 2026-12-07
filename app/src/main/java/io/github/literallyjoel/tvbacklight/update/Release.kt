package io.github.literallyjoel.tvbacklight.update

import org.json.JSONException
import org.json.JSONObject

/** One file attached to a GitHub release. [id] is what the asset API URL is built from. */
data class ReleaseAsset(val id: Long, val name: String, val size: Long)

/**
 * The newest release that carries a build of the app.
 * [versionCode] comes from the APK's name (`tv-backlight-<N>.apk`), which is the number Android compares.
 */
data class Release(
    val tag: String,
    val versionCode: Int,
    val apk: ReleaseAsset,
    val checksum: ReleaseAsset,
)

/** Pure release-selection logic. No Android types, so it runs in plain JUnit. */
object ReleaseParser {
    private val APK_NAME = Regex("""tv-backlight-(\d{1,9})\.apk""")

    /** Reads GitHub's `GET /releases/latest` response. */
    fun parse(json: String): Release {
        val bad = UpdateException("GitHub sent a response Backlight couldn't read.")
        val root = try { JSONObject(json) } catch (_: JSONException) { throw bad }
        val tag = (root.opt("tag_name") as? String)?.takeIf { it.isNotBlank() } ?: throw bad
        val assets = root.optJSONArray("assets")?.let { a -> (0 until a.length()).mapNotNull { asset(a.optJSONObject(it)) } }
        return select(tag, assets.orEmpty())
    }

    /** Chooses the APK with the highest version code, and its `.sha256` file. Other assets are ignored. */
    fun select(tag: String, assets: List<ReleaseAsset>): Release {
        val (code, apk) = assets
            .mapNotNull { asset -> APK_NAME.matchEntire(asset.name)?.let { m -> m.groupValues[1].toInt() to asset } }
            .maxByOrNull { it.first }
            ?: throw UpdateException("The latest release has no Backlight APK.")
        val checksum = assets.firstOrNull { it.name == "tv-backlight-$code.apk.sha256" }
            ?: throw UpdateException("The latest release has no checksum file.")
        return Release(tag = tag, versionCode = code, apk = apk, checksum = checksum)
    }

    /** An asset with a whole-number id and a name; anything else is skipped. */
    private fun asset(obj: JSONObject?): ReleaseAsset? {
        val id = (obj?.opt("id") as? Number)?.takeIf { it is Int || it is Long } ?: return null
        val name = obj.opt("name") as? String ?: return null
        return ReleaseAsset(id = id.toLong(), name = name, size = (obj.opt("size") as? Number)?.toLong() ?: 0L)
    }
}
