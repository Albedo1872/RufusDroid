package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice
import kotlinx.coroutines.ensureActive
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.zip.CRC32
import kotlin.coroutines.coroutineContext

enum class PartitionScheme(val label: String) {
    MBR("MBR (BIOS atau UEFI-CSM)"),
    GPT("GPT (UEFI)")
}

data class PartitionLayout(
    val startLba: Long,
    val sectorCount: Long
) {
    val endLbaInclusive: Long
        get() = startLba + sectorCount - 1L
}

data class MbrPartitionSpec(
    val layout: PartitionLayout,
    val partitionType: Byte,
    val bootFlag: Byte = 0x00
)

data class GptPartitionSpec(
    val layout: PartitionLayout,
    val typeGuid: ByteArray,
    val attributes: Long = 0L,
    val name: String = "Basic data partition"
)

object PartitionTableWriter {
    const val SECTOR_SIZE = 512
    const val MBR_TYPE_NTFS_EXFAT: Byte = 0x07
    const val MBR_TYPE_FAT32_LBA: Byte = 0x0C
    const val MBR_TYPE_LINUX: Byte = 0x83.toByte()
    const val MBR_TYPE_EFI_SYSTEM: Byte = 0xEF.toByte()
    private const val MBR_TYPE_GPT_PROTECTIVE: Byte = 0xEE.toByte()

    // Microsoft Basic Data Partition GUID: EBD0A0A2-B9E5-4433-87C0-68B6B72699C7 (mixed-endian)
    val GPT_TYPE_BASIC_DATA = byteArrayOf(
        0xA2.toByte(), 0xA0.toByte(), 0xD0.toByte(), 0xEB.toByte(),
        0xE5.toByte(), 0xB9.toByte(),
        0x33, 0x44,
        0x87.toByte(), 0xC0.toByte(),
        0x68, 0xB6.toByte(), 0xB7.toByte(), 0x26, 0x99.toByte(), 0xC7.toByte()
    )

    // Linux filesystem data GUID: 0FC63DAF-8483-4772-8E79-3D69D8477DE4 (mixed-endian)
    val GPT_TYPE_LINUX_FS = byteArrayOf(
        0xAF.toByte(), 0x3D, 0xC6.toByte(), 0x0F,
        0x83.toByte(), 0x84.toByte(),
        0x72, 0x47,
        0x8E.toByte(), 0x79,
        0x3D, 0x69, 0xD8.toByte(), 0x47, 0x7D, 0xE4.toByte()
    )

    // EFI System Partition GUID: C12A7328-F81F-11D2-BA4B-00A0C93EC93B (mixed-endian)
    val GPT_TYPE_ESP = byteArrayOf(
        0x28, 0x73, 0x2A, 0xC1.toByte(),
        0x1F, 0xF8.toByte(),
        0xD2.toByte(), 0x11,
        0xBA.toByte(), 0x4B,
        0x00, 0xA0.toByte(), 0xC9.toByte(), 0x3E, 0xC9.toByte(), 0x3B
    )

    private val random = SecureRandom()

    fun computeSinglePartitionLayout(
        blockCount: Long,
        scheme: PartitionScheme,
        align4k: Boolean
    ): PartitionLayout {
        val startLba = when {
            align4k -> 2048L // 1 MiB (strictly aligned to 4 KiB and flash erase blocks)
            scheme == PartitionScheme.GPT -> 34L
            else -> 63L
        }
        val reservedTail = if (scheme == PartitionScheme.GPT) 33L else 0L
        var usableEnd = blockCount - reservedTail
        if (align4k) {
            usableEnd = (usableEnd / 8L) * 8L
        }
        val count = usableEnd - startLba
        require(count > 0L) { "Kapasitas drive terlalu kecil untuk membuat partisi." }
        if (scheme == PartitionScheme.MBR) {
            require(blockCount <= 0x100000000L && count <= 0xFFFFFFFFL) {
                "Drive melebihi batas 2 TiB untuk MBR. Gunakan GPT."
            }
        }
        return PartitionLayout(startLba = startLba, sectorCount = count)
    }

    suspend fun wipeZero(
        device: RawBlockDevice,
        startLba: Long,
        sectorCount: Long,
        onSectorWritten: ((Long) -> Unit)? = null
    ) {
        val blockSize = device.blockSize
        val chunkSectors = maxOf(1, (64 * 1024) / blockSize)
        val zeros = ByteArray(chunkSectors * blockSize)
        var current = startLba
        var remaining = sectorCount
        var written = 0L
        while (remaining > 0L) {
            coroutineContext.ensureActive()
            val n = minOf(remaining, chunkSectors.toLong()).toInt()
            device.writeSectors(current, n, zeros, 0)
            current += n
            remaining -= n
            written += n
            onSectorWritten?.invoke(written)
        }
    }

    /**
     * Zeroes the first 1 MiB (LBA 0..2047) and the trailing 33 sectors (stale backup GPT header).
     */
    suspend fun wipePartitionTables(device: RawBlockDevice, logger: (String) -> Unit = {}) {
        require(device.blockSize == SECTOR_SIZE) {
            "Format/wipe saat ini hanya mendukung ukuran sektor 512 byte (drive ini ${device.blockSize} byte)."
        }
        val headSectors = minOf(2048L, device.blockCount)
        logger("PART: Menghapus $headSectors sektor awal (LBA 0..${headSectors - 1})...")
        wipeZero(device, 0L, headSectors)

        if (device.blockCount > headSectors + 33L) {
            val tailStart = device.blockCount - 33L
            logger("PART: Menghapus 33 sektor akhir (sisa backup GPT, LBA $tailStart)...")
            wipeZero(device, tailStart, 33L)
        }
    }

    fun writeMbr(
        device: RawBlockDevice,
        layout: PartitionLayout,
        partitionType: Byte,
        logger: (String) -> Unit = {}
    ) {
        require(device.blockSize == SECTOR_SIZE) { "MBR membutuhkan sektor 512 byte." }
        require(layout.startLba <= 0xFFFFFFFFL && layout.sectorCount <= 0xFFFFFFFFL) {
            "Partisi melebihi batas LBA 32-bit MBR."
        }

        val mbr = ByteArray(SECTOR_SIZE)
        val buf = ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN)

        // Random 4-byte disk signature at offset 440
        buf.putInt(440, random.nextInt() or 1)

        // Partition entry #1 at offset 446
        val p = 446
        mbr[p] = 0x00 // not active/bootable
        writeChs(mbr, p + 1, layout.startLba)
        mbr[p + 4] = partitionType
        writeChs(mbr, p + 5, layout.endLbaInclusive)
        buf.putInt(p + 8, layout.startLba.toInt())
        buf.putInt(p + 12, layout.sectorCount.toInt())

        // Boot signature
        mbr[510] = 0x55
        mbr[511] = 0xAA.toByte()

        device.writeSectors(0L, 1, mbr, 0)
        logger("PART: MBR ditulis (type=0x%02X, start=${layout.startLba}, count=${layout.sectorCount})".format(partitionType))
    }

    fun writeGpt(
        device: RawBlockDevice,
        layout: PartitionLayout,
        partitionName: String = "Basic data partition",
        logger: (String) -> Unit = {},
        typeGuid: ByteArray = GPT_TYPE_BASIC_DATA
    ) {
        require(device.blockSize == SECTOR_SIZE) { "GPT membutuhkan sektor 512 byte." }
        require(device.blockCount >= 128L) { "Drive terlalu kecil untuk GPT." }

        val lastLba = device.blockCount - 1L
        val firstUsable = 34L
        val lastUsable = lastLba - 33L
        require(layout.startLba >= firstUsable && layout.endLbaInclusive <= lastUsable) {
            "Layout partisi di luar area usable GPT ($firstUsable..$lastUsable)."
        }

        // 1. Protective MBR at LBA 0
        val pmbr = ByteArray(SECTOR_SIZE)
        val pbuf = ByteBuffer.wrap(pmbr).order(ByteOrder.LITTLE_ENDIAN)
        val p = 446
        pmbr[p] = 0x00
        pmbr[p + 1] = 0x00
        pmbr[p + 2] = 0x02
        pmbr[p + 3] = 0x00
        pmbr[p + 4] = MBR_TYPE_GPT_PROTECTIVE
        pmbr[p + 5] = 0xFF.toByte()
        pmbr[p + 6] = 0xFF.toByte()
        pmbr[p + 7] = 0xFF.toByte()
        pbuf.putInt(p + 8, 1)
        val pmbrSize = minOf(device.blockCount - 1L, 0xFFFFFFFFL).toInt()
        pbuf.putInt(p + 12, pmbrSize)
        pmbr[510] = 0x55
        pmbr[511] = 0xAA.toByte()
        device.writeSectors(0L, 1, pmbr, 0)

        // 2. Partition Entry Array (128 entries * 128 bytes = 16384 bytes = 32 sectors)
        val entries = ByteArray(128 * 128)
        val ebuf = ByteBuffer.wrap(entries).order(ByteOrder.LITTLE_ENDIAN)
        typeGuid.copyInto(entries, 0)
        randomGuidV4().copyInto(entries, 16)
        ebuf.putLong(32, layout.startLba)
        ebuf.putLong(40, layout.endLbaInclusive)
        ebuf.putLong(48, 0L) // attributes
        val trimmedName = partitionName.take(36)
        for (i in trimmedName.indices) {
            ebuf.putShort(56 + i * 2, trimmedName[i].code.toShort())
        }
        val entriesCrc = crc32(entries, 0, entries.size)

        val diskGuid = randomGuidV4()

        // 3. Primary GPT Header (LBA 1) & Array (LBA 2..33)
        val primaryHeader = buildGptHeader(
            currentLba = 1L,
            backupLba = lastLba,
            firstUsable = firstUsable,
            lastUsable = lastUsable,
            diskGuid = diskGuid,
            entriesLba = 2L,
            entriesCrc = entriesCrc
        )
        device.writeSectors(1L, 1, primaryHeader, 0)
        device.writeSectors(2L, 32, entries, 0)

        // 4. Backup GPT Array (lastLba - 32 .. lastLba - 1) & Header (lastLba)
        val backupEntriesLba = lastLba - 32L
        val backupHeader = buildGptHeader(
            currentLba = lastLba,
            backupLba = 1L,
            firstUsable = firstUsable,
            lastUsable = lastUsable,
            diskGuid = diskGuid,
            entriesLba = backupEntriesLba,
            entriesCrc = entriesCrc
        )
        device.writeSectors(backupEntriesLba, 32, entries, 0)
        device.writeSectors(lastLba, 1, backupHeader, 0)

        logger("PART: GPT ditulis (start=${layout.startLba}, end=${layout.endLbaInclusive}, count=${layout.sectorCount})")
    }


    fun writeMbrMulti(
        device: RawBlockDevice,
        partitions: List<MbrPartitionSpec>,
        bootCode: ByteArray? = null,
        diskSignature: Int? = null,
        logger: (String) -> Unit = {}
    ) {
        require(device.blockSize == SECTOR_SIZE) { "MBR membutuhkan sektor 512 byte." }
        require(partitions.size in 1..4) { "MBR hanya mendukung 1..4 partisi primer." }

        val mbr = ByteArray(SECTOR_SIZE)
        if (bootCode != null) {
            bootCode.copyInto(mbr, destinationOffset = 0, startIndex = 0, endIndex = minOf(440, bootCode.size))
        }
        val buf = ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(440, diskSignature ?: (random.nextInt() or 1))

        partitions.forEachIndexed { idx, spec ->
            require(spec.layout.startLba <= 0xFFFFFFFFL && spec.layout.sectorCount <= 0xFFFFFFFFL) {
                "Partisi #$idx melebihi batas LBA 32-bit MBR."
            }
            val p = 446 + idx * 16
            mbr[p] = spec.bootFlag
            writeChs(mbr, p + 1, spec.layout.startLba)
            mbr[p + 4] = spec.partitionType
            writeChs(mbr, p + 5, spec.layout.endLbaInclusive)
            buf.putInt(p + 8, spec.layout.startLba.toInt())
            buf.putInt(p + 12, spec.layout.sectorCount.toInt())
        }

        mbr[510] = 0x55
        mbr[511] = 0xAA.toByte()
        device.writeSectors(0L, 1, mbr, 0)
        logger("PART: MBR ditulis (${partitions.size} partisi)")
    }

    fun writeGptMulti(
        device: RawBlockDevice,
        partitions: List<GptPartitionSpec>,
        pmbrBootCode: ByteArray? = null,
        pmbrBootFlag: Byte = 0x00,
        logger: (String) -> Unit = {}
    ) {
        require(device.blockSize == SECTOR_SIZE) { "GPT membutuhkan sektor 512 byte." }
        require(device.blockCount >= 128L) { "Drive terlalu kecil untuk GPT." }
        require(partitions.size in 1..128) { "GPT mendukung 1..128 partisi." }

        val lastLba = device.blockCount - 1L
        val firstUsable = 34L
        val lastUsable = lastLba - 33L

        val pmbr = ByteArray(SECTOR_SIZE)
        if (pmbrBootCode != null) {
            pmbrBootCode.copyInto(pmbr, destinationOffset = 0, startIndex = 0, endIndex = minOf(440, pmbrBootCode.size))
        }
        val pbuf = ByteBuffer.wrap(pmbr).order(ByteOrder.LITTLE_ENDIAN)
        val p = 446
        pmbr[p] = pmbrBootFlag
        pmbr[p + 1] = 0x00
        pmbr[p + 2] = 0x02
        pmbr[p + 3] = 0x00
        pmbr[p + 4] = MBR_TYPE_GPT_PROTECTIVE
        pmbr[p + 5] = 0xFF.toByte()
        pmbr[p + 6] = 0xFF.toByte()
        pmbr[p + 7] = 0xFF.toByte()
        pbuf.putInt(p + 8, 1)
        val pmbrSize = minOf(device.blockCount - 1L, 0xFFFFFFFFL).toInt()
        pbuf.putInt(p + 12, pmbrSize)
        pmbr[510] = 0x55
        pmbr[511] = 0xAA.toByte()
        device.writeSectors(0L, 1, pmbr, 0)

        val entries = ByteArray(128 * 128)
        val ebuf = ByteBuffer.wrap(entries).order(ByteOrder.LITTLE_ENDIAN)
        partitions.forEachIndexed { idx, spec ->
            require(spec.typeGuid.size == 16) { "GUID harus 16 byte." }
            require(spec.layout.startLba >= firstUsable && spec.layout.endLbaInclusive <= lastUsable) {
                "Partisi #$idx di luar area usable GPT ($firstUsable..$lastUsable)."
            }
            val base = idx * 128
            spec.typeGuid.copyInto(entries, base)
            randomGuidV4().copyInto(entries, base + 16)
            ebuf.putLong(base + 32, spec.layout.startLba)
            ebuf.putLong(base + 40, spec.layout.endLbaInclusive)
            ebuf.putLong(base + 48, spec.attributes)
            val trimmedName = spec.name.take(36)
            for (i in trimmedName.indices) {
                ebuf.putShort(base + 56 + i * 2, trimmedName[i].code.toShort())
            }
        }
        val entriesCrc = crc32(entries, 0, entries.size)
        val diskGuid = randomGuidV4()

        val primaryHeader = buildGptHeader(1L, lastLba, firstUsable, lastUsable, diskGuid, 2L, entriesCrc)
        device.writeSectors(1L, 1, primaryHeader, 0)
        device.writeSectors(2L, 32, entries, 0)

        val backupEntriesLba = lastLba - 32L
        val backupHeader = buildGptHeader(lastLba, 1L, firstUsable, lastUsable, diskGuid, backupEntriesLba, entriesCrc)
        device.writeSectors(backupEntriesLba, 32, entries, 0)
        device.writeSectors(lastLba, 1, backupHeader, 0)

        logger("PART: GPT ditulis (${partitions.size} partisi)")
    }

    private fun buildGptHeader(
        currentLba: Long,
        backupLba: Long,
        firstUsable: Long,
        lastUsable: Long,
        diskGuid: ByteArray,
        entriesLba: Long,
        entriesCrc: Int
    ): ByteArray {
        val header = ByteArray(SECTOR_SIZE)
        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        "EFI PART".toByteArray(Charsets.US_ASCII).copyInto(header, 0)
        buf.putInt(8, 0x00010000) // Revision 1.0
        buf.putInt(12, 92)        // HeaderSize
        buf.putInt(16, 0)         // HeaderCRC32 placeholder
        buf.putInt(20, 0)         // Reserved
        buf.putLong(24, currentLba)
        buf.putLong(32, backupLba)
        buf.putLong(40, firstUsable)
        buf.putLong(48, lastUsable)
        diskGuid.copyInto(header, 56)
        buf.putLong(72, entriesLba)
        buf.putInt(80, 128)       // NumberOfPartitionEntries
        buf.putInt(84, 128)       // SizeOfPartitionEntry
        buf.putInt(88, entriesCrc)

        val headerCrc = crc32(header, 0, 92)
        buf.putInt(16, headerCrc)
        return header
    }

    private fun writeChs(buf: ByteArray, offset: Int, lba: Long) {
        val sectorsPerTrack = 63L
        val heads = 255L
        val cylinder = lba / (heads * sectorsPerTrack)
        if (cylinder > 1023L) {
            buf[offset] = 0xFE.toByte()
            buf[offset + 1] = 0xFF.toByte()
            buf[offset + 2] = 0xFF.toByte()
        } else {
            val temp = lba % (heads * sectorsPerTrack)
            val head = temp / sectorsPerTrack
            val sector = (temp % sectorsPerTrack) + 1L
            buf[offset] = head.toByte()
            buf[offset + 1] = (((cylinder shr 2) and 0xC0) or (sector and 0x3F)).toByte()
            buf[offset + 2] = (cylinder and 0xFF).toByte()
        }
    }

    private fun randomGuidV4(): ByteArray {
        val g = ByteArray(16)
        random.nextBytes(g)
        // Mixed-endian UUID v4 bits
        g[7] = ((g[7].toInt() and 0x0F) or 0x40).toByte()
        g[8] = ((g[8].toInt() and 0x3F) or 0x80).toByte()
        return g
    }

    private fun crc32(data: ByteArray, offset: Int, length: Int): Int {
        val crc = CRC32()
        crc.update(data, offset, length)
        return crc.value.toInt()
    }
}
