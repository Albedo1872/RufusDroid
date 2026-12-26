package com.rufusdroid.app.usb

import java.io.Closeable

/**
 * Abstraction for raw sector-level block devices (USB OTG SCSI BOT or local mock image).
 * Keeps the flashing & formatting engines completely decoupled from Android's UsbManager API.
 */
interface RawBlockDevice : Closeable {
    val blockSize: Int
    val blockCount: Long
    val vendor: String
    val product: String

    val capacityBytes: Long
        get() = blockCount * blockSize.toLong()

    fun readSectors(lba: Long, sectorCount: Int, buffer: ByteArray, offset: Int = 0)
    fun writeSectors(lba: Long, sectorCount: Int, buffer: ByteArray, offset: Int = 0)
    fun syncCache()
    fun eject() {}
}
