package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom

/**
 * Pure Kotlin FAT32 formatter following Microsoft FAT32 File System Specification.
 */
object Fat32Formatter {
    private const val SECTOR_SIZE = 512
    private const val RESERVED_SECTORS = 32
    private const val NUM_FATS = 2
    private const val MIN_FAT32_CLUSTERS = 65_525L
    private const val MAX_FAT32_CLUSTERS = 0x0FFFFFF4L
    private val random = SecureRandom()

    suspend fun format(
        device: RawBlockDevice,
        layout: PartitionLayout,
        volumeLabel: String,
        requestedClusterBytes: Int, // 0 = auto
        logger: (String) -> Unit = {},
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ) {
        require(device.blockSize == SECTOR_SIZE) { "FAT32 membutuhkan sektor 512 byte." }
        val totalSectors = layout.sectorCount
        val totalBytes = totalSectors * SECTOR_SIZE.toLong()
        require(totalSectors <= 0xFFFFFFFFL) { "Partisi melebihi batas 32-bit FAT32 (2 TiB)." }

        val initialSpc = if (requestedClusterBytes > 0) {
            (requestedClusterBytes / SECTOR_SIZE).coerceIn(1, 128)
        } else {
            chooseAutoSectorsPerCluster(totalBytes)
        }

        // Ensure chosen cluster size yields >= 65525 clusters (step down if needed).
        var spc = highestPowerOfTwo(initialSpc)
        var fatSize32 = 0L
        var clusterCount = 0L
        while (spc >= 1) {
            val calc = computeGeometry(totalSectors, spc)
            fatSize32 = calc.first
            clusterCount = calc.second
            if (clusterCount in MIN_FAT32_CLUSTERS..MAX_FAT32_CLUSTERS) {
                break
            }
            spc = spc ushr 1
        }
        require(clusterCount >= MIN_FAT32_CLUSTERS) {
            "Partisi terlalu kecil untuk FAT32 (minimal ~33 MB). Ukuran sekarang: ${Formatters.formatBytes(totalBytes)}."
        }
        require(clusterCount <= MAX_FAT32_CLUSTERS) {
            "Partisi terlalu besar untuk ukuran cluster ini. Naikkan ukuran cluster atau gunakan exFAT."
        }
        if (requestedClusterBytes > 0 && spc * SECTOR_SIZE != requestedClusterBytes) {
            logger("FAT32: Ukuran cluster disesuaikan otomatis ke ${spc * SECTOR_SIZE} byte agar memenuhi syarat cluster minimum.")
        }

        val cleanLabel = sanitizeLabel(volumeLabel)
        val bpbLabelBytes = (cleanLabel.ifEmpty { "NO NAME" }).padEnd(11, ' ').substring(0, 11).toByteArray(Charsets.US_ASCII)
        val volumeId = random.nextInt() or 1

        val fat1Lba = layout.startLba + RESERVED_SECTORS
        val fat2Lba = fat1Lba + fatSize32
        val rootDirLba = fat2Lba + fatSize32

        logger(
            "FAT32: label='${cleanLabel.ifEmpty { "(tanpa label)" }}', cluster=${spc * SECTOR_SIZE}B, " +
                "clusters=$clusterCount, fatSize=$fatSize32 sektor"
        )

        // 1. Zero reserved region, FAT1, FAT2, and root directory cluster
        val totalZeroSectors = RESERVED_SECTORS + (fatSize32 * 2L) + spc
        onProgress(0.05f, "Membersihkan tabel FAT32...")
        PartitionTableWriter.wipeZero(device, layout.startLba, RESERVED_SECTORS.toLong())
        PartitionTableWriter.wipeZero(device, fat1Lba, fatSize32 * 2L + spc) { written ->
            val frac = 0.05f + 0.85f * (written.toFloat() / maxOf(1L, totalZeroSectors).toFloat())
            onProgress(frac.coerceIn(0.05f, 0.90f), "Menulis tabel FAT32...")
        }

        // 2. Write first sector of FAT1 and FAT2
        val fatSector0 = ByteArray(SECTOR_SIZE)
        ByteBuffer.wrap(fatSector0).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0, 0x0FFFFFF8) // Media type 0xF8
            putInt(4, 0x0FFFFFFF) // Clean shutdown EOC
            putInt(8, 0x0FFFFFFF) // Root directory (cluster 2) EOC
        }
        device.writeSectors(fat1Lba, 1, fatSector0, 0)
        device.writeSectors(fat2Lba, 1, fatSector0, 0)

        // 3. Write volume label directory entry in root cluster (if non-empty)
        if (cleanLabel.isNotEmpty()) {
            val rootSec0 = ByteArray(SECTOR_SIZE)
            bpbLabelBytes.copyInto(rootSec0, 0)
            rootSec0[11] = 0x08 // ATTR_VOLUME_ID
            ByteBuffer.wrap(rootSec0).order(ByteOrder.LITTLE_ENDIAN).apply {
                putShort(22, 0x0000) // DIR_WrtTime
                putShort(24, 0x0021) // DIR_WrtDate = 1980-01-01
            }
            device.writeSectors(rootDirLba, 1, rootSec0, 0)
        }

        // 4. Build Boot Sector (0), FSInfo (1), and Sector 2
        val boot = ByteArray(SECTOR_SIZE)
        val bbuf = ByteBuffer.wrap(boot).order(ByteOrder.LITTLE_ENDIAN)
        boot[0] = 0xEB.toByte()
        boot[1] = 0x58
        boot[2] = 0x90.toByte()
        "MSWIN4.1".toByteArray(Charsets.US_ASCII).copyInto(boot, 3)
        bbuf.putShort(11, SECTOR_SIZE.toShort())
        boot[13] = spc.toByte()
        bbuf.putShort(14, RESERVED_SECTORS.toShort())
        boot[16] = NUM_FATS.toByte()
        bbuf.putShort(17, 0) // RootEntCnt
        bbuf.putShort(19, 0) // TotSec16
        boot[21] = 0xF8.toByte() // Media
        bbuf.putShort(22, 0) // FATSz16
        bbuf.putShort(24, 63) // SecPerTrk
        bbuf.putShort(26, 255) // NumHeads
        bbuf.putInt(28, layout.startLba.toInt()) // HiddSec
        bbuf.putInt(32, totalSectors.toInt()) // TotSec32
        bbuf.putInt(36, fatSize32.toInt()) // FATSz32
        bbuf.putShort(40, 0) // ExtFlags
        bbuf.putShort(42, 0) // FSVer
        bbuf.putInt(44, 2) // RootClus
        bbuf.putShort(48, 1) // FSInfo
        bbuf.putShort(50, 6) // BkBootSec
        boot[64] = 0x80.toByte() // DrvNum
        boot[66] = 0x29 // BootSig
        bbuf.putInt(67, volumeId)
        bpbLabelBytes.copyInto(boot, 71)
        "FAT32   ".toByteArray(Charsets.US_ASCII).copyInto(boot, 82)
        boot[510] = 0x55
        boot[511] = 0xAA.toByte()

        val fsInfo = ByteArray(SECTOR_SIZE)
        val fbuf = ByteBuffer.wrap(fsInfo).order(ByteOrder.LITTLE_ENDIAN)
        fbuf.putInt(0, 0x41615252) // "RRaA"
        fbuf.putInt(484, 0x61417272) // "rrAa"
        fbuf.putInt(488, (clusterCount - 1L).toInt()) // Free_Count
        fbuf.putInt(492, 3) // Nxt_Free
        fsInfo[510] = 0x55
        fsInfo[511] = 0xAA.toByte()

        val sec2 = ByteArray(SECTOR_SIZE)
        sec2[510] = 0x55
        sec2[511] = 0xAA.toByte()

        onProgress(0.95f, "Menulis boot sector FAT32...")
        device.writeSectors(layout.startLba + 0L, 1, boot, 0)
        device.writeSectors(layout.startLba + 1L, 1, fsInfo, 0)
        device.writeSectors(layout.startLba + 2L, 1, sec2, 0)
        // Backup copies at sectors 6..8
        device.writeSectors(layout.startLba + 6L, 1, boot, 0)
        device.writeSectors(layout.startLba + 7L, 1, fsInfo, 0)
        device.writeSectors(layout.startLba + 8L, 1, sec2, 0)
        logger("FAT32: Format selesai.")
    }

    private fun computeGeometry(totalSectors: Long, spc: Int): Pair<Long, Long> {
        val tmpVal1 = totalSectors - RESERVED_SECTORS
        val tmpVal2 = ((256L * spc) + NUM_FATS) / 2L
        val fatSize = (tmpVal1 + tmpVal2 - 1L) / tmpVal2
        val dataSectors = totalSectors - (RESERVED_SECTORS + NUM_FATS * fatSize)
        val clusters = if (dataSectors > 0) dataSectors / spc else 0L
        return Pair(fatSize, clusters)
    }

    private fun chooseAutoSectorsPerCluster(totalBytes: Long): Int {
        val mb = totalBytes / (1024L * 1024L)
        return when {
            mb <= 260L -> 1    // 512 B
            mb <= 8192L -> 8   // 4 KB
            mb <= 16384L -> 16 // 8 KB
            mb <= 32768L -> 32 // 16 KB
            else -> 64         // 32 KB
        }
    }

    private fun highestPowerOfTwo(v: Int): Int {
        var p = 1
        while (p * 2 <= v) p *= 2
        return p
    }

    fun sanitizeLabel(input: String): String {
        val allowed = " _-!#\$%&()@^~{}"
        val sb = StringBuilder()
        for (ch in input.trim().uppercase()) {
            if (ch in 'A'..'Z' || ch in '0'..'9' || ch in allowed) {
                sb.append(ch)
            }
            if (sb.length >= 11) break
        }
        return sb.toString().trimEnd()
    }
}
