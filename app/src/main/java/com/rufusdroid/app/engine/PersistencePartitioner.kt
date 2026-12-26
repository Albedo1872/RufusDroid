package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.zip.CRC32

enum class PersistencePreset(
    val displayName: String,
    val defaultLabel: String,
    val description: String,
    val createPersistenceConf: Boolean = false
) {
    UBUNTU(
        displayName = "Ubuntu / Mint (writable)",
        defaultLabel = "writable",
        description = "Ubuntu 20.04+, Linux Mint, Pop!_OS"
    ),
    DEBIAN_KALI(
        displayName = "Debian / Kali (persistence)",
        defaultLabel = "persistence",
        description = "Debian Live, Kali Linux (otomatis buat /persistence.conf)",
        createPersistenceConf = true
    ),
    CASPER_RW(
        displayName = "Ubuntu lama (casper-rw)",
        defaultLabel = "casper-rw",
        description = "Ubuntu < 20.04, MX Linux"
    ),
    ARCH_COW(
        displayName = "Arch / CachyOS (cow_label)",
        defaultLabel = "cow_label",
        description = "Perlu tambahkan cow_label=cow_label di menu boot GRUB/systemd-boot"
    ),
    CUSTOM(
        displayName = "Kustom",
        defaultLabel = "persistence",
        description = "Tentukan sendiri label volume ext4 (maks. 16 karakter)"
    )
}

data class PersistenceRequest(
    val enabled: Boolean = false,
    val sizeBytes: Long = 0L,
    val useAllRemaining: Boolean = false,
    val preset: PersistencePreset = PersistencePreset.UBUNTU,
    val customLabel: String = "persistence"
) {
    val effectiveLabel: String
        get() = Ext4Formatter.sanitizeLabel(
            if (preset == PersistencePreset.CUSTOM) customLabel else preset.defaultLabel
        ).ifEmpty { "persistence" }

    val isActive: Boolean
        get() = enabled && (useAllRemaining || sizeBytes >= Ext4Formatter.MIN_EXT4_SECTORS * 512L)
}

/**
 * Appends an ext4 persistence partition into the unallocated tail of a USB drive
 * after a hybrid ISO has been written in DD mode.
 */
object PersistencePartitioner {
    const val UI_OVERHEAD_BYTES = 4L * 1024L * 1024L
    const val UI_MIN_PERSIST_BYTES = 16L * 1024L * 1024L
    private const val SECTOR_SIZE = 512
    private const val ALIGN_1MIB_SECTORS = 2048L
    private const val MBR_TYPE_LINUX: Byte = 0x83.toByte()
    private const val MBR_TYPE_GPT_PROTECTIVE: Byte = 0xEE.toByte()
    private val random = SecureRandom()

    suspend fun appendAndFormat(
        device: RawBlockDevice,
        isoSizeBytes: Long,
        request: PersistenceRequest,
        logger: (String) -> Unit = {},
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): PartitionLayout {
        require(device.blockSize == SECTOR_SIZE) {
            "Partisi persisten membutuhkan sektor 512 byte."
        }
        val isoEndLba = (isoSizeBytes + SECTOR_SIZE - 1L) / SECTOR_SIZE
        val mbr = ByteArray(SECTOR_SIZE)
        device.readSectors(0L, 1, mbr, 0)
        val hasMbrSig = (mbr[510].toInt() and 0xFF) == 0x55 && (mbr[511].toInt() and 0xFF) == 0xAA

        val lba1 = ByteArray(SECTOR_SIZE)
        if (device.blockCount > 2L) {
            device.readSectors(1L, 1, lba1, 0)
        }
        val hasGptHeader = String(lba1, 0, 8, Charsets.US_ASCII) == "EFI PART"

        if (!hasMbrSig && !hasGptHeader) {
            throw IOException(
                "ISO ini tidak memiliki tabel partisi MBR atau GPT (bukan hybrid ISO), " +
                    "sehingga partisi persisten tidak dapat ditambahkan."
            )
        }

        val label = request.effectiveLabel
        val layout = if (hasGptHeader) {
            appendToGpt(device, mbr, hasMbrSig, lba1, isoEndLba, request, label, logger)
        } else {
            appendToMbr(device, mbr, isoEndLba, request, logger)
        }

        logger(
            "PERSIST: Memformat partisi ext4 (start=${layout.startLba}, " +
                "sectors=${layout.sectorCount}, label='$label')..."
        )
        val confName = if (request.preset.createPersistenceConf) "persistence.conf" else null
        val confBytes = if (request.preset.createPersistenceConf) "/ union\n".toByteArray(Charsets.US_ASCII) else null

        Ext4Formatter.format(
            device = device,
            layout = layout,
            volumeLabel = label,
            requestedBlockSizeBytes = 4096,
            initialFileName = confName,
            initialFileContent = confBytes,
            logger = logger,
            onProgress = onProgress
        )
        device.syncCache()
        logger("PERSIST: Partisi persisten '$label' selesai dibuat.")
        return layout
    }

    private fun appendToMbr(
        device: RawBlockDevice,
        mbr: ByteArray,
        isoEndLba: Long,
        request: PersistenceRequest,
        logger: (String) -> Unit
    ): PartitionLayout {
        val buf = ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN)
        var freeSlot = -1
        var maxEndExclusive = isoEndLba

        for (i in 0 until 4) {
            val off = 446 + i * 16
            val pType = mbr[off + 4].toInt() and 0xFF
            val start = buf.getInt(off + 8).toLong() and 0xFFFFFFFFL
            val count = buf.getInt(off + 12).toLong() and 0xFFFFFFFFL
            if (pType == 0 && count == 0L) {
                if (freeSlot == -1) freeSlot = i
            } else {
                val end = start + count
                if (end > maxEndExclusive) maxEndExclusive = end
            }
        }

        if (freeSlot == -1) {
            throw IOException("Keempat slot partisi MBR pada ISO sudah terpakai.")
        }

        val partStart = alignUp(maxOf(maxEndExclusive, ALIGN_1MIB_SECTORS), ALIGN_1MIB_SECTORS)
        val diskLimit = minOf(device.blockCount, 0xFFFFFFFFL)
        val maxSectors = ((diskLimit - partStart) / 8L) * 8L
        val chosenSectors = chooseSectorCount(maxSectors, request)

        val off = 446 + freeSlot * 16
        mbr.fill(0, off, off + 16)
        mbr[off] = 0x00 // not bootable
        writeChs(mbr, off + 1, partStart)
        mbr[off + 4] = MBR_TYPE_LINUX
        writeChs(mbr, off + 5, partStart + chosenSectors - 1L)
        buf.putInt(off + 8, partStart.toInt())
        buf.putInt(off + 12, chosenSectors.toInt())
        mbr[510] = 0x55
        mbr[511] = 0xAA.toByte()

        device.writeSectors(0L, 1, mbr, 0)
        logger("PERSIST: Menambahkan partisi MBR #${freeSlot + 1} (type=0x83, start=$partStart, count=$chosenSectors)")
        return PartitionLayout(partStart, chosenSectors)
    }

    private fun appendToGpt(
        device: RawBlockDevice,
        mbr: ByteArray,
        hasMbrSig: Boolean,
        header: ByteArray,
        isoEndLba: Long,
        request: PersistenceRequest,
        label: String,
        logger: (String) -> Unit
    ): PartitionLayout {
        val hbuf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = hbuf.getInt(12)
        if (headerSize < 92 || headerSize > SECTOR_SIZE) {
            throw IOException("Header GPT pada ISO tidak valid (headerSize=$headerSize).")
        }
        val firstUsable = hbuf.getLong(40)
        val entriesLba = hbuf.getLong(72)
        val numEntries = hbuf.getInt(80)
        val entrySize = hbuf.getInt(84)
        if (numEntries <= 0 || numEntries > 1024 || entrySize < 128 || entrySize % 8 != 0) {
            throw IOException("Konfigurasi tabel partisi GPT tidak valid (entries=$numEntries, size=$entrySize).")
        }

        val entriesTotalBytes = numEntries * entrySize
        val entriesSectors = (entriesTotalBytes + SECTOR_SIZE - 1) / SECTOR_SIZE
        val entriesBuf = ByteArray(entriesSectors * SECTOR_SIZE)
        device.readSectors(entriesLba, entriesSectors, entriesBuf, 0)
        val ebuf = ByteBuffer.wrap(entriesBuf).order(ByteOrder.LITTLE_ENDIAN)

        var freeSlot = -1
        var maxEndExclusive = maxOf(isoEndLba, firstUsable)
        for (i in 0 until numEntries) {
            val off = i * entrySize
            var isZero = true
            for (b in 0 until 16) {
                if (entriesBuf[off + b] != 0.toByte()) {
                    isZero = false
                    break
                }
            }
            if (isZero) {
                if (freeSlot == -1) freeSlot = i
            } else {
                val endInc = ebuf.getLong(off + 40)
                if (endInc + 1L > maxEndExclusive) maxEndExclusive = endInc + 1L
            }
        }

        if (freeSlot == -1) {
            throw IOException("Semua slot partisi GPT ($numEntries) sudah terpakai.")
        }

        val lastLba = device.blockCount - 1L
        val backupEntriesLba = lastLba - entriesSectors.toLong()
        val newLastUsable = backupEntriesLba - 1L
        val partStart = alignUp(maxOf(maxEndExclusive, ALIGN_1MIB_SECTORS), ALIGN_1MIB_SECTORS)
        val maxSectors = (((newLastUsable - partStart + 1L)) / 8L) * 8L
        val chosenSectors = chooseSectorCount(maxSectors, request)
        val partEndInc = partStart + chosenSectors - 1L

        val off = freeSlot * entrySize
        entriesBuf.fill(0, off, off + entrySize)
        PartitionTableWriter.GPT_TYPE_LINUX_FS.copyInto(entriesBuf, off)
        randomGuidV4().copyInto(entriesBuf, off + 16)
        ebuf.putLong(off + 32, partStart)
        ebuf.putLong(off + 40, partEndInc)
        ebuf.putLong(off + 48, 0L)
        val trimmed = label.take(36)
        for (c in trimmed.indices) {
            ebuf.putShort(off + 56 + c * 2, trimmed[c].code.toShort())
        }

        val entriesCrc = crc32(entriesBuf, 0, entriesTotalBytes)

        // Update primary GPT header
        val primary = header.copyOf()
        val pbuf = ByteBuffer.wrap(primary).order(ByteOrder.LITTLE_ENDIAN)
        pbuf.putInt(16, 0)
        pbuf.putLong(24, 1L)
        pbuf.putLong(32, lastLba)
        pbuf.putLong(48, newLastUsable)
        pbuf.putLong(72, entriesLba)
        pbuf.putInt(88, entriesCrc)
        pbuf.putInt(16, crc32(primary, 0, headerSize))

        // Build backup GPT header at the real end of the USB drive
        val backup = header.copyOf()
        val bbuf = ByteBuffer.wrap(backup).order(ByteOrder.LITTLE_ENDIAN)
        bbuf.putInt(16, 0)
        bbuf.putLong(24, lastLba)
        bbuf.putLong(32, 1L)
        bbuf.putLong(48, newLastUsable)
        bbuf.putLong(72, backupEntriesLba)
        bbuf.putInt(88, entriesCrc)
        bbuf.putInt(16, crc32(backup, 0, headerSize))

        device.writeSectors(entriesLba, entriesSectors, entriesBuf, 0)
        device.writeSectors(1L, 1, primary, 0)
        device.writeSectors(backupEntriesLba, entriesSectors, entriesBuf, 0)
        device.writeSectors(lastLba, 1, backup, 0)

        // If LBA 0 contains a protective MBR (0xEE), expand it to cover the whole USB drive
        if (hasMbrSig) {
            val mbuf = ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until 4) {
                val moff = 446 + i * 16
                if (mbr[moff + 4] == MBR_TYPE_GPT_PROTECTIVE) {
                    val pmbrStart = mbuf.getInt(moff + 8).toLong() and 0xFFFFFFFFL
                    if (pmbrStart == 1L) {
                        val pmbrSize = minOf(device.blockCount - 1L, 0xFFFFFFFFL).toInt()
                        mbuf.putInt(moff + 12, pmbrSize)
                        device.writeSectors(0L, 1, mbr, 0)
                    }
                    break
                }
            }
        }

        logger("PERSIST: Menambahkan partisi GPT #${freeSlot + 1} (start=$partStart, end=$partEndInc, count=$chosenSectors)")
        return PartitionLayout(partStart, chosenSectors)
    }

    private fun chooseSectorCount(maxSectors: Long, request: PersistenceRequest): Long {
        if (maxSectors < Ext4Formatter.MIN_EXT4_SECTORS) {
            throw IOException(
                "Ruang kosong tersisa terlalu kecil untuk partisi persisten ext4 (minimal 8 MB)."
            )
        }
        val desired = if (request.useAllRemaining) {
            maxSectors
        } else {
            ((request.sizeBytes / SECTOR_SIZE) / 8L) * 8L
        }
        return desired.coerceIn(Ext4Formatter.MIN_EXT4_SECTORS, maxSectors)
    }

    private fun alignUp(value: Long, alignment: Long): Long {
        val rem = value % alignment
        return if (rem == 0L) value else value + (alignment - rem)
    }

    private fun writeChs(buf: ByteArray, offset: Int, lba: Long) {
        val spt = 63L
        val heads = 255L
        val cyl = lba / (heads * spt)
        if (cyl > 1023L) {
            buf[offset] = 0xFE.toByte()
            buf[offset + 1] = 0xFF.toByte()
            buf[offset + 2] = 0xFF.toByte()
        } else {
            val tmp = lba % (heads * spt)
            val head = tmp / spt
            val sec = (tmp % spt) + 1L
            buf[offset] = head.toByte()
            buf[offset + 1] = (((cyl shr 2) and 0xC0) or (sec and 0x3F)).toByte()
            buf[offset + 2] = (cyl and 0xFF).toByte()
        }
    }

    private fun randomGuidV4(): ByteArray {
        val g = ByteArray(16)
        random.nextBytes(g)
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
