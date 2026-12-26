package com.rufusdroid.app

import com.rufusdroid.app.engine.DdFlasher
import com.rufusdroid.app.engine.FileImageSource
import com.rufusdroid.app.engine.FlashPhase
import com.rufusdroid.app.usb.FileMockBlockDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.Random

class DdFlasherTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun flash_alignedImage_matchesExactlyAndCallsSync() = runTest {
        val isoBytes = ByteArray(200 * 1024) // 200 KB (exact multiple of 512)
        Random(123).nextBytes(isoBytes)
        val isoFile = tempFolder.newFile("aligned.iso").apply { writeBytes(isoBytes) }
        val diskFile = tempFolder.newFile("disk.img")

        val phases = mutableSetOf<FlashPhase>()
        FileImageSource(isoFile).use { src ->
            FileMockBlockDevice(diskFile, blockCount = 1024).use { dev ->
                DdFlasher(chunkSizeBytes = 64 * 1024).flash(
                    source = src,
                    device = dev,
                    verifyFirstBytes = 4L * 1024 * 1024
                ) { p -> phases.add(p.phase) }

                assertEquals(1, dev.syncCallCount)
            }
        }

        assertTrue(FlashPhase.WRITING in phases)
        assertTrue(FlashPhase.SYNCING in phases)
        assertTrue(FlashPhase.VERIFYING in phases)

        val written = diskFile.readBytes().copyOfRange(0, isoBytes.size)
        assertArrayEquals(isoBytes, written)
    }

    @Test
    fun flash_unalignedImage_padsFinalSectorWithZeros() = runTest {
        val isoBytes = ByteArray(1234) { 0x5A } // 2 full sectors + 210 bytes
        val isoFile = tempFolder.newFile("unaligned.img").apply { writeBytes(isoBytes) }
        val diskFile = tempFolder.newFile("disk_unaligned.img")
        // Pre-fill disk with 0xFF so we can prove zero padding happened.
        diskFile.writeBytes(ByteArray(4096) { 0xFF.toByte() })

        FileImageSource(isoFile).use { src ->
            FileMockBlockDevice(diskFile, blockCount = 16).use { dev ->
                DdFlasher(chunkSizeBytes = 1024).flash(
                    source = src,
                    device = dev,
                    verifyFirstBytes = 4096
                ) {}
            }
        }

        val diskBytes = diskFile.readBytes()
        assertArrayEquals(isoBytes, diskBytes.copyOfRange(0, 1234))
        // Remainder of 3rd sector (1234..1535) must be zero-padded.
        for (i in 1234 until 1536) {
            assertEquals("Expected zero padding at $i", 0.toByte(), diskBytes[i])
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun flash_imageLargerThanDisk_throws() = runTest {
        val isoFile = tempFolder.newFile("big.iso").apply { writeBytes(ByteArray(4096)) }
        val diskFile = tempFolder.newFile("small.img")

        FileImageSource(isoFile).use { src ->
            FileMockBlockDevice(diskFile, blockCount = 4).use { dev -> // 2048 bytes
                DdFlasher().flash(src, dev) {}
            }
        }
    }

    @Test(expected = IOException::class)
    fun flash_verifyDetectsCorruption() = runTest {
        val isoFile = tempFolder.newFile("good.iso").apply { writeBytes(ByteArray(8192) { 0x11 }) }
        val diskFile = tempFolder.newFile("corrupt.img")

        FileImageSource(isoFile).use { src ->
            FileMockBlockDevice(
                file = diskFile,
                blockCount = 64,
                readTamperHook = { _, buf, off, _ ->
                    buf[off + 100] = 0x22
                }
            ).use { dev ->
                DdFlasher(chunkSizeBytes = 4096).flash(src, dev, verifyFirstBytes = 8192) {}
            }
        }
    }

    @Test
    fun flash_cancellationStopsCleanly() = runTest {
        val isoFile = tempFolder.newFile("cancel.iso").apply { writeBytes(ByteArray(512 * 1024)) }
        val diskFile = tempFolder.newFile("cancel_disk.img")
        var cancelled = false

        val job = launch {
            try {
                FileImageSource(isoFile).use { src ->
                    FileMockBlockDevice(diskFile, blockCount = 2048).use { dev ->
                        var count = 0
                        DdFlasher(chunkSizeBytes = 4096).flash(src, dev) {
                            count++
                            if (count >= 1) {
                                this@launch.cancel(CancellationException("stop"))
                            }
                        }
                    }
                }
            } catch (_: CancellationException) {
                cancelled = true
            }
        }
        job.join()
        assertTrue("Expected flash job to be cancelled", cancelled)
    }
}
