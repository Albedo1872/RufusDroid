package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import java.io.IOException
import kotlin.coroutines.coroutineContext

/**
 * NTFS quick-formatter backed by embedded ntfs-3g (mkntfs) via [NativeBridge].
 */
object NtfsFormatter {
    private const val SECTOR_SIZE = 512
    private const val MIN_NTFS_SECTORS = 4096L // 2 MiB minimum

    suspend fun format(
        device: RawBlockDevice,
        layout: PartitionLayout,
        volumeLabel: String,
        requestedClusterBytes: Int, // 0 = auto (4 KB)
        logger: (String) -> Unit = {},
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ) {
        coroutineContext.ensureActive()
        if (!NativeBridge.isLoaded) {
            throw IOException("Engine NTFS native tidak tersedia: ${NativeBridge.loadError ?: "library tidak dimuat"}")
        }
        require(device.blockSize == SECTOR_SIZE) {
            "NTFS membutuhkan ukuran sektor 512 byte (drive ini ${device.blockSize} byte)."
        }
        require(layout.sectorCount >= MIN_NTFS_SECTORS) {
            "Partisi terlalu kecil untuk NTFS (minimal 2 MB)."
        }

        val clusterBytes = if (requestedClusterBytes <= 0) {
            4096 // Standard Windows 10/11 default (supports volumes up to 16 TiB)
        } else {
            val clamped = requestedClusterBytes.coerceIn(SECTOR_SIZE, 64 * 1024)
            highestPowerOfTwo(clamped)
        }
        val cleanLabel = sanitizeLabel(volumeLabel)

        logger(
            "NTFS: ntfs-3g ${NativeBridge.ntfs3gVersion}, label='${cleanLabel.ifEmpty { "(tanpa label)" }}', " +
                "cluster=${if (clusterBytes == 0) "auto" else "${clusterBytes}B"}, " +
                "start=${layout.startLba}, sectors=${layout.sectorCount}"
        )

        val job = coroutineContext[Job]
        val callback = NativeBlockCallback(
            device = device,
            isCancelledFn = { job?.isActive == false },
            onLogFn = logger,
            onProgressFn = onProgress
        )

        val rc = NativeBridge.nativeFormatNtfs(
            blockSize = device.blockSize,
            partStartLba = layout.startLba,
            partSectorCount = layout.sectorCount,
            clusterSizeBytes = clusterBytes,
            volumeLabel = cleanLabel,
            callback = callback
        )

        if (rc == -99 || job?.isActive == false) {
            throw CancellationException("Format NTFS dibatalkan oleh pengguna.")
        }
        if (rc != 0) {
            val cause = callback.lastError
            val detail = cause?.message?.let { " ($it)" } ?: ""
            throw IOException("Format NTFS gagal (kode mkntfs=$rc)$detail", cause)
        }
        onProgress(1.0f, "Format NTFS selesai.")
        logger("NTFS: Format selesai.")
    }

    private fun highestPowerOfTwo(v: Int): Int {
        var p = SECTOR_SIZE
        while (p * 2 <= v) p *= 2
        return p
    }

    fun sanitizeLabel(input: String): String {
        val forbidden = "<>:\"/\\|?*"
        val sb = StringBuilder()
        for (ch in input.trim()) {
            if (ch.code >= 0x20 && ch !in forbidden) {
                sb.append(ch)
            }
            if (sb.length >= 32) break
        }
        return sb.toString()
    }
}
