package com.rufusdroid.app.engine

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/**
 * 64-bit addressable read-only image source (supports ISO/IMG larger than 4 GB).
 */
interface ImageSource : Closeable {
    val displayName: String
    val sizeBytes: Long
    fun readAt(position: Long, buffer: ByteArray, offset: Int = 0, length: Int): Int
}

class FileImageSource(
    file: File,
    override val displayName: String = file.name
) : ImageSource {
    private val raf = RandomAccessFile(file, "r")
    override val sizeBytes: Long = file.length()

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (position >= sizeBytes) return -1
        raf.seek(position)
        val remaining = minOf(length.toLong(), sizeBytes - position).toInt()
        return raf.read(buffer, offset, remaining)
    }

    override fun close() {
        raf.close()
    }
}
