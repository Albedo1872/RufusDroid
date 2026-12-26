package com.rufusdroid.app.usb

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import com.rufusdroid.app.engine.AndroidVentoyAssetProvider
import com.rufusdroid.app.engine.VentoyDetector
import com.rufusdroid.app.engine.VentoyDiskInfo
import kotlinx.coroutines.CancellationException
import java.io.IOException

sealed class UsbProbeState {
    data object Idle : UsbProbeState()
    data object Probing : UsbProbeState()
    data object Ejecting : UsbProbeState()
    data object Ejected : UsbProbeState()
    data class Ready(
        val vendor: String,
        val product: String,
        val blockSize: Int,
        val blockCount: Long,
        val capacityBytes: Long,
        val ventoyInfo: VentoyDiskInfo? = null
    ) : UsbProbeState() {
        val scsiLabel: String
            get() = listOf(vendor.trim(), product.trim())
                .filter { it.isNotEmpty() }
                .joinToString(" ")
                .ifEmpty { "USB Storage" }
    }
    data class Error(val reason: String) : UsbProbeState()
}

data class UsbDriveInfo(
    val deviceId: Int,
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val manufacturerName: String?,
    val productName: String?,
    val hasPermission: Boolean,
    val isBotSupported: Boolean,
    val isUaspDetected: Boolean,
    val device: UsbDevice
) {
    val displayTitle: String
        get() {
            val parts = listOfNotNull(
                manufacturerName?.trim()?.takeIf { it.isNotEmpty() },
                productName?.trim()?.takeIf { it.isNotEmpty() }
            )
            return if (parts.isNotEmpty()) parts.joinToString(" ") else "USB Mass Storage"
        }

    val vidPid: String
        get() = "%04X:%04X".format(vendorId, productId)
}

class UsbDriveManager(private val context: Context) {

    companion object {
        const val ACTION_USB_PERMISSION = "com.rufusdroid.app.ACTION_USB_PERMISSION"
        private const val SUBCLASS_SCSI_TRANSPARENT = 0x06
        private const val PROTOCOL_BOT = 0x50
        private const val PROTOCOL_UASP = 0x62
    }

    private val usbManager: UsbManager = context.getSystemService(UsbManager::class.java)

    fun scanDrives(): List<UsbDriveInfo> {
        val result = mutableListOf<UsbDriveInfo>()
        for (device in usbManager.deviceList.values) {
            var hasMassStorage = false
            var hasBot = false
            var hasUasp = false

            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (intf.interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE) {
                    hasMassStorage = true
                    if (intf.interfaceSubclass == SUBCLASS_SCSI_TRANSPARENT) {
                        if (intf.interfaceProtocol == PROTOCOL_BOT && findEndpoints(intf) != null) {
                            hasBot = true
                        } else if (intf.interfaceProtocol == PROTOCOL_UASP) {
                            hasUasp = true
                        }
                    }
                }
            }

            if (hasMassStorage) {
                result.add(
                    UsbDriveInfo(
                        deviceId = device.deviceId,
                        deviceName = device.deviceName,
                        vendorId = device.vendorId,
                        productId = device.productId,
                        manufacturerName = device.manufacturerName,
                        productName = device.productName,
                        hasPermission = usbManager.hasPermission(device),
                        isBotSupported = hasBot,
                        isUaspDetected = hasUasp,
                        device = device
                    )
                )
            }
        }
        return result.sortedBy { it.deviceId }
    }

    fun findDeviceById(deviceId: Int): UsbDevice? {
        return usbManager.deviceList.values.firstOrNull { it.deviceId == deviceId }
    }

    fun hasPermission(device: UsbDevice): Boolean = usbManager.hasPermission(device)

    fun requestPermission(device: UsbDevice) {
        val intent = Intent(ACTION_USB_PERMISSION).apply {
            setPackage(context.packageName)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getBroadcast(context, device.deviceId, intent, flags)
        usbManager.requestPermission(device, pendingIntent)
    }

    /**
     * Briefly opens the drive over SCSI BOT to read INQUIRY & READ CAPACITY (10).
     */
    fun probeDevice(device: UsbDevice, logger: (String) -> Unit): UsbProbeState {
        if (!usbManager.hasPermission(device)) {
            return UsbProbeState.Idle
        }
        val trace = mutableListOf<String>()
        return try {
            openBotDevice(device, logger = { line -> trace.add(line) }, highSpeedMode = false).use { scsi ->
                val meta = AndroidVentoyAssetProvider(context.assets).loadMeta()
                val ventoyInfo = runCatching { VentoyDetector.detect(scsi, meta) }.getOrNull()
                UsbProbeState.Ready(
                    vendor = scsi.vendor,
                    product = scsi.product,
                    blockSize = scsi.blockSize,
                    blockCount = scsi.blockCount,
                    capacityBytes = scsi.capacityBytes,
                    ventoyInfo = ventoyInfo
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            trace.forEach { logger("PROBE: $it") }
            val msg = e.message ?: "Gagal membaca kapasitas"
            logger("PROBE ERROR: $msg")
            UsbProbeState.Error(msg)
        }
    }

    fun ejectDevice(device: UsbDevice, logger: (String) -> Unit) {
        if (!usbManager.hasPermission(device)) {
            throw IOException("Izin USB belum aktif.")
        }
        openBotDevice(device, logger = logger, highSpeedMode = false).use { scsi ->
            scsi.eject()
        }
    }

    fun openBotDevice(
        device: UsbDevice,
        logger: (String) -> Unit,
        highSpeedMode: Boolean = false
    ): ScsiBotDevice {
        if (!usbManager.hasPermission(device)) {
            throw IOException("Izin USB belum diberikan untuk perangkat ini.")
        }

        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            logger(
                "USB: [intf #$i] id=${intf.id} alt=${intf.alternateSetting} " +
                    "cls=${intf.interfaceClass} sub=${intf.interfaceSubclass} " +
                    "proto=0x%02X eps=${intf.endpointCount}".format(intf.interfaceProtocol)
            )
        }

        val botInterface = findBotInterface(device)
            ?: throw IOException("Interface Bulk-Only Transport (0x50) tidak ditemukan (kemungkinan UASP-only).")

        val (bulkIn, bulkOut) = findEndpoints(botInterface)
            ?: throw IOException("Endpoint Bulk IN/OUT tidak ditemukan pada interface BOT.")

        val connection = usbManager.openDevice(device)
            ?: throw IOException("Gagal membuka koneksi USB ke ${device.deviceName}.")

        val claimed = connection.claimInterface(botInterface, true)
        if (!claimed) {
            connection.close()
            throw IOException("Gagal mengklaim interface USB (driver kernel mungkin masih mengunci drive).")
        }

        val altCount = (0 until device.interfaceCount).count {
            device.getInterface(it).id == botInterface.id
        }
        val setIntfInfo = if (altCount > 1 || botInterface.alternateSetting != 0) {
            val ok = connection.setInterface(botInterface)
            "setInterface=$ok"
        } else {
            "setInterface=skip(alt tunggal)"
        }

        logger(
            "USB: Interface id=${botInterface.id} alt=${botInterface.alternateSetting} " +
                "diklaim ($setIntfInfo, IN=0x%02X/${bulkIn.maxPacketSize}B, OUT=0x%02X/${bulkOut.maxPacketSize}B)"
                    .format(bulkIn.address, bulkOut.address)
        )

        // Brief settle delay after detaching Android's usb-storage kernel driver.
        Thread.sleep(150)

        val devKey = "${device.deviceId}:${device.vendorId}:${device.productId}"
        val scsiDevice = ScsiBotDevice(connection, botInterface, bulkIn, bulkOut, logger, highSpeedMode, devKey)
        try {
            scsiDevice.initialize()
            return scsiDevice
        } catch (e: Exception) {
            scsiDevice.close()
            throw e
        }
    }

    private fun findBotInterface(device: UsbDevice): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE &&
                intf.interfaceSubclass == SUBCLASS_SCSI_TRANSPARENT &&
                intf.interfaceProtocol == PROTOCOL_BOT &&
                findEndpoints(intf) != null
            ) {
                return intf
            }
        }
        return null
    }

    private fun findEndpoints(intf: UsbInterface): Pair<UsbEndpoint, UsbEndpoint>? {
        var bulkIn: UsbEndpoint? = null
        var bulkOut: UsbEndpoint? = null
        for (i in 0 until intf.endpointCount) {
            val ep = intf.getEndpoint(i)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                if (ep.direction == UsbConstants.USB_DIR_IN) {
                    bulkIn = ep
                } else if (ep.direction == UsbConstants.USB_DIR_OUT) {
                    bulkOut = ep
                }
            }
        }
        return if (bulkIn != null && bulkOut != null) Pair(bulkIn, bulkOut) else null
    }
}
