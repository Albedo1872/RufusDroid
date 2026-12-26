package com.rufusdroid.app.usb

import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import java.io.IOException
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure Kotlin SCSI over USB Bulk-Only Transport (BOT) driver using UsbDeviceConnection.
 * Supports optional high-speed transfer buffers (128 KB / 256 KB) with automatic fallback
 * to standard safe buffers (16 KB / 64 KB) if a controller rejects large transfers.
 */
class ScsiBotDevice(
    private val connection: UsbDeviceConnection,
    private val usbInterface: UsbInterface,
    private val bulkIn: UsbEndpoint,
    private val bulkOut: UsbEndpoint,
    private val logger: (String) -> Unit,
    highSpeedMode: Boolean = false,
    private val deviceKey: String? = null
) : RawBlockDevice {

    companion object {
        private const val USB_TIMEOUT_MS = 10_000
        private const val INIT_TIMEOUT_MS = 2_000
        private const val CONTROL_TIMEOUT_MS = 1_500

        const val STD_BULK_TRANSFER_BYTES = 16 * 1024
        const val STD_SCSI_TRANSFER_BYTES = 64 * 1024

        const val FAST_BULK_TRANSFER_BYTES = 128 * 1024
        const val FAST_SCSI_TRANSFER_BYTES = 256 * 1024

        // Remembers attached devices whose controller rejected SYNCHRONIZE CACHE (10)
        // with ILLEGAL REQUEST (0x05) so we avoid repeated STALL/clearHalt cycles.
        private val unsupportedSyncCacheKeys = Collections.synchronizedSet(mutableSetOf<String>())
    }

    private val tagCounter = AtomicInteger(1)
    private val cswBuffer = ByteArray(ScsiProtocol.CSW_SIZE)
    private var closed = false
    @Volatile
    private var syncCacheUnsupported = deviceKey != null && deviceKey in unsupportedSyncCacheKeys
    private var activeLun = 0

    @Volatile
    private var highSpeedActive = highSpeedMode
    @Volatile
    private var activeBulkBytes = if (highSpeedMode) FAST_BULK_TRANSFER_BYTES else STD_BULK_TRANSFER_BYTES
    @Volatile
    private var activeScsiBytes = if (highSpeedMode) FAST_SCSI_TRANSFER_BYTES else STD_SCSI_TRANSFER_BYTES

    val recommendedChunkBytes: Int
        get() = activeScsiBytes

    override var blockSize: Int = 512
        private set
    override var blockCount: Long = 0L
        private set
    override var vendor: String = "Unknown"
        private set
    override var product: String = "USB Drive"
        private set

    fun initialize() {
        val inquiry = probeInquiryWithFallback()
        vendor = inquiry.vendor
        product = inquiry.product
        logger("SCSI: Teridentifikasi '$vendor $product' (LUN $activeLun)")

        val maxLun = queryMaxLun()
        val readyLun = waitForReadyLun(maxLun)
        if (readyLun != activeLun) {
            activeLun = readyLun
            logger("SCSI: Beralih ke LUN $activeLun, menjalankan ulang INQUIRY...")
            val inqBuf = ByteArray(36)
            executeCommandWithSense(
                cdb = ScsiProtocol.cdbInquiry(36),
                direction = ScsiProtocol.FLAG_DATA_IN,
                data = inqBuf,
                offset = 0,
                length = inqBuf.size
            )
            val lunInq = ScsiProtocol.parseInquiry(inqBuf)
            vendor = lunInq.vendor
            product = lunInq.product
            logger("SCSI: LUN $activeLun teridentifikasi '$vendor $product'")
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
        if (highSpeedActive) {
            logger("SCSI: Mode kecepatan-tinggi aktif (bulk=${activeBulkBytes / 1024}KB, scsi=${activeScsiBytes / 1024}KB)")
        }
    }

    private fun probeInquiryWithFallback(): ScsiProtocol.InquiryData {
        val strategies: List<Pair<String, () -> Unit>> = listOf(
            "1/5 langsung (tanpa reset)" to {},
            "2/5 ulang langsung (flip toggle)" to { Thread.sleep(100) },
            "3/5 clear halt IN/OUT" to {
                clearEndpointHalt(bulkIn)
                clearEndpointHalt(bulkOut)
                Thread.sleep(150)
            },
            "4/5 BOT reset recovery" to {
                performResetRecovery()
                Thread.sleep(300)
            },
            "5/5 setInterface + BOT reset" to {
                val ok = connection.setInterface(usbInterface)
                logger("SCSI: setInterface paksa = $ok")
                performResetRecovery()
                Thread.sleep(300)
            }
        )

        var lastError: Exception? = null
        for ((label, prepare) in strategies) {
            try {
                logger("SCSI: INQUIRY strategi $label...")
                prepare()
                val inqBuf = ByteArray(36)
                val csw = executeRawCommand(
                    cdb = ScsiProtocol.cdbInquiry(36),
                    direction = ScsiProtocol.FLAG_DATA_IN,
                    data = inqBuf,
                    offset = 0,
                    length = inqBuf.size,
                    timeoutMs = INIT_TIMEOUT_MS,
                    clearOnError = false,
                    autoResetOnCswFail = false
                )
                if (csw.status == ScsiProtocol.CSW_STATUS_PASSED) {
                    return ScsiProtocol.parseInquiry(inqBuf)
                }
                logger("SCSI: INQUIRY status=${csw.status} (residue=${csw.dataResidue}) pada strategi $label")
                if (csw.status == ScsiProtocol.CSW_STATUS_FAILED) {
                    val sense = readRequestSense()
                    logger("SCSI: INQUIRY sense: $sense")
                }
                lastError = IOException("INQUIRY CSW status=${csw.status}")
            } catch (e: Exception) {
                logger("SCSI: Strategi $label gagal: ${e.message}")
                lastError = e
            }
        }

        throw IOException(
            "Semua strategi INQUIRY gagal. Kemungkinan card reader/hub butuh daya eksternal " +
                "atau firmware USB-nya tidak merespons BOT. Detail terakhir: ${lastError?.message}"
        )
    }

    private fun queryMaxLun(): Int {
        val buf = ByteArray(1)
        val rc = connection.controlTransfer(
            0xA1, // Device-to-host, Class, Interface
            0xFE, // GET_MAX_LUN
            0x0000,
            usbInterface.id,
            buf,
            1,
            CONTROL_TIMEOUT_MS
        )
        return if (rc == 1) {
            val maxLun = buf[0].toInt() and 0x0F
            logger("SCSI: GET_MAX_LUN = $maxLun")
            maxLun
        } else {
            logger("SCSI: GET_MAX_LUN rc=$rc (single-LUN default = 0)")
            0
        }
    }

    private fun waitForReadyLun(maxLun: Int): Int {
        val attemptsPerLun = if (maxLun > 0) 3 else 8
        for (lun in 0..maxLun) {
            activeLun = lun
            for (attempt in 1..attemptsPerLun) {
                val csw = executeRawCommand(
                    cdb = ScsiProtocol.cdbTestUnitReady(),
                    direction = ScsiProtocol.FLAG_DATA_OUT,
                    data = null,
                    offset = 0,
                    length = 0
                )
                if (csw.status == ScsiProtocol.CSW_STATUS_PASSED) {
                    logger("SCSI: TEST UNIT READY sukses di LUN $lun (percobaan $attempt)")
                    return lun
                } else if (csw.status == ScsiProtocol.CSW_STATUS_FAILED) {
                    val sense = readRequestSense()
                    logger("SCSI: LUN $lun belum siap (percobaan $attempt): $sense")
                    // SenseKey 0x02, ASC 0x3A = Medium not present (empty card slot).
                    if (sense.senseKey == 0x02 && sense.asc == 0x3A && maxLun > 0) {
                        break
                    }
                    Thread.sleep(200)
                } else {
                    logger("SCSI: Phase error pada TEST UNIT READY (LUN $lun), melakukan BOT reset...")
                    performResetRecovery()
                }
            }
        }
        throw IOException(
            "Kartu SD / flashdisk tidak siap atau slot kosong (TEST UNIT READY gagal di LUN 0..$maxLun). " +
                "Pastikan microSD terpasang rapat."
        )
    }

    private fun downgradeToStandardSpeed(reason: String) {
        if (!highSpeedActive) return
        logger("SCSI: Mode kecepatan-tinggi ditolak/gagal ($reason), turun ke mode standar (16KB/64KB)...")
        highSpeedActive = false
        activeBulkBytes = STD_BULK_TRANSFER_BYTES
        activeScsiBytes = STD_SCSI_TRANSFER_BYTES
        performResetRecovery()
        Thread.sleep(200)
    }

    override fun readSectors(lba: Long, sectorCount: Int, buffer: ByteArray, offset: Int) {
        check(!closed) { "Device sudah ditutup" }
        var currentLba = lba
        var remaining = sectorCount
        var bufOffset = offset

        while (remaining > 0) {
            val maxSectors = maxOf(1, activeScsiBytes / blockSize)
            val chunk = minOf(remaining, maxSectors)
            val byteLen = chunk * blockSize
            try {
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
            } catch (e: IOException) {
                if (highSpeedActive && byteLen > STD_BULK_TRANSFER_BYTES) {
                    downgradeToStandardSpeed(e.message ?: "READ error")
                } else {
                    throw e
                }
            }
        }
    }

    override fun writeSectors(lba: Long, sectorCount: Int, buffer: ByteArray, offset: Int) {
        check(!closed) { "Device sudah ditutup" }
        var currentLba = lba
        var remaining = sectorCount
        var bufOffset = offset

        while (remaining > 0) {
            val maxSectors = maxOf(1, activeScsiBytes / blockSize)
            val chunk = minOf(remaining, maxSectors)
            val byteLen = chunk * blockSize
            try {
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
            } catch (e: IOException) {
                if (highSpeedActive && byteLen > STD_BULK_TRANSFER_BYTES) {
                    downgradeToStandardSpeed(e.message ?: "WRITE error")
                } else {
                    throw e
                }
            }
        }
    }

    override fun syncCache() {
        check(!closed) { "Device sudah ditutup" }
        if (syncCacheUnsupported) return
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
                // Many inexpensive USB flash drives & card readers return ILLEGAL REQUEST (0x05) for SYNC CACHE.
                if (sense.senseKey == 0x05) {
                    syncCacheUnsupported = true
                    deviceKey?.let { unsupportedSyncCacheKeys.add(it) }
                    logger("SCSI: Peringatan — drive tidak mendukung SYNCHRONIZE CACHE ($sense), diabaikan untuk sesi ini.")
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

    override fun eject() {
        check(!closed) { "Device sudah ditutup" }
        try {
            syncCache()
        } catch (e: Exception) {
            logger("SCSI: Peringatan sync sebelum eject: ${e.message}")
        }
        logger("SCSI: Mengirim START STOP UNIT (eject)...")
        try {
            val csw = executeRawCommand(
                cdb = ScsiProtocol.cdbStartStopUnit(start = false, loadEject = true),
                direction = ScsiProtocol.FLAG_DATA_OUT,
                data = null,
                offset = 0,
                length = 0,
                timeoutMs = INIT_TIMEOUT_MS
            )
            when (csw.status) {
                ScsiProtocol.CSW_STATUS_PASSED -> logger("SCSI: Eject diterima oleh perangkat.")
                ScsiProtocol.CSW_STATUS_FAILED -> {
                    val sense = readRequestSense()
                    logger("SCSI: Eject tidak didukung penuh ($sense), cache sudah disinkronkan.")
                }
                else -> logger("SCSI: Eject status=${csw.status}, melepas interface.")
            }
        } catch (e: Exception) {
            logger("SCSI: Eject dilewati (${e.message}), melepas interface.")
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
                length = senseBuf.size,
                timeoutMs = INIT_TIMEOUT_MS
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
        length: Int,
        timeoutMs: Int = USB_TIMEOUT_MS,
        clearOnError: Boolean = true,
        autoResetOnCswFail: Boolean = true
    ): ScsiProtocol.Csw {
        val tag = tagCounter.getAndIncrement()
        val cbw = ScsiProtocol.buildCbw(
            tag = tag,
            transferLength = length,
            directionFlag = direction,
            cdb = cdb,
            lun = activeLun
        )

        // 1. Command Phase (CBW)
        val tCbw = System.nanoTime()
        val cbwSent = connection.bulkTransfer(bulkOut, cbw, cbw.size, timeoutMs)
        val cbwMs = (System.nanoTime() - tCbw) / 1_000_000L
        if (cbwSent != ScsiProtocol.CBW_SIZE) {
            logger("SCSI: Gagal kirim CBW (sent=$cbwSent, ${cbwMs}ms)")
            if (autoResetOnCswFail) {
                performResetRecovery()
            }
            throw IOException("Gagal mengirim CBW ke USB (sent=$cbwSent, ${cbwMs}ms)")
        }

        // 2. Data Phase (optional)
        var dataFailed = false
        if (length > 0 && data != null) {
            val endpoint = if (direction == ScsiProtocol.FLAG_DATA_IN) bulkIn else bulkOut
            val tData = System.nanoTime()
            val ok = transferAll(endpoint, data, offset, length, timeoutMs)
            val dataMs = (System.nanoTime() - tData) / 1_000_000L
            if (!ok) {
                dataFailed = true
                val kind = if (dataMs >= timeoutMs - 200) "TIMEOUT" else "STALL/err"
                val dir = if (endpoint == bulkIn) "IN" else "OUT"
                logger("SCSI: $kind fase data $dir (${dataMs}ms)")
                if (clearOnError) {
                    clearEndpointHalt(endpoint)
                }
            }
        }

        // 3. Status Phase (CSW)
        val tCsw = System.nanoTime()
        var cswRead = connection.bulkTransfer(bulkIn, cswBuffer, cswBuffer.size, timeoutMs)
        val cswMs = (System.nanoTime() - tCsw) / 1_000_000L
        if (cswRead < 0) {
            val kind = if (cswMs >= timeoutMs - 200) "TIMEOUT" else "STALL/err"
            logger("SCSI: $kind baca CSW (${cswMs}ms)")
            if (clearOnError) {
                clearEndpointHalt(bulkIn)
                val tRetry = System.nanoTime()
                cswRead = connection.bulkTransfer(bulkIn, cswBuffer, cswBuffer.size, timeoutMs)
                val retryMs = (System.nanoTime() - tRetry) / 1_000_000L
                if (cswRead < 0) {
                    logger("SCSI: Retry CSW gagal (read=$cswRead, ${retryMs}ms)")
                }
            }
        }
        if (cswRead != ScsiProtocol.CSW_SIZE) {
            if (autoResetOnCswFail) {
                performResetRecovery()
            }
            throw IOException("Gagal membaca CSW dari USB (read=$cswRead)")
        }

        val csw = ScsiProtocol.parseCsw(cswBuffer, expectedTag = tag)
        if (dataFailed && csw.status == ScsiProtocol.CSW_STATUS_PASSED) {
            throw IOException("Transfer data terputus sebelum selesai meskipun CSW=PASSED")
        }
        return csw
    }

    private fun transferAll(
        endpoint: UsbEndpoint,
        buffer: ByteArray,
        offset: Int,
        length: Int,
        timeoutMs: Int
    ): Boolean {
        var transferredTotal = 0
        val sliceLimit = activeBulkBytes
        while (transferredTotal < length) {
            val toSend = minOf(sliceLimit, length - transferredTotal)
            val result = connection.bulkTransfer(
                endpoint,
                buffer,
                offset + transferredTotal,
                toSend,
                timeoutMs
            )
            if (result <= 0) {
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
        val rc = connection.controlTransfer(
            0x02,
            0x01,
            0x0000,
            endpoint.address,
            null,
            0,
            CONTROL_TIMEOUT_MS
        )
        logger("SCSI: clearHalt(0x%02X) rc=$rc".format(endpoint.address))
    }

    private fun performResetRecovery() {
        val rc = connection.controlTransfer(
            0x21,
            0xFF,
            0x0000,
            usbInterface.id,
            null,
            0,
            CONTROL_TIMEOUT_MS
        )
        logger("SCSI: BOT Reset rc=$rc")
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
