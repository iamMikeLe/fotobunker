package app.fotobunker.upload

import java.io.InputStream
import java.security.MessageDigest

object Sha256Hasher {
    private const val BUFFER_BYTES = 256 * 1024

    /** SHA-256 of the stream as lowercase hex, read in small pieces; the stream is not closed. */
    fun hex(
        stream: InputStream,
        onBytes: (Long) -> Unit = {},
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_BYTES)
        var total = 0L
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
            total += count
            onBytes(total)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
