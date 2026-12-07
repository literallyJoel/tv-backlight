package io.github.literallyjoel.tvbacklight.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class ChecksumTest {

    private val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val empty = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

    @Test
    fun hashesStreamsWithSha256() {
        assertEquals(abc, Checksum.sha256Hex(ByteArrayInputStream("abc".toByteArray())))
        assertEquals(empty, Checksum.sha256Hex(ByteArrayInputStream(ByteArray(0))))
    }

    @Test
    fun hashesInputLargerThanOneChunk() {
        val big = ByteArray(300_000) { (it % 251).toByte() }
        val expected = java.security.MessageDigest.getInstance("SHA-256").digest(big)
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, Checksum.sha256Hex(ByteArrayInputStream(big)))
    }

    @Test
    fun readsSha256sumOutputAndBareDigests() {
        assertEquals(abc, Checksum.parseExpected("$abc  tv-backlight-5.apk\n"))
        assertEquals(abc, Checksum.parseExpected(abc))
        assertEquals(abc, Checksum.parseExpected("  ${abc.uppercase()} *tv-backlight-5.apk"))
    }

    @Test
    fun rejectsFilesWithoutADigest() {
        assertNull(Checksum.parseExpected(""))
        assertNull(Checksum.parseExpected("not a digest"))
        assertNull(Checksum.parseExpected(abc.dropLast(1)))
        assertNull(Checksum.parseExpected("g" + abc.drop(1)))
        assertNull(Checksum.parseExpected("<html>404</html>"))
    }

    @Test
    fun comparesDigestsIgnoringCaseAndRefusesBadInput() {
        assertTrue(Checksum.matches(abc, abc.uppercase()))
        assertFalse(Checksum.matches(abc, empty))
        assertFalse(Checksum.matches(abc, abc.dropLast(2)))
        assertFalse(Checksum.matches("", ""))
    }
}
