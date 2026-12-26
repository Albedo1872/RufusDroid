package com.rufusdroid.app

import com.rufusdroid.app.engine.DiskFormatter
import com.rufusdroid.app.engine.ExFatFormatter
import com.rufusdroid.app.engine.Ext4Formatter
import com.rufusdroid.app.engine.PartitionLayout
import com.rufusdroid.app.engine.PartitionTableWriter
import com.rufusdroid.app.engine.PersistencePartitioner
import com.rufusdroid.app.engine.PersistencePreset
import com.rufusdroid.app.engine.PersistenceRequest
import com.rufusdroid.app.engine.Fat32Formatter
import com.rufusdroid.app.engine.NativeBridge
import com.rufusdroid.app.engine.NtfsFormatter
import com.rufusdroid.app.engine.FormatOperation
import com.rufusdroid.app.engine.FormatRequest
import com.rufusdroid.app.engine.PartitionScheme
import com.rufusdroid.app.engine.TargetFilesystem
import com.rufusdroid.app.usb.FileMockBlockDevice
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class FormatterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // 40 MiB = 81,920 sectors (enough for >= 65,525 FAT32 clusters at 512 B/cluster)
    private val testBlockCount = 40L * 1024L * 1024L / 512L

    private fun prepareImageFile(name: String): File {
        val dumpDir = System.getenv("RUFUS_DUMP_TEST_IMAGES_DIR")
        return if (!dumpDir.isNullOrBlank()) {
            val dir = File(dumpDir).apply { mkdirs() }
            File(dir, name)
        } else {
            tempFolder.newFile(name)
        }
    }

    @Test
    fun format_mbrFat32_writesValidSignatures() = runTest {
        val file = prepareImageFile("mbr-fat32.img")
        FileMockBlockDevice(file, blockCount = testBlockCount).use { dev ->
            DiskFormatter.execute(
                dev,
                FormatRequest(
                    operation = FormatOperation.QUICK_FORMAT,
                    scheme = PartitionScheme.MBR,
                    filesystem = TargetFilesystem.FAT32,
                    clusterSizeBytes = 0,
                    align4k = true,
                    volumeLabel = "RUFUSDROID"
                )
            )
            assertEquals(1, dev.syncCallCount)
        }

        RandomAccessFile(file, "r").use { raf ->
            val mbr = ByteArray(512).also { raf.readFully(it) }
            assertEquals(0x55.toByte(), mbr[510])
            assertEquals(0xAA.toByte(), mbr[511])
            assertEquals(0x0C.toByte(), mbr[450])

            raf.seek(2048L * 512L)
            val boot = ByteArray(512).also { raf.readFully(it) }
            assertEquals("FAT32   ", String(boot, 82, 8, Charsets.US_ASCII))
            assertEquals(0x55.toByte(), boot[510])
            assertEquals(0xAA.toByte(), boot[511])
        }
    }

    @Test
    fun format_gptFat32_writesValidHeaders() = runTest {
        val file = prepareImageFile("gpt-fat32.img")
        FileMockBlockDevice(file, blockCount = testBlockCount).use { dev ->
            DiskFormatter.execute(
                dev,
                FormatRequest(
                    scheme = PartitionScheme.GPT,
                    filesystem = TargetFilesystem.FAT32,
                    volumeLabel = "TESTFAT32"
                )
            )
        }

        RandomAccessFile(file, "r").use { raf ->
            raf.seek(512L)
            val gpt = ByteArray(512).also { raf.readFully(it) }
            assertEquals("EFI PART", String(gpt, 0, 8, Charsets.US_ASCII))

            raf.seek((testBlockCount - 1L) * 512L)
            val backupGpt = ByteArray(512).also { raf.readFully(it) }
            assertEquals("EFI PART", String(backupGpt, 0, 8, Charsets.US_ASCII))
        }
    }

    @Test
    fun format_mbrExfat_writesValidBootAndChecksum() = runTest {
        val file = prepareImageFile("mbr-exfat.img")
        FileMockBlockDevice(file, blockCount = testBlockCount).use { dev ->
            DiskFormatter.execute(
                dev,
                FormatRequest(
                    scheme = PartitionScheme.MBR,
                    filesystem = TargetFilesystem.EXFAT,
                    volumeLabel = "RufusExFAT"
                )
            )
        }

        RandomAccessFile(file, "r").use { raf ->
            val mbr = ByteArray(512).also { raf.readFully(it) }
            assertEquals(0x07.toByte(), mbr[450])

            raf.seek(2048L * 512L)
            val region = ByteArray(12 * 512).also { raf.readFully(it) }
            assertEquals("EXFAT   ", String(region, 3, 8, Charsets.US_ASCII))
            val expectedCksum = ExFatFormatter.exfatChecksum32(region, 11 * 512, skipBootFlags = true)
            val storedCksum = ByteBuffer.wrap(region, 11 * 512, 4).order(ByteOrder.LITTLE_ENDIAN).int
            assertEquals(expectedCksum, storedCksum)
        }
    }

    @Test
    fun format_gptExfat_writesValidBootRegion() = runTest {
        val file = prepareImageFile("gpt-exfat.img")
        FileMockBlockDevice(file, blockCount = testBlockCount).use { dev ->
            DiskFormatter.execute(
                dev,
                FormatRequest(
                    scheme = PartitionScheme.GPT,
                    filesystem = TargetFilesystem.EXFAT,
                    clusterSizeBytes = 32 * 1024,
                    volumeLabel = "GPT_EXFAT"
                )
            )
        }

        RandomAccessFile(file, "r").use { raf ->
            raf.seek(512L)
            val gpt = ByteArray(512).also { raf.readFully(it) }
            assertEquals("EFI PART", String(gpt, 0, 8, Charsets.US_ASCII))

            raf.seek(2048L * 512L)
            val boot = ByteArray(512).also { raf.readFully(it) }
            assertEquals("EXFAT   ", String(boot, 3, 8, Charsets.US_ASCII))
            assertEquals(6.toByte(), boot[109]) // 2^6 * 512 = 32 KB
        }
    }

    @Test
    fun wipeOnly_clearsMbrAndBackupGpt() = runTest {
        val file = tempFolder.newFile("wipe.img")
        FileMockBlockDevice(file, blockCount = testBlockCount).use { dev ->
            // Seed with GPT first
            DiskFormatter.execute(dev, FormatRequest(scheme = PartitionScheme.GPT, filesystem = TargetFilesystem.EXFAT))
            // Now wipe
            DiskFormatter.execute(dev, FormatRequest(operation = FormatOperation.WIPE_ONLY))
        }

        RandomAccessFile(file, "r").use { raf ->
            val head = ByteArray(1024).also { raf.readFully(it) }
            assertTrue(head.all { it == 0.toByte() })

            raf.seek((testBlockCount - 33L) * 512L)
            val tail = ByteArray(33 * 512).also { raf.readFully(it) }
            assertTrue(tail.all { it == 0.toByte() })
        }
    }

    @Test
    fun labelSanitization_respectsLimits() {
        assertEquals("MY_DISK_1", Fat32Formatter.sanitizeLabel("my_disk_1!").take(9))
        assertEquals("ABCDEFGHIJK", Fat32Formatter.sanitizeLabel("abcdefghijklmno"))
        assertEquals("MyDisk", ExFatFormatter.sanitizeLabel("My<Disk>:"))
        assertEquals("MyLongNtfsVolumeLabel_1234567890", NtfsFormatter.sanitizeLabel("MyLongNtfsVolumeLabel_1234567890_EXTRA"))
        assertEquals("Clean", NtfsFormatter.sanitizeLabel("Cl<e>a?n"))
        assertEquals("MyExt4Label_1234", Ext4Formatter.sanitizeLabel("MyExt4Label_1234_EXTRA"))
        assertEquals("no_slash", Ext4Formatter.sanitizeLabel("no_/slash"))
    }

    private fun requireOrAssumeNative() {
        if (System.getenv("RUFUS_REQUIRE_NATIVE") == "true") {
            assertTrue("Native library required in CI: ${NativeBridge.loadError}", NativeBridge.isLoaded)
        } else {
            assumeTrue("Native library not loaded: ${NativeBridge.loadError}", NativeBridge.isLoaded)
        }
    }

    @Test
    fun format_mbrNtfs_writesValidBootSector() = runTest {
        requireOrAssumeNative()
        val file = prepareImageFile("mbr-ntfs.img")
        FileMockBlockDevice(file, blockCount = testBlockCount).use { dev ->
            DiskFormatter.execute(
                dev,
                FormatRequest(
                    scheme = PartitionScheme.MBR,
                    filesystem = TargetFilesystem.NTFS,
                    clusterSizeBytes = 0,
                    align4k = true,
                    volumeLabel = "RufusNTFS"
                )
            )
            assertTrue(dev.syncCallCount >= 1)
        }

        RandomAccessFile(file, "r").use { raf ->
            val mbr = ByteArray(512).also { raf.readFully(it) }
            assertEquals(0x07.toByte(), mbr[450])

            raf.seek(2048L * 512L)
            val boot = ByteArray(512).also { raf.readFully(it) }
            assertEquals("NTFS    ", String(boot, 3, 8, Charsets.US_ASCII))
            assertEquals(0x55.toByte(), boot[510])
            assertEquals(0xAA.toByte(), boot[511])
            assertEquals(8.toByte(), boot[13]) // 4 KB default cluster
        }
    }

    @Test
    fun format_gptNtfs_32kCluster_writesValidBootSector() = runTest {
        requireOrAssumeNative()
        val file = prepareImageFile("gpt-ntfs.img")
        FileMockBlockDevice(file, blockCount = testBlockCount).use { dev ->
            DiskFormatter.execute(
                dev,
                FormatRequest(
                    scheme = PartitionScheme.GPT,
                    filesystem = TargetFilesystem.NTFS,
                    clusterSizeBytes = 32 * 1024,
                    align4k = true,
                    volumeLabel = "GPT_NTFS_LABEL"
                )
            )
        }

        RandomAccessFile(file, "r").use { raf ->
            raf.seek(512L)
            val gpt = ByteArray(512).also { raf.readFully(it) }
            assertEquals("EFI PART", String(gpt, 0, 8, Charsets.US_ASCII))

            raf.seek(2048L * 512L)
            val boot = ByteArray(512).also { raf.readFully(it) }
            assertEquals("NTFS    ", String(boot, 3, 8, Charsets.US_ASCII))
            assertEquals(64.toByte(), boot[13]) // 64 * 512 = 32 KB cluster
        }
    }

    @Test
    fun format_mbrExt4_writesValidSuperblock() = runTest {
        requireOrAssumeNative()
        val file = prepareImageFile("mbr-ext4.img")
        FileMockBlockDevice(file, blockCount = testBlockCount).use { dev ->
            DiskFormatter.execute(
                dev,
                FormatRequest(
                    scheme = PartitionScheme.MBR,
                    filesystem = TargetFilesystem.EXT4,
                    clusterSizeBytes = 0,
                    align4k = true,
                    volumeLabel = "RufusExt4_MBR"
                )
            )
            assertTrue(dev.syncCallCount >= 1)
        }

        RandomAccessFile(file, "r").use { raf ->
            val mbr = ByteArray(512).also { raf.readFully(it) }
            assertEquals(0x83.toByte(), mbr[450])

            raf.seek(2048L * 512L + 1024L + 56L)
            val magic = ByteArray(2).also { raf.readFully(it) }
            assertEquals(0x53.toByte(), magic[0])
            assertEquals(0xEF.toByte(), magic[1])
        }
    }

    @Test
    fun format_gptExt4_writesValidSuperblock() = runTest {
        requireOrAssumeNative()
        val file = prepareImageFile("gpt-ext4.img")
        FileMockBlockDevice(file, blockCount = testBlockCount).use { dev ->
            DiskFormatter.execute(
                dev,
                FormatRequest(
                    scheme = PartitionScheme.GPT,
                    filesystem = TargetFilesystem.EXT4,
                    clusterSizeBytes = 4096,
                    align4k = true,
                    volumeLabel = "RufusExt4_GPT"
                )
            )
        }

        RandomAccessFile(file, "r").use { raf ->
            raf.seek(512L)
            val gpt = ByteArray(512).also { raf.readFully(it) }
            assertEquals("EFI PART", String(gpt, 0, 8, Charsets.US_ASCII))

            raf.seek(2048L * 512L + 1024L + 56L)
            val magic = ByteArray(2).also { raf.readFully(it) }
            assertEquals(0x53.toByte(), magic[0])
            assertEquals(0xEF.toByte(), magic[1])
        }
    }

    @Test
    fun persistence_appendToMbrHybrid_createsExt4WithConf() = runTest {
        requireOrAssumeNative()
        val file = prepareImageFile("persist-mbr-debian.img")
        val isoBytes = 10L * 1024L * 1024L
        val isoSectors = isoBytes / 512L
        FileMockBlockDevice(file, blockCount = testBlockCount).use { dev ->
            PartitionTableWriter.writeMbr(
                dev,
                PartitionLayout(2048L, isoSectors - 2048L),
                0x17.toByte()
            )
            val layout = PersistencePartitioner.appendAndFormat(
                device = dev,
                isoSizeBytes = isoBytes,
                request = PersistenceRequest(
                    enabled = true,
                    sizeBytes = 20L * 1024L * 1024L,
                    preset = PersistencePreset.DEBIAN_KALI
                )
            )
            assertTrue(layout.startLba >= isoSectors)
            assertTrue(layout.sectorCount >= Ext4Formatter.MIN_EXT4_SECTORS)
        }

        RandomAccessFile(file, "r").use { raf ->
            val mbr = ByteArray(512).also { raf.readFully(it) }
            assertEquals(0x83.toByte(), mbr[446 + 16 + 4])
        }
    }

    @Test
    fun persistence_appendToGptHybrid_expandsAndCreatesExt4() = runTest {
        requireOrAssumeNative()
        val file = prepareImageFile("persist-gpt-ubuntu.img")
        val isoBytes = 12L * 1024L * 1024L
        val isoSectors = isoBytes / 512L
        FileMockBlockDevice(file, blockCount = testBlockCount).use { dev ->
            val p1 = PartitionLayout(2048L, isoSectors - 2048L - 33L)
            PartitionTableWriter.writeGpt(dev, p1, "ISO_DATA")

            val layout = PersistencePartitioner.appendAndFormat(
                device = dev,
                isoSizeBytes = isoBytes,
                request = PersistenceRequest(
                    enabled = true,
                    useAllRemaining = true,
                    preset = PersistencePreset.UBUNTU
                )
            )
            assertTrue(layout.startLba >= isoSectors)
            assertTrue(layout.sectorCount >= Ext4Formatter.MIN_EXT4_SECTORS)
        }
    }
}
