package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * Inspects a raw block device to determine whether Ventoy is installed,
 * reading its partition scheme, version, partition-1 filesystem, and Secure Boot status.
 */
object VentoyDetector {
    private const val EXPECTED_VTOYEFI_SECTORS = 65536L
    private val VERSION_REGEX = Regex("VENTOY_VERSION\\s*=\\s*[\"']?([0-9]+\\.[0-9]+\\.[0-9A-Za-z._-]+)[\"']?")

    fun detect(device: RawBlockDevice, meta: VentoyAssetMeta? = null): VentoyDiskInfo? {
        if (device.blockSize != 512 || device.blockCount < EXPECTED_VTOYEFI_SECTORS + 2048L) {
            return null
        }

        val mbr = ByteArray(512)
        device.readSectors(0L, 1, mbr, 0)
        if ((mbr[510].toInt() and 0xFF) != 0x55 || (mbr[511].toInt() and 0xFF) != 0xAA) {
            return null
        }

        val isGpt = (mbr[450].toInt() and 0xFF) == 0xEE
        val parsed = if (isGpt) findGptPartitions(device) else findMbrPartitions(mbr)
        val (scheme, p1Start, p1Count, p2Start, p2Count) = parsed ?: return null

        val expectedSize = meta?.part2Sectors ?: EXPECTED_VTOYEFI_SECTORS
        if (p2Count != expectedSize && p2Count != EXPECTED_VTOYEFI_SECTORS) {
            return null
        }

        val fat = Fat16Reader.open(device, p2Start, p2Count) ?: return null
        val isVtoyLabel = fat.volumeLabel.equals("VTOYEFI", ignoreCase = true)
        val version = readVersion(fat) ?: if (isVtoyLabel) "unknown" else return null

        if (!isVtoyLabel && version == "unknown") return null

        val secureBoot = detectSecureBoot(fat, meta)
        val part1Fs = if (p1Count > 0L && p1Start > 0L && p1Start < device.blockCount) {
            detectPartitionFs(device, p1Start)
        } else null

        return VentoyDiskInfo(
            version = version,
            scheme = scheme,
            secureBoot = secureBoot,
            part1StartLba = p1Start,
            part1SectorCount = p1Count,
            part1Fs = part1Fs,
            part2StartLba = p2Start,
            part2SectorCount = p2Count
        )
    }

    private data class ParsedParts(
        val scheme: PartitionScheme,
        val p1Start: Long,
        val p1Count: Long,
        val p2Start: Long,
        val p2Count: Long
    )

    private fun findMbrPartitions(mbr: ByteArray): ParsedParts? {
        val buf = ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN)
        val p1Start = buf.getInt(446 + 8).toLong() and 0xFFFFFFFFL
        val p1Count = buf.getInt(446 + 12).toLong() and 0xFFFFFFFFL

        val p2Type = mbr[462 + 4].toInt() and 0xFF
        val p2Start = buf.getInt(462 + 8).toLong() and 0xFFFFFFFFL
        val p2Count = buf.getInt(462 + 12).toLong() and 0xFFFFFFFFL

        if (p2Type != 0xEF || p2Start == 0L || p2Count == 0L) return null
        return ParsedParts(PartitionScheme.MBR, p1Start, p1Count, p2Start, p2Count)
    }

    private fun findGptPartitions(device: RawBlockDevice): ParsedParts? {
        val header = ByteArray(512)
        device.readSectors(1L, 1, header, 0)
        if (String(header, 0, 8, Charsets.US_ASCII) != "EFI PART") return null
        val hbuf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val entriesLba = hbuf.getLong(72)
        val numEntries = minOf(hbuf.getInt(80), 16)
        val entrySize = hbuf.getInt(84)
        if (entrySize != 128 || entriesLba < 2L || numEntries < 2) return null

        val sectorsToRead = (numEntries * entrySize + 511) / 512
        val entries = ByteArray(sectorsToRead * 512)
        device.readSectors(entriesLba, sectorsToRead, entries, 0)
        val ebuf = ByteBuffer.wrap(entries).order(ByteOrder.LITTLE_ENDIAN)

        val p1Start = ebuf.getLong(32)
        val p1End = ebuf.getLong(40)
        val p1Count = if (p1Start > 0L && p1End >= p1Start) p1End - p1Start + 1L else 0L

        for (i in 1 until numEntries) {
            val base = i * 128
            val start = ebuf.getLong(base + 32)
            val end = ebuf.getLong(base + 40)
            if (start == 0L || end < start) continue
            val count = end - start + 1L
            val nameSb = StringBuilder()
            for (c in 0 until 36) {
                val ch = ebuf.getShort(base + 56 + c * 2).toInt() and 0xFFFF
                if (ch == 0) break
                nameSb.append(ch.toChar())
            }
            val name = nameSb.toString()
            if (name.equals("VTOYEFI", ignoreCase = true) || count == EXPECTED_VTOYEFI_SECTORS) {
                return ParsedParts(PartitionScheme.GPT, p1Start, p1Count, start, count)
            }
        }
        return null
    }

    private fun readVersion(fat: Fat16Reader): String? {
        fat.readFile("/ventoy/version", maxBytes = 128)?.let { bytes ->
            val v = String(bytes, Charsets.US_ASCII).trim()
            if (v.isNotEmpty() && v.length <= 32) return v
        }
        for (path in listOf("/grub/grub.cfg", "/grub/ventoy.cfg", "/grub/menu.cfg")) {
            val bytes = fat.readFile(path, maxBytes = 4 * 1024 * 1024) ?: continue
            val text = String(bytes, Charsets.ISO_8859_1)
            VERSION_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return null
    }

    private fun detectSecureBoot(fat: Fat16Reader, meta: VentoyAssetMeta?): Boolean? {
        if (meta != null && meta.sbBootx64Crc32 != meta.nosbBootx64Crc32 &&
            meta.sbBootx64Crc32 != 0L && meta.nosbBootx64Crc32 != 0L
        ) {
            val bootx64 = fat.readFile("/EFI/BOOT/BOOTX64.EFI", maxBytes = 8 * 1024 * 1024)
            if (bootx64 != null && bootx64.isNotEmpty()) {
                val crc = CRC32().apply { update(bootx64) }.value
                if (crc == meta.sbBootx64Crc32) return true
                if (crc == meta.nosbBootx64Crc32) return false
            }
        }
        if (fat.fileExists("/ENROLL_THIS_KEY_IN_MOKMANAGER.cer")) return true
        if (fat.fileExists("/EFI/BOOT/mmx64.efi")) return true
        if (fat.fileExists("/EFI/BOOT/grubx64_real.efi")) return true
        if (fat.fileExists("/EFI/BOOT/grubx64.efi")) return true
        return false
    }

    private fun detectPartitionFs(device: RawBlockDevice, startLba: Long): String? {
        val sec = ByteArray(512)
        device.readSectors(startLba, 1, sec, 0)
        val oem = String(sec, 3, 8, Charsets.US_ASCII)
        if (oem == "EXFAT   ") return "exFAT"
        if (oem == "NTFS    ") return "NTFS"
        val fat32 = String(sec, 82, 8, Charsets.US_ASCII)
        if (fat32 == "FAT32   ") return "FAT32"
        val fat16 = String(sec, 54, 8, Charsets.US_ASCII)
        if (fat16.startsWith("FAT")) return fat16.trim()
        if (startLba + 2L < device.blockCount) {
            device.readSectors(startLba + 2L, 1, sec, 0)
            if ((sec[56].toInt() and 0xFF) == 0x53 && (sec[57].toInt() and 0xFF) == 0xEF) {
                return "ext4"
            }
        }
        return null
    }
}
