package io.github.literallyjoel.tvbacklight.update

import java.io.InputStream
import java.security.MessageDigest

/** SHA-256 helpers for release checksums. Pure Kotlin. */
object Checksum {
    private val DIGEST = Regex("[0-9a-fA-F]{64}")

    /**
     * Reads the expected digest from a `.sha256` file. Accepts a bare digest or `sha256sum` output
     * (`<digest>  <file name>`). Returns the lowercase digest, or null when the file holds none.
     */
    fun parseExpected(text: String): String? {
        val first = text.trim().split(Regex("\\s+")).firstOrNull() ?: return null
        return first.takeIf { DIGEST.matches(it) }?.lowercase()
    }

    /** True when both are valid digests and equal, ignoring case. */
    fun matches(expected: String, actual: String): Boolean =
        DIGEST.matches(expected) && DIGEST.matches(actual) && expected.equals(actual, ignoreCase = true)

    /** SHA-256 of everything in [input], as lowercase hex. Reads in chunks; does not close the stream. */
    fun sha256Hex(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
