package io.github.literallyjoel.tvbacklight.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ReleaseParserTest {

    private fun release(json: String) = ReleaseParser.parse(json)

    private fun failure(block: () -> Unit): String =
        assertThrows(UpdateException::class.java) { block() }.message.orEmpty()

    private val noApk = "The latest release has no Backlight APK."
    private val unreadable = "GitHub sent a response Backlight couldn't read."

    @Test
    fun picksTheApkAndChecksumFromAGitHubReleaseResponse() {
        val r = release(
            """
            {"tag_name":"v0.3.0","name":"0.3.0","draft":false,"assets":[
              {"id":1001,"name":"release-notes.txt","size":12,"url":"https://api.github.com/x"},
              {"id":1002,"name":"tv-backlight-17.apk","size":75000000},
              {"id":1003,"name":"tv-backlight-17.apk.sha256","size":90}
            ]}
            """.trimIndent(),
        )
        assertEquals("v0.3.0", r.tag)
        assertEquals(17, r.versionCode)
        assertEquals(ReleaseAsset(1002, "tv-backlight-17.apk", 75_000_000L), r.apk)
        assertEquals(ReleaseAsset(1003, "tv-backlight-17.apk.sha256", 90L), r.checksum)
    }

    @Test
    fun choosesTheHighestVersionWhenSeveralApksArePresent() {
        val r = ReleaseParser.select(
            "v1",
            listOf(
                ReleaseAsset(1, "tv-backlight-9.apk", 1),
                ReleaseAsset(2, "tv-backlight-9.apk.sha256", 1),
                ReleaseAsset(3, "tv-backlight-21.apk", 1),
                ReleaseAsset(4, "tv-backlight-21.apk.sha256", 1),
            ),
        )
        assertEquals(21, r.versionCode)
        assertEquals(3L, r.apk.id)
        assertEquals(4L, r.checksum.id)
    }

    @Test
    fun ignoresNamesThatOnlyLookLikeApks() {
        assertEquals(
            noApk,
            failure {
                ReleaseParser.select(
                    "v1",
                    listOf(
                        ReleaseAsset(1, "tv-backlight-5.apk.sha256", 1),
                        ReleaseAsset(2, "tv-backlight-5.apk.zip", 1),
                        ReleaseAsset(3, "other-5.apk", 1),
                        ReleaseAsset(4, "tv-backlight-x.apk", 1),
                    ),
                )
            },
        )
    }

    @Test
    fun aReleaseWithoutItsChecksumIsRefused() {
        assertEquals(
            "The latest release has no checksum file.",
            failure { ReleaseParser.select("v1", listOf(ReleaseAsset(1, "tv-backlight-5.apk", 1))) },
        )
    }

    @Test
    fun aResponseThatIsNotAReleaseIsBadResponse() {
        assertEquals(unreadable, failure { release("[]") })
        assertEquals(unreadable, failure { release("{not json") })
        assertEquals(unreadable, failure { release("""{"assets":[]}""") })
        assertEquals(unreadable, failure { release("""{"tag_name":5,"assets":[]}""") })
    }

    @Test
    fun assetsWithBadIdsAreIgnored() {
        assertEquals(
            noApk,
            failure {
                release(
                    """{"tag_name":"v1","assets":[{"id":1.5,"name":"tv-backlight-5.apk"},{"name":"tv-backlight-6.apk"}]}""",
                )
            },
        )
    }
}
