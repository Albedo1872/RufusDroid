package com.rufusdroid.app.usb

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure Kotlin USB Mass Storage Bulk-Only Transport (BOT) & SCSI command codec.
 * Zero Android dependencies so it can be thoroughly verified with JVM unit tests.
 */
object ScsiProtocol {
    const val CBW_SIZE = 31
    const val CSW_SIZE = 13

    const val CBW_SIGNATURE = 0x43425355 // "USBC" little-endian
    const val CSW_SIGNATURE = 0x53425355 // "USBS" little-endian

    const val FLAG_DATA_OUT: Byte = 0x00
    const val FLAG_DATA_IN: Byte = 0x80.toByte()

    const val CSW_STATUS_PASSED = 0x00
    const val CSW_STATUS_FAILED = 0x01
    const val CSW_STATUS_PHASE_ERROR = 0x02

    data class Csw(
        val tag: Int,
        val dataResidue: Int,
        val status: Int
    )

    data class InquiryData(
        val vendor: String,
        val product: String
    )

    data class CapacityData(
        val lastLba: Long,
        val blockSize: Int
    ) {
        val blockCount: Long
            get() = lastLba + 1L
    }

    data class SenseData(
        val senseKey: Int,
        val asc: Int,
        val ascq: Int
    ) {
        override fun toString(): String {
            return "SenseKey=0x%02X, ASC=0x%02X, ASCQ=0x%02X".format(senseKey, asc, ascq)
        }
    }

    fun buildCbw(
        tag: Int,
        transferLength: Int,
        directionFlag: Byte,
        cdb: ByteArray,
        lun: Int = 0
    ): ByteArray {
        require(cdb.size in 1..16) { "CDB length must be 1..16, got ${cdb.size}" }
        require(transferLength >= 0) { "transferLength must be >= 0" }

        val cbw = ByteArray(CBW_SIZE)
        val buf = ByteBuffer.wrap(cbw).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(CBW_SIGNATURE)
        buf.putInt(tag)
        buf.putInt(transferLength)
        buf.put(directionFlag)
        buf.put((lun and 0x0F).toByte())
        buf.put(cdb.size.toByte())
        buf.put(cdb)
        return cbw
    }

    fun parseCsw(raw: ByteArray, expectedTag: Int): Csw {
        if (raw.size < CSW_SIZE) {
            throw IOException("CSW terlalu pendek: ${raw.size} byte")
        }
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val signature = buf.int
        val tag = buf.int
        val residue = buf.int
        val status = buf.get().toInt() and 0xFF

        if (signature != CSW_SIGNATURE) {
            throw IOException("Signature CSW tidak valid: 0x%08X".format(signature))
        }
        if (tag != expectedTag) {
            throw IOException("Tag CSW tidak cocok: expected=$expectedTag, actual=$tag")
        }
        return Csw(tag = tag, dataResidue = residue, status = status)
    }

    fun cdbInquiry(allocationLength: Int = 36): ByteArray = byteArrayOf(
        0x12, 0x00, 0x00, 0x00, (allocationLength and 0xFF).toByte(), 0x00
    )

    fun cdbTestUnitReady(): ByteArray = byteArrayOf(
        0x00, 0x00, 0x00, 0x00, 0x00, 0x00
    )

    fun cdbRequestSense(allocationLength: Int = 18): ByteArray = byteArrayOf(
        0x03, 0x00, 0x00, 0x00, (allocationLength and 0xFF).toByte(), 0x00
    )

    fun cdbStartStopUnit(start: Boolean, loadEject: Boolean): ByteArray {
        val flags = (if (loadEject) 0x02 else 0x00) or (if (start) 0x01 else 0x00)
        return byteArrayOf(0x1B, 0x00, 0x00, 0x00, flags.toByte(), 0x00)
    }

    fun cdbReadCapacity10(): ByteArray = byteArrayOf(
        0x25, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00
    )

    fun cdbRead10(lba: Long, sectorCount: Int): ByteArray {
        require(lba in 0L..0xFFFFFFFFL) { "LBA out of 32-bit range: $lba" }
        require(sectorCount in 1..0xFFFF) { "sectorCount out of 16-bit range: $sectorCount" }
        val cdb = ByteArray(10)
        val buf = ByteBuffer.wrap(cdb).order(ByteOrder.BIG_ENDIAN)
        buf.put(0x28.toByte())
        buf.put(0x00)
        buf.putInt(lba.toInt())
        buf.put(0x00)
        buf.putShort(sectorCount.toShort())
        buf.put(0x00)
        return cdb
    }

    fun cdbWrite10(lba: Long, sectorCount: Int): ByteArray {
        require(lba in 0L..0xFFFFFFFFL) { "LBA out of 32-bit range: $lba" }
        require(sectorCount in 1..0xFFFF) { "sectorCount out of 16-bit range: $sectorCount" }
        val cdb = ByteArray(10)
        val buf = ByteBuffer.wrap(cdb).order(ByteOrder.BIG_ENDIAN)
        buf.put(0x2A.toByte())
        buf.put(0x00)
        buf.putInt(lba.toInt())
        buf.put(0x00)
        buf.putShort(sectorCount.toShort())
        buf.put(0x00)
        return cdb
    }

    fun cdbSynchronizeCache10(): ByteArray = byteArrayOf(
        0x35, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00
    )

    fun parseInquiry(data: ByteArray): InquiryData {
        if (data.size < 36) {
            throw IOException("Respons INQUIRY terlalu pendek: ${data.size} byte")
        }
        val vendor = String(data, 8, 8, Charsets.US_ASCII).trim()
        val product = String(data, 16, 16, Charsets.US_ASCII).trim()
        return InquiryData(
            vendor = vendor.ifEmpty { "Generic" },
            product = product.ifEmpty { "USB Mass Storage" }
        )
    }

    fun parseReadCapacity10(data: ByteArray): CapacityData {
        if (data.size < 8) {
            throw IOException("Respons READ CAPACITY (10) terlalu pendek: ${data.size} byte")
        }
        val buf = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
        val lastLba = buf.int.toLong() and 0xFFFFFFFFL
        val blockSize = buf.int
        if (blockSize <= 0) {
            throw IOException("Block size tidak valid: $blockSize")
        }
        return CapacityData(lastLba = lastLba, blockSize = blockSize)
    }

    fun parseRequestSense(data: ByteArray): SenseData {
        if (data.size < 14) {
            return SenseData(0, 0, 0)
        }
        val senseKey = data[2].toInt() and 0x0F
        val asc = data[12].toInt() and 0xFF
        val ascq = data[13].toInt() and 0xFF
        return SenseData(senseKey, asc, ascq)
    }
}
