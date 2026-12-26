package com.rufusdroid.app.usb

import java.io.File
import java.io.RandomAccessFile

/**
 * Local file-backed mock block device for JVM unit testing and offline development.
 */
class FileMockBlockDevice(
    file: File,
    override val blockCount: Long,
    override val blockSize: Int = 512,
    override val vendor: String = "Mock",
    override val product: String = "VirtualDisk",
    private val readTamperHook: ((lba: Long, buffer: ByteArray, offset: Int, length: Int) -> Unit)? = null
) : RawBlockDevice {

    private val raf = RandomAccessFile(file, "rw")
    var syncCallCount: Int = 0
        private set
    var ejectCallCount: Int = 0
        private set

    init {
        raf.setLength(blockCount * blockSize.toLong())
    }

    override fun readSectors(lba: Long, sectorCount: Int, buffer: ByteArray, offset: Int) {
        require(lba >= 0 && lba + sectorCount <= blockCount) {
            "Read out of bounds: lba=$lba count=$sectorCount blockCount=$blockCount"
        }
        val length = sectorCount * blockSize
        raf.seek(lba * blockSize.toLong())
        raf.readFully(buffer, offset, length)
        readTamperHook?.invoke(lba, buffer, offset, length)
    }

    override fun writeSectors(lba: Long, sectorCount: Int, buffer: ByteArray, offset: Int) {
        require(lba >= 0 && lba + sectorCount <= blockCount) {
            "Write out of bounds: lba=$lba count=$sectorCount blockCount=$blockCount"
        }
        val length = sectorCount * blockSize
        raf.seek(lba * blockSize.toLong())
        raf.write(buffer, offset, length)
    }

    override fun syncCache() {
        raf.fd.sync()
        syncCallCount++
    }

    override fun eject() {
        syncCache()
        ejectCallCount++
    }

    override fun close() {
        raf.close()
    }
}
