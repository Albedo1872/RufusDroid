package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice

/**
 * Reusable callback bridge passed from Kotlin into native C filesystem engines
 * (ntfs-3g in Phase 3A; libarchive, e2fsprogs, and FatFs in later phases).
 * Methods return 0 on success and -1 on failure (storing the underlying exception
 * in [lastError]) so Java exceptions never unwind across C code.
 */
class NativeBlockCallback private constructor(
    private val readFn: (Long, Int, ByteArray) -> Unit,
    private val writeFn: (Long, Int, ByteArray) -> Unit,
    private val syncFn: () -> Unit,
    private val isCancelledFn: () -> Boolean,
    private val onLogFn: (String) -> Unit,
    private val onProgressFn: (Float, String) -> Unit
) {
    constructor(
        device: RawBlockDevice,
        isCancelledFn: () -> Boolean,
        onLogFn: (String) -> Unit,
        onProgressFn: (Float, String) -> Unit
    ) : this(
        readFn = { lba, count, buf -> device.readSectors(lba, count, buf, 0) },
        writeFn = { lba, count, buf -> device.writeSectors(lba, count, buf, 0) },
        syncFn = { device.syncCache() },
        isCancelledFn = isCancelledFn,
        onLogFn = onLogFn,
        onProgressFn = onProgressFn
    )

    companion object {
        fun forVirtualIo(
            readFn: (Long, Int, ByteArray) -> Unit,
            writeFn: (Long, Int, ByteArray) -> Unit,
            syncFn: () -> Unit = {},
            isCancelledFn: () -> Boolean = { false },
            onLogFn: (String) -> Unit = {},
            onProgressFn: (Float, String) -> Unit = { _, _ -> }
        ): NativeBlockCallback = NativeBlockCallback(
            readFn = readFn,
            writeFn = writeFn,
            syncFn = syncFn,
            isCancelledFn = isCancelledFn,
            onLogFn = onLogFn,
            onProgressFn = onProgressFn
        )
    }

    @Volatile
    var lastError: Throwable? = null
        private set

    @Suppress("unused")
    fun readSectors(lba: Long, count: Int, buf: ByteArray): Int {
        return try {
            readFn(lba, count, buf)
            0
        } catch (t: Throwable) {
            lastError = t
            -1
        }
    }

    @Suppress("unused")
    fun writeSectors(lba: Long, count: Int, buf: ByteArray): Int {
        return try {
            writeFn(lba, count, buf)
            0
        } catch (t: Throwable) {
            lastError = t
            -1
        }
    }

    @Suppress("unused")
    fun syncCache(): Int {
        return try {
            syncFn()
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

data class UsbFsEntry(
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long
)

data class UsbDirListing(
    val entries: List<UsbFsEntry>,
    val totalBytes: Long,
    val freeBytes: Long,
    val volumeLabel: String
)

class NativeFsListCallback {
    val entries = mutableListOf<UsbFsEntry>()
    var totalBytes: Long = 0L
        private set
    var freeBytes: Long = 0L
        private set
    var volumeLabel: String = ""
        private set

    @Suppress("unused")
    fun onStat(total: Long, free: Long, label: String) {
        totalBytes = total
        freeBytes = free
        volumeLabel = label
    }

    @Suppress("unused")
    fun onEntry(name: String, isDir: Boolean, sizeBytes: Long) {
        entries.add(UsbFsEntry(name = name, isDirectory = isDir, sizeBytes = sizeBytes))
    }
}

class NativeFsStreamCallback(
    private val onReadFn: ((ByteArray, Int) -> Int)? = null,
    private val onWriteFn: ((ByteArray, Int) -> Unit)? = null,
    private val onProgressFn: (Long) -> Unit = {}
) {
    @Volatile
    var lastError: Throwable? = null
        private set

    @Suppress("unused")
    fun readChunk(buf: ByteArray, maxLen: Int): Int {
        return try {
            val n = onReadFn?.invoke(buf, maxLen) ?: 0
            if (n < 0) 0 else n
        } catch (t: Throwable) {
            lastError = t
            -1
        }
    }

    @Suppress("unused")
    fun writeChunk(buf: ByteArray, len: Int): Int {
        return try {
            onWriteFn?.invoke(buf, len)
            0
        } catch (t: Throwable) {
            lastError = t
            -1
        }
    }

    @Suppress("unused")
    fun onProgress(doneBytes: Long) {
        onProgressFn(doneBytes)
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
    external fun nativeFsList(
        fsType: Int,
        blockSize: Int,
        partStartLba: Long,
        partSectorCount: Long,
        dirPath: String,
        blockCallback: NativeBlockCallback,
        fsCallback: NativeFsListCallback
    ): Int

    @JvmStatic
    external fun nativeFsMkdir(
        fsType: Int,
        blockSize: Int,
        partStartLba: Long,
        partSectorCount: Long,
        dirPath: String,
        blockCallback: NativeBlockCallback
    ): Int

    @JvmStatic
    external fun nativeFsRename(
        fsType: Int,
        blockSize: Int,
        partStartLba: Long,
        partSectorCount: Long,
        oldPath: String,
        newPath: String,
        blockCallback: NativeBlockCallback
    ): Int

    @JvmStatic
    external fun nativeFsCopyFile(
        fsType: Int,
        blockSize: Int,
        partStartLba: Long,
        partSectorCount: Long,
        srcPath: String,
        dstPath: String,
        blockCallback: NativeBlockCallback,
        streamCallback: NativeFsStreamCallback
    ): Int

    @JvmStatic
    external fun nativeFsDelete(
        fsType: Int,
        blockSize: Int,
        partStartLba: Long,
        partSectorCount: Long,
        targetPath: String,
        blockCallback: NativeBlockCallback
    ): Int

    @JvmStatic
    external fun nativeFsImportFile(
        fsType: Int,
        blockSize: Int,
        partStartLba: Long,
        partSectorCount: Long,
        destPath: String,
        blockCallback: NativeBlockCallback,
        streamCallback: NativeFsStreamCallback
    ): Int

    @JvmStatic
    external fun nativeFsExportFile(
        fsType: Int,
        blockSize: Int,
        partStartLba: Long,
        partSectorCount: Long,
        srcPath: String,
        blockCallback: NativeBlockCallback,
        streamCallback: NativeFsStreamCallback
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
