package io.github.literallyjoel.tvbacklight.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.URL

class TransferRulesTest {

    private val api = URL("https://api.github.com/repos/o/r/releases/assets/1")

    @Test
    fun downloadsAreCappedAtTheListedSize() {
        assertEquals(4_096L, TransferRules.byteLimit(4_096L))
    }

    @Test
    fun anUnlistedSizeGetsACeiling() {
        assertEquals(TransferRules.UNLISTED_SIZE_LIMIT, TransferRules.byteLimit(0L))
        assertEquals(TransferRules.UNLISTED_SIZE_LIMIT, TransferRules.byteLimit(-1L))
    }

    @Test
    fun httpsRedirectsAreFollowed() {
        assertEquals(
            "https://objects.githubusercontent.com/signed?sig=x",
            TransferRules.redirectTarget(api, "https://objects.githubusercontent.com/signed?sig=x").toString(),
        )
        assertEquals("https://api.github.com/other", TransferRules.redirectTarget(api, "/other").toString())
    }

    @Test
    fun anythingButHttpsIsRefused() {
        listOf(
            "http://objects.githubusercontent.com/signed",
            "file:///etc/passwd",
            "ftp://example.com/a.apk",
            "jar:file:/data/app.jar!/a",
            "javascript:alert(1)",
        ).forEach { location ->
            assertThrows(location, UpdateException::class.java) { TransferRules.redirectTarget(api, location) }
        }
    }
}
