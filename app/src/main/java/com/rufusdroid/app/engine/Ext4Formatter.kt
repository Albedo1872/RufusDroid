package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.security.SecureRandom
import kotlin.coroutines.coroutineContext

/**
 * ext4 quick-formatter backed by embedded e2fsprogs (libext2fs) via [NativeBridge].
 * Supports creating an optional root-level file (e.g. /persistence.conf for Debian/Kali Live).
 */
object Ext4Formatter {
    const val SECTOR_SIZE = 512
    const val MIN_EXT4_SECTORS = 16_384L // 8 MiB minimum
    private val random = SecureRandom()

    suspend fun format(
        device: RawBlockDevice,
        layout: PartitionLayout,
        volumeLabel: String,
        requestedBlockSizeBytes: Int = 0, // 0 = auto (4096)
        initialFileName: String? = null,
        initialFileContent: ByteArray? = null,
        logger: (String) -> Unit = {},
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ) {
        coroutineContext.ensureActive()
        if (!NativeBridge.isLoaded) {
            throw IOException("Engine ext4 native tidak tersedia: ${NativeBridge.loadError ?: "library tidak dimuat"}")
        }
        require(device.blockSize == SECTOR_SIZE) {
            "ext4 membutuhkan ukuran sektor 512 byte (drive ini ${device.blockSize} byte)."
        }
        require(layout.sectorCount >= MIN_EXT4_SECTORS) {
            "Partisi terlalu kecil untuk ext4 (minimal 8 MB)."
        }

        val fsBlockSize = when (requestedBlockSizeBytes) {
            1024, 2048, 4096 -> requestedBlockSizeBytes
            else -> 4096
        }
        val cleanLabel = sanitizeLabel(volumeLabel)
        val uuid = randomUuidV4()

        logger(
            "EXT4: libext2fs ${NativeBridge.e2fsprogsVersion}, label='${cleanLabel.ifEmpty { "(tanpa label)" }}', " +
                "blockSize=${fsBlockSize}B, start=${layout.startLba}, sectors=${layout.sectorCount}"
        )

        val job = coroutineContext[Job]
        val callback = NativeBlockCallback(
            device = device,
            isCancelledFn = { job?.isActive == false },
            onLogFn = logger,
            onProgressFn = onProgress
        )

        val rc = NativeBridge.nativeFormatExt4(
            blockSize = device.blockSize,
            partStartLba = layout.startLba,
            partSectorCount = layout.sectorCount,
            fsBlockSize = fsBlockSize,
            volumeLabel = cleanLabel,
            uuidBytes = uuid,
            initialFileName = initialFileName,
            initialFileContent = initialFileContent,
            callback = callback
        )

        if (rc == -99 || job?.isActive == false) {
            throw CancellationException("Format ext4 dibatalkan oleh pengguna.")
        }
        if (rc != 0) {
            val cause = callback.lastError
            val detail = cause?.message?.let { " ($it)" } ?: ""
            throw IOException("Format ext4 gagal (kode=$rc)$detail", cause)
        }
        onProgress(1.0f, "Format ext4 selesai.")
    }

    fun sanitizeLabel(input: String): String {
        val sb = StringBuilder()
        for (ch in input.trim()) {
            if (ch.code in 0x20..0x7E && ch != '/') {
                sb.append(ch)
            }
            if (sb.length >= 16) break
        }
        return sb.toString()
    }

    private fun randomUuidV4(): ByteArray {
        val b = ByteArray(16)
        random.nextBytes(b)
        b[6] = ((b[6].toInt() and 0x0F) or 0x40).toByte()
        b[8] = ((b[8].toInt() and 0x3F) or 0x80).toByte()
        return b
    }
}
