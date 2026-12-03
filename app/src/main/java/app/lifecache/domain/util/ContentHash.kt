package app.lifecache.domain.util

import java.io.InputStream
import java.security.MessageDigest

object ContentHash {
    const val HEAD_BYTES = 64 * 1024

    fun of(stream: InputStream, sizeBytes: Long): String {
        val digest = MessageDigest.getInstance("SHA-1")
        val buffer = ByteArray(8 * 1024)
        var remaining = HEAD_BYTES
        while (remaining > 0) {
            val read = stream.read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            digest.update(buffer, 0, read)
            remaining -= read
        }
        digest.update(sizeBytes.toString().toByteArray())
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun ofText(text: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(text.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
