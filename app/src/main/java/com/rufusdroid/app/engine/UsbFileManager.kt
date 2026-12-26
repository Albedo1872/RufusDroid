package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.io.OutputStream
import kotlin.coroutines.coroutineContext

/**
 * High-level Kotlin wrapper over native NTFS (libntfs-3g), ext4 (libext2fs),
 * and FAT/exFAT (FatFs) userspace filesystem operations.
 */
object UsbFileManager {

    private fun ensureNative() {
        if (!NativeBridge.isLoaded) {
            throw IOException("Engine filesystem native tidak tersedia: ${NativeBridge.loadError ?: "library tidak dimuat"}")
        }
    }

    suspend fun listDirectory(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        dirPath: String,
        logger: (String) -> Unit = {}
    ): UsbDirListing {
        coroutineContext.ensureActive()
        ensureNative()
        require(partition.isSupported) { "Filesystem ${partition.fsLabel} belum didukung." }

        val job = coroutineContext[Job]
        val blkCb = NativeBlockCallback(device, { job?.isActive == false }, logger, { _, _ -> })
        val fsCb = NativeFsListCallback()

        val rc = NativeBridge.nativeFsList(
            fsType = partition.fsType.code,
            blockSize = device.blockSize,
            partStartLba = partition.startLba,
            partSectorCount = partition.sectorCount,
            dirPath = dirPath,
            blockCallback = blkCb,
            fsCallback = fsCb
        )
        checkResult(rc, job, blkCb.lastError, "Membaca folder '$dirPath'")

        val sorted = fsCb.entries.sortedWith(
            compareByDescending<UsbFsEntry> { it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        )
        return UsbDirListing(
            entries = sorted,
            totalBytes = fsCb.totalBytes,
            freeBytes = fsCb.freeBytes,
            volumeLabel = fsCb.volumeLabel
        )
    }

    suspend fun createDirectory(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        dirPath: String,
        logger: (String) -> Unit = {}
    ) {
        coroutineContext.ensureActive()
        ensureNative()
        require(partition.isSupported) { "Filesystem ${partition.fsLabel} belum didukung." }

        val job = coroutineContext[Job]
        val blkCb = NativeBlockCallback(device, { job?.isActive == false }, logger, { _, _ -> })
        val rc = NativeBridge.nativeFsMkdir(
            fsType = partition.fsType.code,
            blockSize = device.blockSize,
            partStartLba = partition.startLba,
            partSectorCount = partition.sectorCount,
            dirPath = dirPath,
            blockCallback = blkCb
        )
        checkResult(rc, job, blkCb.lastError, "Membuat folder '$dirPath'")
        device.syncCache()
    }

    suspend fun renamePath(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        oldPath: String,
        newPath: String,
        logger: (String) -> Unit = {}
    ) {
        coroutineContext.ensureActive()
        ensureNative()
        require(partition.isSupported) { "Filesystem ${partition.fsLabel} belum didukung." }

        val job = coroutineContext[Job]
        val blkCb = NativeBlockCallback(device, { job?.isActive == false }, logger, { _, _ -> })
        val rc = NativeBridge.nativeFsRename(
            fsType = partition.fsType.code,
            blockSize = device.blockSize,
            partStartLba = partition.startLba,
            partSectorCount = partition.sectorCount,
            oldPath = oldPath,
            newPath = newPath,
            blockCallback = blkCb
        )
        if (rc == -4) {
            throw IOException("Nama tujuan '${newPath.substringAfterLast('/')}' sudah ada.")
        }
        checkResult(rc, job, blkCb.lastError, "Mengganti nama '$oldPath'")
        device.syncCache()
    }

    suspend fun deletePath(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        targetPath: String,
        logger: (String) -> Unit = {}
    ) {
        coroutineContext.ensureActive()
        ensureNative()
        require(partition.isSupported) { "Filesystem ${partition.fsLabel} belum didukung." }

        val job = coroutineContext[Job]
        val blkCb = NativeBlockCallback(device, { job?.isActive == false }, logger, { _, _ -> })
        val rc = NativeBridge.nativeFsDelete(
            fsType = partition.fsType.code,
            blockSize = device.blockSize,
            partStartLba = partition.startLba,
            partSectorCount = partition.sectorCount,
            targetPath = targetPath,
            blockCallback = blkCb
        )
        checkResult(rc, job, blkCb.lastError, "Menghapus '$targetPath'")
        device.syncCache()
    }

    suspend fun importFile(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        destPath: String,
        source: ImageSource,
        logger: (String) -> Unit = {},
        onProgress: (Long) -> Unit = {}
    ) {
        var offset = 0L
        importStream(
            device = device,
            partition = partition,
            destPath = destPath,
            readChunk = { buf, maxLen ->
                if (offset >= source.sizeBytes) {
                    0
                } else {
                    val toRead = minOf(maxLen.toLong(), source.sizeBytes - offset).toInt()
                    val n = source.readAt(offset, buf, 0, toRead)
                    if (n <= 0) 0 else {
                        offset += n
                        n
                    }
                }
            },
            logger = logger,
            onProgress = onProgress
        )
    }

    /**
     * Streams arbitrary sequential bytes directly into a file on the USB partition.
     * [readChunk] returns `> 0` bytes read into `buf[0..n-1]`, `0` on EOF, or throws on error.
     * Works even when total file size is unknown (e.g. HTTP chunked downloads).
     * Returns total bytes written.
     */
    suspend fun importStream(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        destPath: String,
        readChunk: (ByteArray, Int) -> Int,
        logger: (String) -> Unit = {},
        onProgress: (Long) -> Unit = {}
    ): Long {
        coroutineContext.ensureActive()
        ensureNative()
        require(partition.isSupported) { "Filesystem ${partition.fsLabel} belum didukung." }

        val job = coroutineContext[Job]
        var totalWritten = 0L
        val blkCb = NativeBlockCallback(device, { job?.isActive == false }, logger, { _, _ -> })
        val streamCb = NativeFsStreamCallback(
            onReadFn = { buf, maxLen ->
                val n = readChunk(buf, maxLen)
                if (n > 0) totalWritten += n.toLong()
                if (n <= 0) 0 else n
            },
            onProgressFn = onProgress
        )

        val rc = NativeBridge.nativeFsImportFile(
            fsType = partition.fsType.code,
            blockSize = device.blockSize,
            partStartLba = partition.startLba,
            partSectorCount = partition.sectorCount,
            destPath = destPath,
            blockCallback = blkCb,
            streamCallback = streamCb
        )
        checkResult(rc, job, streamCb.lastError ?: blkCb.lastError, "Menulis file ke '$destPath'")
        device.syncCache()
        onProgress(totalWritten)
        return totalWritten
    }

    suspend fun exportFile(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        srcPath: String,
        output: OutputStream,
        logger: (String) -> Unit = {},
        onProgress: (Long) -> Unit = {}
    ) {
        coroutineContext.ensureActive()
        ensureNative()
        require(partition.isSupported) { "Filesystem ${partition.fsLabel} belum didukung." }

        val job = coroutineContext[Job]
        val blkCb = NativeBlockCallback(device, { job?.isActive == false }, logger, { _, _ -> })
        val streamCb = NativeFsStreamCallback(
            onWriteFn = { buf, len -> output.write(buf, 0, len) },
            onProgressFn = onProgress
        )

        val rc = NativeBridge.nativeFsExportFile(
            fsType = partition.fsType.code,
            blockSize = device.blockSize,
            partStartLba = partition.startLba,
            partSectorCount = partition.sectorCount,
            srcPath = srcPath,
            blockCallback = blkCb,
            streamCallback = streamCb
        )
        checkResult(rc, job, streamCb.lastError ?: blkCb.lastError, "Mengekspor '$srcPath'")
        output.flush()
    }

    fun joinPath(dirPath: String, name: String): String {
        val cleanDir = dirPath.trim().trim('/')
        val cleanName = name.trim().trim('/')
        return if (cleanDir.isEmpty()) "/$cleanName" else "/$cleanDir/$cleanName"
    }

    fun parentPath(dirPath: String): String {
        val clean = dirPath.trim().trim('/')
        if (clean.isEmpty()) return "/"
        val idx = clean.lastIndexOf('/')
        return if (idx <= 0) "/" else "/" + clean.substring(0, idx)
    }

    private fun checkResult(rc: Int, job: Job?, cause: Throwable?, action: String) {
        if (rc == -99 || job?.isActive == false) {
            throw CancellationException("$action dibatalkan.")
        }
        if (rc != 0) {
            val detail = cause?.message?.let { " ($it)" } ?: ""
            throw IOException("$action gagal (kode=$rc)$detail", cause)
        }
    }
}
