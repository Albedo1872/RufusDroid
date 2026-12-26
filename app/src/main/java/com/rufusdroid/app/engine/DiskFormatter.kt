package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

enum class FormatOperation(val label: String) {
    QUICK_FORMAT("Format Cepat"),
    WIPE_ONLY("Hapus Partisi (Wipe 1 MB)")
}

enum class TargetFilesystem(val label: String) {
    EXFAT("exFAT"),
    FAT32("FAT32"),
    NTFS("NTFS"),
    EXT4("ext4")
}

data class FormatRequest(
    val operation: FormatOperation = FormatOperation.QUICK_FORMAT,
    val scheme: PartitionScheme = PartitionScheme.MBR,
    val filesystem: TargetFilesystem = TargetFilesystem.EXFAT,
    val clusterSizeBytes: Int = 0, // 0 = auto
    val align4k: Boolean = true,
    val volumeLabel: String = "RUFUSDROID"
)

object DiskFormatter {
    suspend fun execute(
        device: RawBlockDevice,
        request: FormatRequest,
        logger: (String) -> Unit = {},
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ) {
        coroutineContext.ensureActive()
        onProgress(0.02f, "Menghapus tabel partisi lama...")
        PartitionTableWriter.wipePartitionTables(device, logger)

        if (request.operation == FormatOperation.WIPE_ONLY) {
            onProgress(0.90f, "Menyinkronkan cache...")
            device.syncCache()
            onProgress(1.0f, "Tabel partisi berhasil dihapus.")
            logger("WIPE: Selesai menghapus tabel partisi.")
            return
        }

        val layout = PartitionTableWriter.computeSinglePartitionLayout(
            blockCount = device.blockCount,
            scheme = request.scheme,
            align4k = request.align4k
        )

        when (request.scheme) {
            PartitionScheme.MBR -> {
                val type = when (request.filesystem) {
                    TargetFilesystem.EXFAT, TargetFilesystem.NTFS -> PartitionTableWriter.MBR_TYPE_NTFS_EXFAT
                    TargetFilesystem.FAT32 -> PartitionTableWriter.MBR_TYPE_FAT32_LBA
                    TargetFilesystem.EXT4 -> PartitionTableWriter.MBR_TYPE_LINUX
                }
                PartitionTableWriter.writeMbr(device, layout, type, logger)
            }
            PartitionScheme.GPT -> {
                if (request.filesystem == TargetFilesystem.EXT4) {
                    PartitionTableWriter.writeGpt(
                        device = device,
                        layout = layout,
                        partitionName = "Linux filesystem",
                        logger = logger,
                        typeGuid = PartitionTableWriter.GPT_TYPE_LINUX_FS
                    )
                } else {
                    PartitionTableWriter.writeGpt(device, layout, "Basic data partition", logger)
                }
            }
        }

        when (request.filesystem) {
            TargetFilesystem.EXFAT -> ExFatFormatter.format(
                device = device,
                layout = layout,
                volumeLabel = request.volumeLabel,
                requestedClusterBytes = request.clusterSizeBytes,
                logger = logger,
                onProgress = onProgress
            )
            TargetFilesystem.FAT32 -> Fat32Formatter.format(
                device = device,
                layout = layout,
                volumeLabel = request.volumeLabel,
                requestedClusterBytes = request.clusterSizeBytes,
                logger = logger,
                onProgress = onProgress
            )
            TargetFilesystem.NTFS -> NtfsFormatter.format(
                device = device,
                layout = layout,
                volumeLabel = request.volumeLabel,
                requestedClusterBytes = request.clusterSizeBytes,
                logger = logger,
                onProgress = onProgress
            )
            TargetFilesystem.EXT4 -> Ext4Formatter.format(
                device = device,
                layout = layout,
                volumeLabel = request.volumeLabel,
                requestedBlockSizeBytes = request.clusterSizeBytes,
                logger = logger,
                onProgress = onProgress
            )
        }

        coroutineContext.ensureActive()
        onProgress(0.98f, "Menyinkronkan cache...")
        device.syncCache()
        onProgress(1.0f, "Format selesai!")
    }
}
