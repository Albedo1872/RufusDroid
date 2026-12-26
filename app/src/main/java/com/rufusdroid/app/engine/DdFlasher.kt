package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice
import kotlinx.coroutines.ensureActive
import java.io.IOException
import kotlin.coroutines.coroutineContext

enum class VerifyMode(val label: String, val maxBytes: Long) {
    NONE("Mati", 0L),
    FIRST_4MB("4 MB", 4L * 1024L * 1024L),
    FULL("Full", Long.MAX_VALUE)
}

enum class FlashPhase {
    WRITING,
    SYNCING,
    VERIFYING,
    PERSISTENCE
}

data class FlashProgress(
    val phase: FlashPhase,
    val bytesProcessed: Long,
    val totalBytes: Long,
    val speedMBps: Double,
    val etaSeconds: Long
)

class DdFlasher(
    private val chunkSizeBytes: Int = 64 * 1024,
    private val logger: (String) -> Unit = {}
) {
    suspend fun flash(
        source: ImageSource,
        device: RawBlockDevice,
        verifyFirstBytes: Long = 0L,
        persistence: PersistenceRequest? = null,
        onProgress: (FlashProgress) -> Unit
    ) {
        val blockSize = device.blockSize
        require(blockSize > 0) { "blockSize tidak valid: $blockSize" }
        require(source.sizeBytes > 0L) { "File ISO kosong (0 byte)." }

        val totalSectorsNeeded = (source.sizeBytes + blockSize - 1L) / blockSize
        if (totalSectorsNeeded > device.blockCount) {
            throw IllegalArgumentException(
                "Ukuran ISO (${source.sizeBytes} byte / $totalSectorsNeeded sektor) melebihi kapasitas USB " +
                    "(${device.capacityBytes} byte / ${device.blockCount} sektor)."
            )
        }

        val sectorsPerChunk = maxOf(1, chunkSizeBytes / blockSize)
        val alignedChunkBytes = sectorsPerChunk * blockSize
        val buffer = ByteArray(alignedChunkBytes)

        logger(
            "DD: Mulai menulis '${source.displayName}' (${source.sizeBytes} byte) " +
                "-> ${device.vendor} ${device.product} (chunk=$alignedChunkBytes byte)"
        )

        var sourceOffset = 0L
        var currentLba = 0L
        val startTimeNs = System.nanoTime()
        var lastEmitNs = startTimeNs - 150_000_000L

        while (sourceOffset < source.sizeBytes) {
            coroutineContext.ensureActive()

            val toRead = minOf(alignedChunkBytes.toLong(), source.sizeBytes - sourceOffset).toInt()
            val bytesRead = readFully(source, sourceOffset, buffer, toRead)
            if (bytesRead <= 0) {
                throw IOException("EOF tidak terduga pada offset $sourceOffset")
            }

            val sectorsToWrite = (bytesRead + blockSize - 1) / blockSize
            val paddedBytes = sectorsToWrite * blockSize
            if (paddedBytes > bytesRead) {
                buffer.fill(0, bytesRead, paddedBytes)
                logger("DD: Padding sektor terakhir dengan ${paddedBytes - bytesRead} byte nol.")
            }

            device.writeSectors(currentLba, sectorsToWrite, buffer, 0)

            sourceOffset += bytesRead
            currentLba += sectorsToWrite

            val nowNs = System.nanoTime()
            if (sourceOffset >= source.sizeBytes || nowNs - lastEmitNs >= 150_000_000L) {
                val elapsedSec = maxOf(0.001, (nowNs - startTimeNs) / 1_000_000_000.0)
                val speedBytesPerSec = sourceOffset / elapsedSec
                val speedMBps = speedBytesPerSec / (1024.0 * 1024.0)
                val remainingBytes = source.sizeBytes - sourceOffset
                val etaSeconds = if (speedBytesPerSec > 0) (remainingBytes / speedBytesPerSec).toLong() else 0L
                onProgress(
                    FlashProgress(
                        phase = FlashPhase.WRITING,
                        bytesProcessed = sourceOffset,
                        totalBytes = source.sizeBytes,
                        speedMBps = speedMBps,
                        etaSeconds = etaSeconds
                    )
                )
                lastEmitNs = nowNs
            }
        }

        coroutineContext.ensureActive()
        onProgress(
            FlashProgress(
                phase = FlashPhase.SYNCING,
                bytesProcessed = source.sizeBytes,
                totalBytes = source.sizeBytes,
                speedMBps = 0.0,
                etaSeconds = 0L
            )
        )
        device.syncCache()

        val bytesToVerify = minOf(verifyFirstBytes, source.sizeBytes)
        if (bytesToVerify > 0L) {
            verify(source, device, bytesToVerify, alignedChunkBytes, blockSize, onProgress)
        }

        val activePersistence = persistence?.takeIf { it.isActive }
        if (activePersistence != null) {
            coroutineContext.ensureActive()
            onProgress(
                FlashProgress(
                    phase = FlashPhase.PERSISTENCE,
                    bytesProcessed = 0L,
                    totalBytes = 100L,
                    speedMBps = 0.0,
                    etaSeconds = 0L
                )
            )
            logger("PERSIST: Menambahkan partisi persisten ext4 (${activePersistence.effectiveLabel})...")
            PersistencePartitioner.appendAndFormat(
                device = device,
                isoSizeBytes = source.sizeBytes,
                request = activePersistence,
                logger = logger
            ) { frac, _ ->
                val pct = (frac * 100f).toLong().coerceIn(0L, 100L)
                onProgress(
                    FlashProgress(
                        phase = FlashPhase.PERSISTENCE,
                        bytesProcessed = pct,
                        totalBytes = 100L,
                        speedMBps = 0.0,
                        etaSeconds = 0L
                    )
                )
            }
        }

        logger("DD: Proses selesai tanpa error.")
    }

    private suspend fun verify(
        source: ImageSource,
        device: RawBlockDevice,
        bytesToVerify: Long,
        alignedChunkBytes: Int,
        blockSize: Int,
        onProgress: (FlashProgress) -> Unit
    ) {
        logger("VERIFY: Memverifikasi ${Formatters.formatBytes(bytesToVerify)} ($bytesToVerify byte)...")
        val srcBuf = ByteArray(alignedChunkBytes)
        val devBuf = ByteArray(alignedChunkBytes)
        var verified = 0L
        var currentLba = 0L
        val startTimeNs = System.nanoTime()
        var lastEmitNs = startTimeNs - 150_000_000L

        while (verified < bytesToVerify) {
            coroutineContext.ensureActive()

            val toCompare = minOf(alignedChunkBytes.toLong(), bytesToVerify - verified).toInt()
            val read = readFully(source, verified, srcBuf, toCompare)
            if (read != toCompare) {
                throw IOException("VERIFY: Gagal membaca ulang sumber ISO pada offset $verified")
            }

            val sectorsToRead = (toCompare + blockSize - 1) / blockSize
            device.readSectors(currentLba, sectorsToRead, devBuf, 0)

            for (i in 0 until toCompare) {
                if (srcBuf[i] != devBuf[i]) {
                    throw IOException(
                        "VERIFY GAGAL: Data tidak cocok pada byte offset ${verified + i} " +
                            "(expected=0x%02X, actual=0x%02X)".format(
                                srcBuf[i].toInt() and 0xFF,
                                devBuf[i].toInt() and 0xFF
                            )
                    )
                }
            }

            verified += toCompare
            currentLba += sectorsToRead

            val nowNs = System.nanoTime()
            if (verified >= bytesToVerify || nowNs - lastEmitNs >= 150_000_000L) {
                val elapsedSec = maxOf(0.001, (nowNs - startTimeNs) / 1_000_000_000.0)
                val speedBytesPerSec = verified / elapsedSec
                val speedMBps = speedBytesPerSec / (1024.0 * 1024.0)
                val remaining = bytesToVerify - verified
                val etaSeconds = if (speedBytesPerSec > 0) (remaining / speedBytesPerSec).toLong() else 0L
                onProgress(
                    FlashProgress(
                        phase = FlashPhase.VERIFYING,
                        bytesProcessed = verified,
                        totalBytes = bytesToVerify,
                        speedMBps = speedMBps,
                        etaSeconds = etaSeconds
                    )
                )
                lastEmitNs = nowNs
            }
        }
        logger("VERIFY: ${Formatters.formatBytes(bytesToVerify)} cocok 100%.")
    }

    private fun readFully(source: ImageSource, startPos: Long, buffer: ByteArray, length: Int): Int {
        var total = 0
        while (total < length) {
            val n = source.readAt(startPos + total, buffer, total, length - total)
            if (n < 0) break
            total += n
        }
        return total
    }
}
