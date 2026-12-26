package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice
import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class UsbFsType(val code: Int, val label: String) {
    UNKNOWN(0, "Lainnya"),
    NTFS(1, "NTFS"),
    EXT4(2, "ext4"),
    FAT_EXFAT(3, "FAT/exFAT");

    companion object {
        fun fromCode(code: Int): UsbFsType = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

data class UsbPartitionInfo(
    val index: Int, // 1-based; 0 for superfloppy
    val startLba: Long,
    val sectorCount: Long,
    val fsType: UsbFsType,
    val fsLabel: String,
    val volumeLabel: String = "",
    val scheme: String = ""
) {
    val sizeBytes: Long get() = sectorCount * 512L
    val isSupported: Boolean get() = fsType != UsbFsType.UNKNOWN

    val displayTitle: String
        get() {
            val prefix = if (index == 0) "Raw" else "P$index"
            val lbl = volumeLabel.trim().takeIf { it.isNotEmpty() }?.let { " · $it" } ?: ""
            return "$prefix ($fsLabel$lbl)"
        }
}

/**
 * Pure-Kotlin MBR/GPT/superfloppy partition scanner for the in-app USB File Manager.
 */
object PartitionScanner {
    private const val SECTOR_SIZE = 512

    fun scan(device: RawBlockDevice): List<UsbPartitionInfo> {
        if (device.blockSize != SECTOR_SIZE || device.blockCount < 4L) return emptyList()
        val mbr = ByteArray(SECTOR_SIZE)
        device.readSectors(0L, 1, mbr, 0)
        val hasMbrSig = (mbr[510].toInt() and 0xFF) == 0x55 && (mbr[511].toInt() and 0xFF) == 0xAA

        // Check GPT first (LBA 1 = "EFI PART")
        val lba1 = ByteArray(SECTOR_SIZE)
        device.readSectors(1L, 1, lba1, 0)
        if (String(lba1, 0, 8, Charsets.US_ASCII) == "EFI PART") {
            val gptParts = parseGpt(device, lba1)
            if (gptParts.isNotEmpty()) return gptParts
        }

        // Check MBR primary entries
        if (hasMbrSig) {
            val mbrParts = parseMbr(device, mbr)
            if (mbrParts.isNotEmpty()) return mbrParts
        }

        // Fallback: superfloppy (filesystem starts directly at LBA 0)
        val (fsType, fsLabel, volLabel) = probeFs(device, 0L, device.blockCount)
        if (fsType != UsbFsType.UNKNOWN) {
            return listOf(
                UsbPartitionInfo(
                    index = 0,
                    startLba = 0L,
                    sectorCount = device.blockCount,
                    fsType = fsType,
                    fsLabel = fsLabel,
                    volumeLabel = volLabel,
                    scheme = "Raw"
                )
            )
        }
        return emptyList()
    }

    private fun parseGpt(device: RawBlockDevice, header: ByteArray): List<UsbPartitionInfo> {
        val hbuf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val entriesLba = hbuf.getLong(72)
        val numEntries = hbuf.getInt(80)
        val entrySize = hbuf.getInt(84)
        if (entriesLba <= 0L || numEntries <= 0 || numEntries > 256 || entrySize < 128 || entrySize % 8 != 0) {
            return emptyList()
        }
        val totalBytes = numEntries * entrySize
        val sectors = (totalBytes + SECTOR_SIZE - 1) / SECTOR_SIZE
        if (entriesLba + sectors > device.blockCount) return emptyList()
        val buf = ByteArray(sectors * SECTOR_SIZE)
        device.readSectors(entriesLba, sectors, buf, 0)
        val eb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)

        val out = mutableListOf<UsbPartitionInfo>()
        for (i in 0 until numEntries) {
            val off = i * entrySize
            var isZero = true
            for (b in 0 until 16) {
                if (buf[off + b] != 0.toByte()) {
                    isZero = false
                    break
                }
            }
            if (isZero) continue
            val start = eb.getLong(off + 32)
            val endInc = eb.getLong(off + 40)
            if (start <= 0L || endInc < start || endInc >= device.blockCount) continue
            val count = endInc - start + 1L
            val (fsType, fsLabel, volLabel) = probeFs(device, start, count)
            val gptName = readUtf16LeName(buf, off + 56, 72)
            val displayLabel = volLabel.ifEmpty {
                if (gptName == "Basic data partition" || gptName == "Linux filesystem") "" else gptName
            }
            out.add(
                UsbPartitionInfo(
                    index = out.size + 1,
                    startLba = start,
                    sectorCount = count,
                    fsType = fsType,
                    fsLabel = fsLabel,
                    volumeLabel = displayLabel,
                    scheme = "GPT"
                )
            )
        }
        return out
    }

    private fun parseMbr(device: RawBlockDevice, mbr: ByteArray): List<UsbPartitionInfo> {
        val buf = ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN)
        val out = mutableListOf<UsbPartitionInfo>()
        for (i in 0 until 4) {
            val off = 446 + i * 16
            val pType = mbr[off + 4].toInt() and 0xFF
            if (pType == 0x00 || pType == 0xEE || pType == 0x05 || pType == 0x0F) continue
            val start = buf.getInt(off + 8).toLong() and 0xFFFFFFFFL
            val count = buf.getInt(off + 12).toLong() and 0xFFFFFFFFL
            if (start == 0L || count == 0L || start + count > device.blockCount) continue
            val (fsType, fsLabel, volLabel) = probeFs(device, start, count)
            out.add(
                UsbPartitionInfo(
                    index = i + 1,
                    startLba = start,
                    sectorCount = count,
                    fsType = fsType,
                    fsLabel = fsLabel,
                    volumeLabel = volLabel,
                    scheme = "MBR"
                )
            )
        }
        return out
    }

    private fun probeFs(device: RawBlockDevice, startLba: Long, sectorCount: Long): Triple<UsbFsType, String, String> {
        val sec = ByteArray(SECTOR_SIZE)
        device.readSectors(startLba, 1, sec, 0)
        val oem = String(sec, 3, 8, Charsets.US_ASCII)
        if (oem == "EXFAT   ") return Triple(UsbFsType.FAT_EXFAT, "exFAT", "")
        if (oem == "NTFS    ") return Triple(UsbFsType.NTFS, "NTFS", "")
        val fat32 = String(sec, 82, 8, Charsets.US_ASCII)
        if (fat32 == "FAT32   ") {
            val lbl = String(sec, 71, 11, Charsets.US_ASCII).trim().let { if (it == "NO NAME") "" else it }
            return Triple(UsbFsType.FAT_EXFAT, "FAT32", lbl)
        }
        val fat16 = String(sec, 54, 8, Charsets.US_ASCII)
        if (fat16.startsWith("FAT")) {
            val lbl = String(sec, 43, 11, Charsets.US_ASCII).trim().let { if (it == "NO NAME") "" else it }
            return Triple(UsbFsType.FAT_EXFAT, fat16.trim(), lbl)
        }
        if (sectorCount >= 4L && startLba + 2L < device.blockCount) {
            device.readSectors(startLba + 2L, 1, sec, 0)
            if ((sec[56].toInt() and 0xFF) == 0x53 && (sec[57].toInt() and 0xFF) == 0xEF) {
                val end = (120 until 136).firstOrNull { sec[it] == 0.toByte() } ?: 136
                val lbl = String(sec, 120, end - 120, Charsets.UTF_8).trim()
                return Triple(UsbFsType.EXT4, "ext4", lbl)
            }
        }
        return Triple(UsbFsType.UNKNOWN, "Lainnya", "")
    }

    private fun readUtf16LeName(buf: ByteArray, offset: Int, maxBytes: Int): String {
        val sb = StringBuilder()
        var i = 0
        while (i + 1 < maxBytes) {
            val ch = ((buf[offset + i].toInt() and 0xFF) or ((buf[offset + i + 1].toInt() and 0xFF) shl 8)).toChar()
            if (ch == '\u0000') break
            sb.append(ch)
            i += 2
        }
        return sb.toString().trim()
    }
}
