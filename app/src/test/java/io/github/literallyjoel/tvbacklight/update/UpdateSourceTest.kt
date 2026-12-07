package io.github.literallyjoel.tvbacklight.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateSourceTest {

    @Test
    fun buildsTheReleaseAndAssetUrls() {
        val source = UpdateSource.configured(null)
        assertEquals("https://api.github.com/repos/literallyjoel/tv-backlight/releases/latest", source.latestReleaseUrl)
        assertEquals("https://api.github.com/repos/literallyjoel/tv-backlight/releases/assets/42", source.assetUrl(42L))
    }

    // TEMP(private-repo): the next two tests go with the token support.
    @Test
    fun noTokenMeansNoAuthorizationHeader() {
        assertNull(UpdateSource.configured(null).authorization)
        assertNull(UpdateSource.configured("   ").authorization)
    }

    // TEMP(private-repo)
    @Test
    fun aTokenIsSentAsABearerHeader() {
        assertEquals("Bearer abc123", UpdateSource.configured("abc123").authorization)
    }
}
