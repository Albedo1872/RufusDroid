package com.rufusdroid.app.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.rufusdroid.app.engine.UsbFileManager
import com.rufusdroid.app.engine.UsbPartitionInfo
import com.rufusdroid.app.service.FlashStateHolder
import com.rufusdroid.app.usb.UsbDriveManager
import kotlinx.coroutines.runBlocking
import java.io.FileNotFoundException
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Read-only ContentProvider that streams files directly from a USB partition
 * (FAT32, exFAT, NTFS, ext4) to external apps via a ParcelFileDescriptor pipe
 * without copying the file to internal storage.
 */
class UsbFileProvider : ContentProvider() {

    private data class RegisteredFile(
        val deviceId: Int,
        val partition: UsbPartitionInfo,
        val filePath: String,
        val displayName: String,
        val sizeBytes: Long,
        val mimeType: String
    )

    companion object {
        private const val MAX_REGISTERED = 64
        private val registryLock = Any()
        private val registry = object : LinkedHashMap<String, RegisteredFile>(MAX_REGISTERED, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RegisteredFile>?): Boolean {
                return size > MAX_REGISTERED
            }
        }

        private val streamExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "usb-file-provider").apply { isDaemon = true }
        }

        private val quietLogger: (String) -> Unit = { msg ->
            if ("ERR" in msg || "Gagal" in msg || "STALL" in msg) {
                FlashStateHolder.log(msg)
            }
        }

        fun register(
            context: Context,
            deviceId: Int,
            partition: UsbPartitionInfo,
            filePath: String,
            displayName: String,
            sizeBytes: Long
        ): Pair<Uri, String> {
            val token = UUID.randomUUID().toString()
            val mime = guessMimeType(displayName)
            synchronized(registryLock) {
                registry[token] = RegisteredFile(
                    deviceId = deviceId,
                    partition = partition,
                    filePath = filePath,
                    displayName = displayName,
                    sizeBytes = sizeBytes,
                    mimeType = mime
                )
            }
            val uri = Uri.Builder()
                .scheme("content")
                .authority("${context.packageName}.usbfiles")
                .appendPath("open")
                .appendPath(token)
                .appendPath(displayName)
                .build()
            return Pair(uri, mime)
        }

        fun revokeForDevice(deviceId: Int) {
            synchronized(registryLock) {
                val it = registry.entries.iterator()
                while (it.hasNext()) {
                    if (it.next().value.deviceId == deviceId) it.remove()
                }
            }
        }

        fun clear() {
            synchronized(registryLock) {
                registry.clear()
            }
        }

        private fun lookup(uri: Uri): RegisteredFile? {
            val segs = uri.pathSegments ?: return null
            if (segs.size < 2 || segs[0] != "open") return null
            val token = segs[1]
            return synchronized(registryLock) { registry[token] }
        }

        internal fun guessMimeType(fileName: String): String {
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
            if (ext.isEmpty()) return "application/octet-stream"
            return when (ext) {
                "txt", "log", "md", "cfg", "conf", "ini", "sh", "yaml", "yml", "properties" -> "text/plain"
                "json" -> "application/json"
                "xml" -> "application/xml"
                "html", "htm" -> "text/html"
                "csv" -> "text/csv"
                "pdf" -> "application/pdf"
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "bmp" -> "image/bmp"
                "svg" -> "image/svg+xml"
                "mp4", "m4v" -> "video/mp4"
                "mkv" -> "video/x-matroska"
                "webm" -> "video/webm"
                "avi" -> "video/x-msvideo"
                "mp3" -> "audio/mpeg"
                "wav" -> "audio/wav"
                "flac" -> "audio/flac"
                "ogg" -> "audio/ogg"
                "m4a" -> "audio/mp4"
                "zip" -> "application/zip"
                "gz" -> "application/gzip"
                "xz" -> "application/x-xz"
                "tar" -> "application/x-tar"
                "7z" -> "application/x-7z-compressed"
                "iso" -> "application/x-iso9660-image"
                "apk" -> "application/vnd.android.package-archive"
                else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
            }
        }
    }

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? = lookup(uri)?.mimeType

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val entry = lookup(uri) ?: return null
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols, 1)
        val row = arrayOfNulls<Any>(cols.size)
        for (i in cols.indices) {
            row[i] = when (cols[i]) {
                OpenableColumns.DISPLAY_NAME -> entry.displayName
                OpenableColumns.SIZE -> entry.sizeBytes
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    @Throws(FileNotFoundException::class)
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if ('w' in mode || 't' in mode || 'a' in mode) {
            throw FileNotFoundException("Hanya mode baca yang didukung.")
        }
        val ctx = context ?: throw FileNotFoundException("Context provider tidak tersedia.")
        if (FlashStateHolder.state.value.isActive) {
            throw FileNotFoundException("Operasi USB lain sedang berjalan.")
        }
        val entry = lookup(uri) ?: throw FileNotFoundException("Sesi file tidak ditemukan atau sudah kedaluwarsa.")

        val driveManager = UsbDriveManager(ctx.applicationContext)
        val usbDevice = driveManager.findDeviceById(entry.deviceId)
            ?: throw FileNotFoundException("Perangkat USB tidak terhubung.")
        if (!driveManager.hasPermission(usbDevice)) {
            throw FileNotFoundException("Izin akses USB belum diberikan.")
        }

        val pipe = try {
            ParcelFileDescriptor.createPipe()
        } catch (e: IOException) {
            throw FileNotFoundException("Gagal membuat pipe streaming: ${e.message}")
        }
        val readSide = pipe[0]
        val writeSide = pipe[1]

        streamExecutor.execute {
            ParcelFileDescriptor.AutoCloseOutputStream(writeSide).use { out ->
                if (FlashStateHolder.state.value.isActive) return@use
                try {
                    val dev = driveManager.findDeviceById(entry.deviceId) ?: return@use
                    driveManager.openBotDevice(dev, quietLogger, highSpeedMode = false).use { scsi ->
                        runBlocking {
                            UsbFileManager.exportFile(
                                device = scsi,
                                partition = entry.partition,
                                srcPath = entry.filePath,
                                output = out,
                                logger = quietLogger
                            )
                        }
                    }
                } catch (_: IOException) {
                    // Expected when the receiving app closes the pipe early (e.g. peeking header/thumbnail).
                } catch (t: Throwable) {
                    FlashStateHolder.log("FS WARN: Gagal streaming '${entry.displayName}' (${t.message}).")
                }
            }
        }

        return readSide
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("UsbFileProvider bersifat baca-saja.")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("UsbFileProvider bersifat baca-saja.")

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("UsbFileProvider bersifat baca-saja.")
}
