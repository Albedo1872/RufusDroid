package com.rufusdroid.app.engine

import kotlinx.coroutines.ensureActive
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

data class ChecksumResult(
    val md5: String,
    val sha256: String
)

object ChecksumCalculator {
    suspend fun compute(
        source: ImageSource,
        onProgress: (Float) -> Unit
    ): ChecksumResult {
        val md5 = MessageDigest.getInstance("MD5")
        val sha256 = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1024 * 1024) // 1 MB read buffer
        val total = source.sizeBytes
        var offset = 0L
        var lastEmitNs = System.nanoTime() - 120_000_000L

        while (offset < total) {
            coroutineContext.ensureActive()
            val toRead = minOf(buffer.size.toLong(), total - offset).toInt()
            val n = source.readAt(offset, buffer, 0, toRead)
            if (n <= 0) break
            md5.update(buffer, 0, n)
            sha256.update(buffer, 0, n)
            offset += n

            val now = System.nanoTime()
            if (offset >= total || now - lastEmitNs >= 120_000_000L) {
                onProgress((offset.toDouble() / maxOf(1L, total).toDouble()).toFloat().coerceIn(0f, 1f))
                lastEmitNs = now
            }
        }

        return ChecksumResult(
            md5 = toHex(md5.digest()),
            sha256 = toHex(sha256.digest())
        )
    }

    private fun toHex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        val hex = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(chars)
    }
}
