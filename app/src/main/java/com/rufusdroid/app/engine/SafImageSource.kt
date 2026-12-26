package com.rufusdroid.app.engine

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

data class SelectedIsoInfo(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val metadata: IsoMetadata = IsoMetadata()
)

/**
 * Android Storage Access Framework (SAF) image source using FileChannel for strictly 64-bit offsets.
 */
class SafImageSource(
    private val pfd: ParcelFileDescriptor,
    private val inputStream: FileInputStream,
    private val channel: FileChannel,
    override val displayName: String,
    override val sizeBytes: Long
) : ImageSource {

    companion object {
        fun inspect(contentResolver: ContentResolver, uri: Uri, includeMetadata: Boolean = true): SelectedIsoInfo {
            var name = uri.lastPathSegment ?: "image.iso"
            var size = -1L

            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                            name = cursor.getString(nameIdx)
                        }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            size = cursor.getLong(sizeIdx)
                        }
                    }
                }

            if (size <= 0L) {
                contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    size = pfd.statSize
                }
            }

            if (size <= 0L) {
                throw IOException("Ukuran file ISO tidak bisa dibaca atau file kosong.")
            }

            val metadata = if (includeMetadata) {
                try {
                    openBasic(contentResolver, uri, name, size).use { src ->
                        IsoMetadataReader.read(src)
                    }
                } catch (_: Exception) {
                    IsoMetadata()
                }
            } else {
                IsoMetadata()
            }

            return SelectedIsoInfo(uri = uri, displayName = name, sizeBytes = size, metadata = metadata)
        }

        fun open(contentResolver: ContentResolver, uri: Uri): SafImageSource {
            val info = inspect(contentResolver, uri, includeMetadata = false)
            return openBasic(contentResolver, uri, info.displayName, info.sizeBytes)
        }

        private fun openBasic(
            contentResolver: ContentResolver,
            uri: Uri,
            name: String,
            fallbackSize: Long
        ): SafImageSource {
            val pfd = contentResolver.openFileDescriptor(uri, "r")
                ?: throw IOException("Gagal membuka file descriptor untuk $uri")
            val stream = FileInputStream(pfd.fileDescriptor)
            val channel = stream.channel
            val actualSize = try {
                val chSize = channel.size()
                if (chSize > 0L) chSize else fallbackSize
            } catch (_: Exception) {
                fallbackSize
            }
            return SafImageSource(pfd, stream, channel, name, actualSize)
        }
    }

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (position >= sizeBytes) return -1
        val bb = ByteBuffer.wrap(buffer, offset, length)
        return channel.read(bb, position)
    }

    override fun close() {
        try {
            channel.close()
        } catch (_: Exception) {
        }
        try {
            inputStream.close()
        } catch (_: Exception) {
        }
        try {
            pfd.close()
        } catch (_: Exception) {
        }
    }
}
