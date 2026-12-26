package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice

/**
 * Reusable callback bridge passed from Kotlin into native C filesystem engines
 * (ntfs-3g in Phase 3A; libarchive, e2fsprogs, and FatFs in later phases).
 * Methods return 0 on success and -1 on failure (storing the underlying exception
 * in [lastError]) so Java exceptions never unwind across C code.
 */
class NativeBlockCallback(
    private val device: RawBlockDevice,
    private val isCancelledFn: () -> Boolean,
    private val onLogFn: (String) -> Unit,
    private val onProgressFn: (Float, String) -> Unit
) {
    @Volatile
    var lastError: Throwable? = null
        private set

    @Suppress("unused")
    fun readSectors(lba: Long, count: Int, buf: ByteArray): Int {
        return try {
            device.readSectors(lba, count, buf, 0)
            0
        } catch (t: Throwable) {
            lastError = t
            -1
        }
    }

    @Suppress("unused")
    fun writeSectors(lba: Long, count: Int, buf: ByteArray): Int {
        return try {
            device.writeSectors(lba, count, buf, 0)
            0
        } catch (t: Throwable) {
            lastError = t
            -1
        }
    }

    @Suppress("unused")
    fun syncCache(): Int {
        return try {
            device.syncCache()
            0
        } catch (t: Throwable) {
            lastError = t
            -1
        }
    }

    @Suppress("unused")
    fun isCancelled(): Boolean = isCancelledFn()

    @Suppress("unused")
    fun log(msg: String) {
        onLogFn(msg)
    }

    @Suppress("unused")
    fun progress(fraction: Float, msg: String) {
        onProgressFn(fraction, msg)
    }
}

/**
 * Streaming callback wrapping an [ImageSource] for native ISO (UDF/ISO9660) extraction.
 */
class NativeIsoSource(
    private val source: ImageSource,
    private val onProgressFn: (bytesDone: Long, totalBytes: Long, filesDone: Long, totalFiles: Long, currentPath: String) -> Unit
) {
    @Volatile
    var lastError: Throwable? = null
        private set

    @Suppress("unused")
    fun readAt(offset: Long, length: Int, buf: ByteArray): Int {
        return try {
            val n = source.readAt(offset, buf, 0, length)
            if (n < 0) -1 else n
        } catch (t: Throwable) {
            lastError = t
            -1
        }
    }

    @Suppress("unused")
    fun onExtractProgress(bytesDone: Long, totalBytes: Long, filesDone: Long, totalFiles: Long, currentPath: String) {
        onProgressFn(bytesDone, totalBytes, filesDone, totalFiles, currentPath)
    }
}

object NativeBridge {
    val isLoaded: Boolean
    val loadError: String?

    init {
        var ok = false
        var err: String? = null
        try {
            System.loadLibrary("rufusdroid_native")
            ok = true
        } catch (t: Throwable) {
            err = t.message ?: t::class.java.simpleName
        }
        isLoaded = ok
        loadError = err
    }

    val ntfs3gVersion: String
        get() = if (isLoaded) runCatching { nativeGetNtfs3gVersion() }.getOrDefault("unknown") else "unavailable"

    val e2fsprogsVersion: String
        get() = if (isLoaded) runCatching { nativeGetE2fsprogsVersion() }.getOrDefault("unknown") else "unavailable"

    @JvmStatic
    external fun nativeGetNtfs3gVersion(): String

    @JvmStatic
    external fun nativeGetE2fsprogsVersion(): String

    @JvmStatic
    external fun nativeFormatExt4(
        blockSize: Int,
        partStartLba: Long,
        partSectorCount: Long,
        fsBlockSize: Int,
        volumeLabel: String,
        uuidBytes: ByteArray,
        initialFileName: String?,
        initialFileContent: ByteArray?,
        callback: NativeBlockCallback
    ): Int

    @JvmStatic
    external fun nativeExtractIsoToNtfs(
        blockSize: Int,
        partStartLba: Long,
        partSectorCount: Long,
        isoSizeBytes: Long,
        isoSource: NativeIsoSource,
        unattendXmlBytes: ByteArray?,
        callback: NativeBlockCallback
    ): Int

    @JvmStatic
    external fun nativeFormatNtfs(
        blockSize: Int,
        partStartLba: Long,
        partSectorCount: Long,
        clusterSizeBytes: Int,
        volumeLabel: String,
        callback: NativeBlockCallback
    ): Int
}
