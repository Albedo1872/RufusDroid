package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom

/**
 * Pure Kotlin exFAT formatter following Microsoft exFAT File System Specification (Rev 1.00).
 */
object ExFatFormatter {
    private const val SECTOR_SIZE = 512
    private const val BYTES_PER_SECTOR_SHIFT = 9
    private const val NUMBER_OF_FATS = 1
    private const val FAT_OFFSET = 24L // Immediately after Main (0..11) & Backup (12..23) boot regions; 4K-aligned.
    private const val MAX_EXFAT_CLUSTERS = 0xFFFFFFF5L
    private val random = SecureRandom()

    suspend fun format(
        device: RawBlockDevice,
        layout: PartitionLayout,
        volumeLabel: String,
        requestedClusterBytes: Int, // 0 = auto
        logger: (String) -> Unit = {},
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ) {
        require(device.blockSize == SECTOR_SIZE) { "exFAT membutuhkan sektor 512 byte." }
        val volumeLength = layout.sectorCount
        val totalBytes = volumeLength * SECTOR_SIZE.toLong()

        val spcShift = if (requestedClusterBytes > 0) {
            shiftForClusterBytes(requestedClusterBytes).coerceIn(0, 8) // up to 128 KB (256 sectors)
        } else {
            chooseAutoClusterShift(totalBytes)
        }
        val spc = 1 shl spcShift
        val clusterBytes = spc * SECTOR_SIZE

        val estClusters = ((volumeLength - FAT_OFFSET) / spc).coerceAtMost(MAX_EXFAT_CLUSTERS)
        require(estClusters >= 16L) { "Partisi terlalu kecil untuk exFAT." }
        val fatLength = ((estClusters + 2L) * 4L + SECTOR_SIZE - 1L) / SECTOR_SIZE
        val align = maxOf(8L, spc.toLong())
        val clusterHeapOffset = ((FAT_OFFSET + fatLength + align - 1L) / align) * align
        require(volumeLength > clusterHeapOffset) { "Partisi terlalu kecil untuk exFAT." }
        val clusterCount = ((volumeLength - clusterHeapOffset) / spc).coerceAtMost(MAX_EXFAT_CLUSTERS)
        require(clusterCount >= 16L) { "Partisi terlalu kecil untuk exFAT (hanya $clusterCount cluster)." }

        // Build compressed Up-case table and compute cluster allocations
        val upcaseBytes = buildCompressedUpcaseTable()
        val upcaseChecksum = exfatChecksum32(upcaseBytes, skipBootFlags = false)

        val bitmapBytes = (clusterCount + 7L) / 8L
        val bitmapClusters = ((bitmapBytes + clusterBytes - 1L) / clusterBytes).toInt()
        val upcaseClusters = ((upcaseBytes.size.toLong() + clusterBytes - 1L) / clusterBytes).toInt()
        val rootClusters = 1

        val bitmapFirstCluster = 2L
        val upcaseFirstCluster = bitmapFirstCluster + bitmapClusters
        val rootFirstCluster = upcaseFirstCluster + upcaseClusters
        val usedClusters = (bitmapClusters + upcaseClusters + rootClusters).toLong()
        require(usedClusters < clusterCount) { "Partisi terlalu kecil untuk metadata exFAT." }

        val cleanLabel = sanitizeLabel(volumeLabel)
        val volumeSerial = random.nextInt() or 1
        val percentInUse = ((usedClusters * 100L) / clusterCount).toInt().coerceIn(0, 100)

        logger(
            "exFAT: label='${cleanLabel.ifEmpty { "(tanpa label)" }}', cluster=${clusterBytes}B, " +
                "clusters=$clusterCount, fatLen=$fatLength, heapOff=$clusterHeapOffset, " +
                "upcase=${upcaseBytes.size}B"
        )

        val fatLba = layout.startLba + FAT_OFFSET
        val heapLba = layout.startLba + clusterHeapOffset
        fun clusterToLba(cluster: Long): Long = heapLba + (cluster - 2L) * spc

        // 1. Zero FAT region & initial metadata clusters
        val metaSectors = usedClusters * spc
        val totalZero = fatLength + metaSectors
        onProgress(0.05f, "Membersihkan tabel FAT exFAT...")
        PartitionTableWriter.wipeZero(device, fatLba, fatLength) { written ->
            val frac = 0.05f + 0.70f * (written.toFloat() / maxOf(1L, totalZero).toFloat())
            onProgress(frac.coerceIn(0.05f, 0.75f), "Menulis tabel FAT exFAT...")
        }
        onProgress(0.78f, "Menulis bitmap, up-case, & direktori root...")
        PartitionTableWriter.wipeZero(device, heapLba, metaSectors)

        // 2. Write FAT chains for cluster 0, 1, bitmap, up-case, and root directory
        val totalFatEntries = (2L + usedClusters).toInt()
        val fatHeaderSectors = (totalFatEntries * 4 + SECTOR_SIZE - 1) / SECTOR_SIZE
        val fatBuf = ByteArray(fatHeaderSectors * SECTOR_SIZE)
        val fbuf = ByteBuffer.wrap(fatBuf).order(ByteOrder.LITTLE_ENDIAN)
        fbuf.putInt(0, 0xFFFFFFF8.toInt())
        fbuf.putInt(4, 0xFFFFFFFF.toInt())
        writeFatChain(fbuf, bitmapFirstCluster.toInt(), bitmapClusters)
        writeFatChain(fbuf, upcaseFirstCluster.toInt(), upcaseClusters)
        writeFatChain(fbuf, rootFirstCluster.toInt(), rootClusters)
        device.writeSectors(fatLba, fatHeaderSectors, fatBuf, 0)

        // 3. Write Allocation Bitmap (mark clusters 2 .. 2 + usedClusters - 1 as 1)
        val bitmapUsedBytes = ((usedClusters + 7L) / 8L).toInt()
        val bitmapWriteSectors = maxOf(1, (bitmapUsedBytes + SECTOR_SIZE - 1) / SECTOR_SIZE)
        val bmBuf = ByteArray(bitmapWriteSectors * SECTOR_SIZE)
        for (bit in 0 until usedClusters.toInt()) {
            bmBuf[bit ushr 3] = (bmBuf[bit ushr 3].toInt() or (1 shl (bit and 7))).toByte()
        }
        device.writeSectors(clusterToLba(bitmapFirstCluster), bitmapWriteSectors, bmBuf, 0)

        // 4. Write Up-case Table
        val upcaseWriteSectors = (upcaseBytes.size + SECTOR_SIZE - 1) / SECTOR_SIZE
        val upBuf = ByteArray(upcaseWriteSectors * SECTOR_SIZE)
        upcaseBytes.copyInto(upBuf, 0)
        device.writeSectors(clusterToLba(upcaseFirstCluster), upcaseWriteSectors, upBuf, 0)

        // 5. Write Root Directory entries
        val rootSec = ByteArray(SECTOR_SIZE)
        val rbuf = ByteBuffer.wrap(rootSec).order(ByteOrder.LITTLE_ENDIAN)
        var entryOff = 0

        // Optional Volume Label entry (0x83)
        if (cleanLabel.isNotEmpty()) {
            rootSec[entryOff] = 0x83.toByte()
            rootSec[entryOff + 1] = cleanLabel.length.toByte()
            for (i in cleanLabel.indices) {
                rbuf.putShort(entryOff + 2 + i * 2, cleanLabel[i].code.toShort())
            }
            entryOff += 32
        }

        // Mandatory Allocation Bitmap entry (0x81)
        rootSec[entryOff] = 0x81.toByte()
        rootSec[entryOff + 1] = 0x00 // BitmapFlags (first FAT)
        rbuf.putInt(entryOff + 20, bitmapFirstCluster.toInt())
        rbuf.putLong(entryOff + 24, bitmapBytes)
        entryOff += 32

        // Mandatory Up-case Table entry (0x82)
        rootSec[entryOff] = 0x82.toByte()
        rbuf.putInt(entryOff + 4, upcaseChecksum)
        rbuf.putInt(entryOff + 20, upcaseFirstCluster.toInt())
        rbuf.putLong(entryOff + 24, upcaseBytes.size.toLong())
        device.writeSectors(clusterToLba(rootFirstCluster), 1, rootSec, 0)

        // 6. Build Main Boot Region (12 sectors = 0..11) and copy to Backup Boot Region (12..23)
        onProgress(0.92f, "Menulis boot region exFAT...")
        val bootRegion = ByteArray(12 * SECTOR_SIZE)
        val bbuf = ByteBuffer.wrap(bootRegion).order(ByteOrder.LITTLE_ENDIAN)

        // Sector 0: Main Boot Sector
        bootRegion[0] = 0xEB.toByte()
        bootRegion[1] = 0x76
        bootRegion[2] = 0x90.toByte()
        "EXFAT   ".toByteArray(Charsets.US_ASCII).copyInto(bootRegion, 3)
        // 11..63 MustBeZero (already 0)
        bbuf.putLong(64, layout.startLba)
        bbuf.putLong(72, volumeLength)
        bbuf.putInt(80, FAT_OFFSET.toInt())
        bbuf.putInt(84, fatLength.toInt())
        bbuf.putInt(88, clusterHeapOffset.toInt())
        bbuf.putInt(92, clusterCount.toInt())
        bbuf.putInt(96, rootFirstCluster.toInt())
        bbuf.putInt(100, volumeSerial)
        bbuf.putShort(104, 0x0100) // FileSystemRevision 1.00
        bbuf.putShort(106, 0x0000) // VolumeFlags
        bootRegion[108] = BYTES_PER_SECTOR_SHIFT.toByte()
        bootRegion[109] = spcShift.toByte()
        bootRegion[110] = NUMBER_OF_FATS.toByte()
        bootRegion[111] = 0x80.toByte() // DriveSelect
        bootRegion[112] = percentInUse.toByte()
        bootRegion[510] = 0x55
        bootRegion[511] = 0xAA.toByte()

        // Sectors 1..8: Extended Boot Sectors (signature 0x55 0xAA at end of each sector)
        for (s in 1..8) {
            val base = s * SECTOR_SIZE
            bootRegion[base + 510] = 0x55
            bootRegion[base + 511] = 0xAA.toByte()
        }
        // Sectors 9 (OEM Parameters) & 10 (Reserved): stay all zero

        // Sector 11: Boot Checksum (128 repeated 32-bit LE copies)
        val bootChecksum = exfatChecksum32(bootRegion, length = 11 * SECTOR_SIZE, skipBootFlags = true)
        val cksumBase = 11 * SECTOR_SIZE
        for (i in 0 until (SECTOR_SIZE / 4)) {
            bbuf.putInt(cksumBase + i * 4, bootChecksum)
        }

        device.writeSectors(layout.startLba, 12, bootRegion, 0)
        device.writeSectors(layout.startLba + 12L, 12, bootRegion, 0)
        logger("exFAT: Format selesai.")
    }

    private fun writeFatChain(fbuf: ByteBuffer, firstCluster: Int, count: Int) {
        for (i in 0 until count) {
            val c = firstCluster + i
            val next = if (i + 1 < count) (c + 1) else 0xFFFFFFFF.toInt()
            fbuf.putInt(c * 4, next)
        }
    }

    /**
     * Generates a compact, spec-compliant compressed exFAT Up-case table for BMP code points.
     * Uses 0xFFFF escape + run-length for identity-mapped runs of length >= 3.
     */
    internal fun buildCompressedUpcaseTable(): ByteArray {
        val mapping = IntArray(0x10000) { it }
        for (cp in 0 until 0x10000) {
            if (cp in 0xD800..0xDFFF || cp == 0xFFFF) continue
            val up = Character.toUpperCase(cp)
            if (up != cp && up in 0 until 0xFFFF) {
                mapping[cp] = up
            }
        }
        var lastDiff = mapping.size - 1
        while (lastDiff >= 0 && mapping[lastDiff] == lastDiff) {
            lastDiff--
        }
        val n = lastDiff + 1
        val words = ArrayList<Int>(2048)
        var i = 0
        while (i < n) {
            if (mapping[i] == i) {
                var j = i
                while (j < n && mapping[j] == j && (j - i) < 0xFFFF) {
                    j++
                }
                val run = j - i
                if (run >= 3) {
                    words.add(0xFFFF)
                    words.add(run)
                    i = j
                    continue
                }
            }
            words.add(mapping[i])
            i++
        }
        val out = ByteArray(words.size * 2)
        val buf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        for (w in words) {
            buf.putShort(w.toShort())
        }
        return out
    }

    internal fun exfatChecksum32(
        data: ByteArray,
        length: Int = data.size,
        skipBootFlags: Boolean
    ): Int {
        var checksum = 0
        for (i in 0 until length) {
            if (skipBootFlags && (i == 106 || i == 107 || i == 112)) continue
            checksum = Integer.rotateRight(checksum, 1) + (data[i].toInt() and 0xFF)
        }
        return checksum
    }

    private fun chooseAutoClusterShift(totalBytes: Long): Int {
        val mb = totalBytes / (1024L * 1024L)
        return when {
            mb <= 256L -> 3     // 4 KB (8 sectors)
            mb <= 32768L -> 6   // 32 KB (64 sectors)
            else -> 8           // 128 KB (256 sectors)
        }
    }

    private fun shiftForClusterBytes(bytes: Int): Int {
        val spc = maxOf(1, bytes / SECTOR_SIZE)
        var shift = 0
        var v = 1
        while (v * 2 <= spc && shift < 8) {
            v *= 2
            shift++
        }
        return shift
    }

    fun sanitizeLabel(input: String): String {
        val forbidden = "<>:\"/\\|?*"
        val sb = StringBuilder()
        for (ch in input.trim()) {
            if (ch.code >= 0x20 && ch !in forbidden) {
                sb.append(ch)
            }
            if (sb.length >= 11) break
        }
        return sb.toString()
    }
}
