package com.rufusdroid.app.usb

import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure Kotlin SCSI over USB Bulk-Only Transport (BOT) driver using UsbDeviceConnection.
 */
class ScsiBotDevice(
    private val connection: UsbDeviceConnection,
    private val usbInterface: UsbInterface,
    private val bulkIn: UsbEndpoint,
    private val bulkOut: UsbEndpoint,
    private val logger: (String) -> Unit
) : RawBlockDevice {

    companion object {
        private const val USB_TIMEOUT_MS = 10_000
        private const val CONTROL_TIMEOUT_MS = 2_000
        // Safe per-call bulk transfer slice across Android kernels (including older USBFS limits).
        private const val MAX_BULK_TRANSFER_BYTES = 16 * 1024
        // Max bytes per single SCSI READ(10) / WRITE(10) command.
        private const val MAX_SCSI_TRANSFER_BYTES = 64 * 1024
    }

    private val tagCounter = AtomicInteger(1)
    private val cswBuffer = ByteArray(ScsiProtocol.CSW_SIZE)
    private var closed = false

    override var blockSize: Int = 512
        private set
    override var blockCount: Long = 0L
        private set
    override var vendor: String = "Unknown"
        private set
    override var product: String = "USB Drive"
        private set

    fun initialize() {
        logger("SCSI: Menjalankan INQUIRY...")
        val inqBuf = ByteArray(36)
        executeCommandWithSense(
            cdb = ScsiProtocol.cdbInquiry(36),
            direction = ScsiProtocol.FLAG_DATA_IN,
            data = inqBuf,
            offset = 0,
            length = inqBuf.size
        )
        val inquiry = ScsiProtocol.parseInquiry(inqBuf)
        vendor = inquiry.vendor
        product = inquiry.product
        logger("SCSI: Teridentifikasi '$vendor $product'")

        // Wait until the drive clears initial Unit Attention / Not Ready states.
        var ready = false
        for (attempt in 1..8) {
            val csw = executeRawCommand(
                cdb = ScsiProtocol.cdbTestUnitReady(),
                direction = ScsiProtocol.FLAG_DATA_OUT,
                data = null,
                offset = 0,
                length = 0
            )
            if (csw.status == ScsiProtocol.CSW_STATUS_PASSED) {
                ready = true
                logger("SCSI: TEST UNIT READY sukses (percobaan $attempt)")
                break
            } else if (csw.status == ScsiProtocol.CSW_STATUS_FAILED) {
                val sense = readRequestSense()
                logger("SCSI: Unit belum siap (percobaan $attempt): $sense")
                if (sense.senseKey == 0x06 || sense.senseKey == 0x02) {
                    Thread.sleep(200)
                } else {
                    Thread.sleep(200)
                }
            } else {
                logger("SCSI: Phase error pada TEST UNIT READY, melakukan BOT reset...")
                performResetRecovery()
            }
        }
        if (!ready) {
            throw IOException("Flashdisk tidak kunjung siap (TEST UNIT READY gagal).")
        }

        val capBuf = ByteArray(8)
        executeCommandWithSense(
            cdb = ScsiProtocol.cdbReadCapacity10(),
            direction = ScsiProtocol.FLAG_DATA_IN,
            data = capBuf,
            offset = 0,
            length = capBuf.size
        )
        val cap = ScsiProtocol.parseReadCapacity10(capBuf)
        blockSize = cap.blockSize
        blockCount = cap.blockCount
        logger("SCSI: Kapasitas = $blockCount sektor x $blockSize byte ($capacityBytes byte)")
    }

    override fun readSectors(lba: Long, sectorCount: Int, buffer: ByteArray, offset: Int) {
        check(!closed) { "Device sudah ditutup" }
        val maxSectors = maxOf(1, MAX_SCSI_TRANSFER_BYTES / blockSize)
        var currentLba = lba
        var remaining = sectorCount
        var bufOffset = offset

        while (remaining > 0) {
            val chunk = minOf(remaining, maxSectors)
            val byteLen = chunk * blockSize
            executeCommandWithSense(
                cdb = ScsiProtocol.cdbRead10(currentLba, chunk),
                direction = ScsiProtocol.FLAG_DATA_IN,
                data = buffer,
                offset = bufOffset,
                length = byteLen
            )
            currentLba += chunk
            remaining -= chunk
            bufOffset += byteLen
        }
    }

    override fun writeSectors(lba: Long, sectorCount: Int, buffer: ByteArray, offset: Int) {
        check(!closed) { "Device sudah ditutup" }
        val maxSectors = maxOf(1, MAX_SCSI_TRANSFER_BYTES / blockSize)
        var currentLba = lba
        var remaining = sectorCount
        var bufOffset = offset

        while (remaining > 0) {
            val chunk = minOf(remaining, maxSectors)
            val byteLen = chunk * blockSize
            executeCommandWithSense(
                cdb = ScsiProtocol.cdbWrite10(currentLba, chunk),
                direction = ScsiProtocol.FLAG_DATA_OUT,
                data = buffer,
                offset = bufOffset,
                length = byteLen
            )
            currentLba += chunk
            remaining -= chunk
            bufOffset += byteLen
        }
    }

    override fun syncCache() {
        check(!closed) { "Device sudah ditutup" }
        logger("SCSI: Mengirim SYNCHRONIZE CACHE (10)...")
        val csw = executeRawCommand(
            cdb = ScsiProtocol.cdbSynchronizeCache10(),
            direction = ScsiProtocol.FLAG_DATA_OUT,
            data = null,
            offset = 0,
            length = 0
        )
        when (csw.status) {
            ScsiProtocol.CSW_STATUS_PASSED -> {
                logger("SCSI: Cache berhasil di-flush.")
            }
            ScsiProtocol.CSW_STATUS_FAILED -> {
                val sense = readRequestSense()
                // Many inexpensive USB flash drives return ILLEGAL REQUEST (0x05) for SYNC CACHE.
                if (sense.senseKey == 0x05) {
                    logger("SCSI: Peringatan — drive tidak mendukung SYNCHRONIZE CACHE ($sense), diabaikan.")
                } else {
                    throw IOException("SYNCHRONIZE CACHE gagal: $sense")
                }
            }
            else -> {
                performResetRecovery()
                throw IOException("SYNCHRONIZE CACHE mengalami Phase Error.")
            }
        }
    }

    private fun executeCommandWithSense(
        cdb: ByteArray,
        direction: Byte,
        data: ByteArray?,
        offset: Int,
        length: Int
    ) {
        val opcode = cdb[0].toInt() and 0xFF
        val csw = executeRawCommand(cdb, direction, data, offset, length)
        when (csw.status) {
            ScsiProtocol.CSW_STATUS_PASSED -> return
            ScsiProtocol.CSW_STATUS_FAILED -> {
                val sense = readRequestSense()
                // Retry once automatically if the device raised UNIT ATTENTION (0x06).
                if (sense.senseKey == 0x06) {
                    logger("SCSI: UNIT ATTENTION pada opcode 0x%02X, mencoba ulang...".format(opcode))
                    val retryCsw = executeRawCommand(cdb, direction, data, offset, length)
                    if (retryCsw.status == ScsiProtocol.CSW_STATUS_PASSED) return
                    val retrySense = readRequestSense()
                    throw IOException("SCSI opcode 0x%02X gagal setelah retry: $retrySense".format(opcode))
                }
                throw IOException("SCSI opcode 0x%02X gagal: $sense".format(opcode))
            }
            ScsiProtocol.CSW_STATUS_PHASE_ERROR -> {
                logger("SCSI: Phase Error pada opcode 0x%02X, melakukan reset recovery...".format(opcode))
                performResetRecovery()
                throw IOException("SCSI opcode 0x%02X mengalami Phase Error.".format(opcode))
            }
            else -> {
                performResetRecovery()
                throw IOException("Status CSW tidak dikenal: 0x%02X".format(csw.status))
            }
        }
    }

    private fun readRequestSense(): ScsiProtocol.SenseData {
        val senseBuf = ByteArray(18)
        return try {
            executeRawCommand(
                cdb = ScsiProtocol.cdbRequestSense(18),
                direction = ScsiProtocol.FLAG_DATA_IN,
                data = senseBuf,
                offset = 0,
                length = senseBuf.size
            )
            ScsiProtocol.parseRequestSense(senseBuf)
        } catch (e: Exception) {
            logger("SCSI: Gagal membaca REQUEST SENSE: ${e.message}")
            ScsiProtocol.SenseData(0, 0, 0)
        }
    }

    private fun executeRawCommand(
        cdb: ByteArray,
        direction: Byte,
        data: ByteArray?,
        offset: Int,
        length: Int
    ): ScsiProtocol.Csw {
        val tag = tagCounter.getAndIncrement()
        val cbw = ScsiProtocol.buildCbw(
            tag = tag,
            transferLength = length,
            directionFlag = direction,
            cdb = cdb
        )

        // 1. Command Phase (CBW)
        val cbwSent = connection.bulkTransfer(bulkOut, cbw, cbw.size, USB_TIMEOUT_MS)
        if (cbwSent != ScsiProtocol.CBW_SIZE) {
            logger("SCSI: Gagal kirim CBW (sent=$cbwSent), mencoba reset recovery...")
            performResetRecovery()
            throw IOException("Gagal mengirim CBW ke USB (sent=$cbwSent)")
        }

        // 2. Data Phase (optional)
        if (length > 0 && data != null) {
            val endpoint = if (direction == ScsiProtocol.FLAG_DATA_IN) bulkIn else bulkOut
            val ok = transferAll(endpoint, data, offset, length)
            if (!ok) {
                // On STALL during data phase, BOT spec requires clearing halt and reading CSW.
                logger("SCSI: STALL/error pada fase data (${if (endpoint == bulkIn) "IN" else "OUT"}), clear halt...")
                clearEndpointHalt(endpoint)
            }
        }

        // 3. Status Phase (CSW)
        var cswRead = connection.bulkTransfer(bulkIn, cswBuffer, cswBuffer.size, USB_TIMEOUT_MS)
        if (cswRead < 0) {
            logger("SCSI: STALL saat baca CSW, clear halt & coba baca ulang...")
            clearEndpointHalt(bulkIn)
            cswRead = connection.bulkTransfer(bulkIn, cswBuffer, cswBuffer.size, USB_TIMEOUT_MS)
        }
        if (cswRead != ScsiProtocol.CSW_SIZE) {
            performResetRecovery()
            throw IOException("Gagal membaca CSW dari USB (read=$cswRead)")
        }

        return ScsiProtocol.parseCsw(cswBuffer, expectedTag = tag)
    }

    private fun transferAll(
        endpoint: UsbEndpoint,
        buffer: ByteArray,
        offset: Int,
        length: Int
    ): Boolean {
        var transferredTotal = 0
        while (transferredTotal < length) {
            val toSend = minOf(MAX_BULK_TRANSFER_BYTES, length - transferredTotal)
            val result = connection.bulkTransfer(
                endpoint,
                buffer,
                offset + transferredTotal,
                toSend,
                USB_TIMEOUT_MS
            )
            if (result < 0) {
                return false
            }
            if (result == 0) {
                // Short/zero packet indicates premature end of transfer.
                return false
            }
            transferredTotal += result
            if (result < toSend && endpoint == bulkIn) {
                // Device legitimately terminated transfer early with a short packet.
                break
            }
        }
        return true
    }

    private fun clearEndpointHalt(endpoint: UsbEndpoint) {
        // bmRequestType = 0x02 (Host-to-device, Standard, Endpoint), bRequest = 0x01 (CLEAR_FEATURE), wValue = 0 (ENDPOINT_HALT)
        connection.controlTransfer(
            0x02,
            0x01,
            0x0000,
            endpoint.address,
            null,
            0,
            CONTROL_TIMEOUT_MS
        )
    }

    private fun performResetRecovery() {
        // Bulk-Only Mass Storage Reset: bmRequestType = 0x21, bRequest = 0xFF
        connection.controlTransfer(
            0x21,
            0xFF,
            0x0000,
            usbInterface.id,
            null,
            0,
            CONTROL_TIMEOUT_MS
        )
        clearEndpointHalt(bulkIn)
        clearEndpointHalt(bulkOut)
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            connection.releaseInterface(usbInterface)
        } catch (_: Exception) {
        }
        try {
            connection.close()
        } catch (_: Exception) {
        }
    }
}
