package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.TreeMap

/**
 * Lightweight read-only FAT16/FAT12 reader for inspecting Ventoy's 32 MB VTOYEFI partition.
 */
class Fat16Reader private constructor(
    private val device: RawBlockDevice,
    private val bytesPerSector: Int,
    private val sectorsPerCluster: Int,
    private val rootDirStartLba: Long,
    private val rootDirSectors: Int,
    private val dataStartLba: Long,
    private val fatTable: ByteArray,
    private val isFat12: Boolean,
    val volumeLabel: String
) {
    data class Entry(
        val shortName: String,
        val longName: String?,
        val isDir: Boolean,
        val firstCluster: Int,
        val fileSize: Long
    ) {
        fun matches(segment: String): Boolean {
            return segment.equals(shortName, ignoreCase = true) ||
                (longName != null && segment.equals(longName, ignoreCase = true))
        }
    }

    companion object {
        fun open(device: RawBlockDevice, partStartLba: Long, partSectorCount: Long): Fat16Reader? {
            if (device.blockSize != 512 || partSectorCount < 64L) return null
            if (partStartLba < 0L || partStartLba + partSectorCount > device.blockCount) return null

            val bpb = ByteArray(512)
            device.readSectors(partStartLba, 1, bpb, 0)
            if ((bpb[510].toInt() and 0xFF) != 0x55 || (bpb[511].toInt() and 0xFF) != 0xAA) return null

            val buf = ByteBuffer.wrap(bpb).order(ByteOrder.LITTLE_ENDIAN)
            val bytesPerSector = buf.getShort(11).toInt() and 0xFFFF
            val sectorsPerCluster = bpb[13].toInt() and 0xFF
            val reservedSectors = buf.getShort(14).toInt() and 0xFFFF
            val numFats = bpb[16].toInt() and 0xFF
            val rootEntryCount = buf.getShort(17).toInt() and 0xFFFF
            val totalSec16 = buf.getShort(19).toInt() and 0xFFFF
            val fatSize16 = buf.getShort(22).toInt() and 0xFFFF
            val totalSec32 = buf.getInt(32).toLong() and 0xFFFFFFFFL

            if (bytesPerSector != 512 || sectorsPerCluster == 0 || numFats == 0 || fatSize16 == 0 || rootEntryCount == 0) {
                return null
            }
            if (fatSize16 > 512) return null

            val totalSectors = if (totalSec16 != 0) totalSec16.toLong() else totalSec32
            val rootDirSectors = (rootEntryCount * 32 + bytesPerSector - 1) / bytesPerSector
            val dataSectors = totalSectors - (reservedSectors + numFats * fatSize16 + rootDirSectors)
            if (dataSectors <= 0) return null
            val clusterCount = dataSectors / sectorsPerCluster
            val isFat12 = clusterCount < 4085L

            val fatStartLba = partStartLba + reservedSectors
            val rootDirStartLba = fatStartLba + numFats.toLong() * fatSize16.toLong()
            val dataStartLba = rootDirStartLba + rootDirSectors

            val fatTable = ByteArray(fatSize16 * 512)
            device.readSectors(fatStartLba, fatSize16, fatTable, 0)

            val label = String(bpb, 43, 11, Charsets.US_ASCII).trim()
            return Fat16Reader(
                device = device,
                bytesPerSector = bytesPerSector,
                sectorsPerCluster = sectorsPerCluster,
                rootDirStartLba = rootDirStartLba,
                rootDirSectors = rootDirSectors,
                dataStartLba = dataStartLba,
                fatTable = fatTable,
                isFat12 = isFat12,
                volumeLabel = label
            )
        }
    }

    fun fileExists(path: String): Boolean = findEntry(path) != null

    fun readFile(path: String, maxBytes: Int = 4 * 1024 * 1024): ByteArray? {
        val entry = findEntry(path) ?: return null
        if (entry.isDir) return null
        val target = minOf(entry.fileSize, maxBytes.toLong()).toInt()
        if (target <= 0) return ByteArray(0)
        return readClusterChain(entry.firstCluster, target)
    }

    fun findEntry(path: String): Entry? {
        val segments = path.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return null
        var currentEntries = listRoot()
        var matched: Entry? = null
        for (i in segments.indices) {
            val seg = segments[i]
            val found = currentEntries.firstOrNull { it.matches(seg) } ?: return null
            if (i == segments.lastIndex) {
                matched = found
            } else {
                if (!found.isDir) return null
                currentEntries = listDirCluster(found.firstCluster)
            }
        }
        return matched
    }

    private fun listRoot(): List<Entry> {
        val raw = ByteArray(rootDirSectors * bytesPerSector)
        device.readSectors(rootDirStartLba, rootDirSectors, raw, 0)
        return parseDirectory(raw)
    }

    private fun listDirCluster(firstCluster: Int): List<Entry> {
        val raw = readClusterChain(firstCluster, 256 * 1024)
        return parseDirectory(raw)
    }

    private fun readClusterChain(firstCluster: Int, maxBytes: Int): ByteArray {
        val clusterBytes = sectorsPerCluster * bytesPerSector
        val maxRunClusters = maxOf(1, 128 / sectorsPerCluster) // up to 64 KB per SCSI READ
        val out = ByteArray(maxBytes)
        val tmp = ByteArray(maxRunClusters * clusterBytes)
        var written = 0
        var cluster = firstCluster
        var guard = 0
        while (written < maxBytes && cluster >= 2 && guard < 16384) {
            val runStart = cluster
            var runClusters = 1
            guard++
            var next = nextCluster(cluster)
            while (next == runStart + runClusters &&
                runClusters < maxRunClusters &&
                written + runClusters * clusterBytes < maxBytes &&
                guard < 16384
            ) {
                runClusters++
                guard++
                next = nextCluster(runStart + runClusters - 1)
            }
            val lba = dataStartLba + (runStart - 2L) * sectorsPerCluster
            val sectors = runClusters * sectorsPerCluster
            if (lba + sectors > device.blockCount) break
            device.readSectors(lba, sectors, tmp, 0)
            val copyLen = minOf(runClusters * clusterBytes, maxBytes - written)
            tmp.copyInto(out, written, 0, copyLen)
            written += copyLen
            if (next < 0) break
            cluster = next
        }
        return if (written == maxBytes) out else out.copyOf(written)
    }

    private fun nextCluster(cluster: Int): Int {
        return if (isFat12) {
            val off = cluster + (cluster / 2)
            if (off + 1 >= fatTable.size) return -1
            val raw = (fatTable[off].toInt() and 0xFF) or ((fatTable[off + 1].toInt() and 0xFF) shl 8)
            val value = if (cluster % 2 == 0) (raw and 0x0FFF) else (raw ushr 4)
            if (value >= 0x0FF8) -1 else value
        } else {
            val off = cluster * 2
            if (off + 1 >= fatTable.size) return -1
            val value = (fatTable[off].toInt() and 0xFF) or ((fatTable[off + 1].toInt() and 0xFF) shl 8)
            if (value >= 0xFFF8) -1 else value
        }
    }

    private fun parseDirectory(raw: ByteArray): List<Entry> {
        val result = mutableListOf<Entry>()
        val lfnParts = TreeMap<Int, String>()
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)

        var off = 0
        while (off + 32 <= raw.size) {
            val first = raw[off].toInt() and 0xFF
            if (first == 0x00) break
            if (first == 0xE5) {
                lfnParts.clear()
                off += 32
                continue
            }
            val attr = raw[off + 11].toInt() and 0xFF
            if (attr == 0x0F) {
                val seq = first and 0x1F
                val sb = StringBuilder(13)
                val offsets = intArrayOf(1, 3, 5, 7, 9, 14, 16, 18, 20, 22, 24, 28, 30)
                for (o in offsets) {
                    val ch = buf.getShort(off + o).toInt() and 0xFFFF
                    if (ch == 0x0000 || ch == 0xFFFF) break
                    sb.append(ch.toChar())
                }
                lfnParts[seq] = sb.toString()
            } else {
                val isVol = (attr and 0x08) != 0
                val isDir = (attr and 0x10) != 0
                if (!isVol) {
                    val base = String(raw, off, 8, Charsets.US_ASCII).trimEnd()
                    val ext = String(raw, off + 8, 3, Charsets.US_ASCII).trimEnd()
                    val shortName = if (ext.isNotEmpty()) "$base.$ext" else base
                    val longName = if (lfnParts.isNotEmpty()) lfnParts.values.joinToString("") else null
                    val firstCluster = buf.getShort(off + 26).toInt() and 0xFFFF
                    val fileSize = buf.getInt(off + 28).toLong() and 0xFFFFFFFFL
                    result.add(Entry(shortName, longName, isDir, firstCluster, fileSize))
                }
                lfnParts.clear()
            }
            off += 32
        }
        return result
    }
}
