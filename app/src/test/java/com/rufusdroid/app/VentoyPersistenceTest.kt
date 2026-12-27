package com.rufusdroid.app

import com.rufusdroid.app.engine.CompactSparseImage
import com.rufusdroid.app.engine.DiskFormatter
import com.rufusdroid.app.engine.FormatRequest
import com.rufusdroid.app.engine.ImageSource
import com.rufusdroid.app.engine.NativeBridge
import com.rufusdroid.app.engine.PartitionScanner
import com.rufusdroid.app.engine.PartitionScheme
import com.rufusdroid.app.engine.TargetFilesystem
import com.rufusdroid.app.engine.UsbFileManager
import com.rufusdroid.app.engine.UsbFsType
import com.rufusdroid.app.engine.UsbPartitionInfo
import com.rufusdroid.app.engine.VentoyPersistenceEngine
import com.rufusdroid.app.engine.VentoyPersistenceJson
import com.rufusdroid.app.engine.VentoyPersistencePreset
import com.rufusdroid.app.engine.VentoyPersistenceRequest
import com.rufusdroid.app.usb.FileMockBlockDevice
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

class VentoyPersistenceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun bytesSource(name: String, data: ByteArray): ImageSource = object : ImageSource {
        override val displayName: String = name
        override val sizeBytes: Long = data.size.toLong()
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            if (position >= sizeBytes) return -1
            val n = minOf(length, data.size - position.toInt())
            data.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
            return n
        }
        override fun close() {}
    }

    @Test
    fun json_upsertRelinkRemoveAndMergeControl_preservesUnrelatedKeys() {
        val initial = """
            {
                "control": [
                    { "VTOY_WIN11_BYPASS_CHECK": "1" }
                ],
                "theme": {
                    "file": "/ventoy/theme/theme.txt",
                    "gfxmode": "1920x1080"
                },
                "menu_alias": [
                    { "image": "/ubuntu.iso", "alias": "Ubuntu Desktop" }
                ]
            }
        """.trimIndent()

        // Upsert with BOM prefix
        val added = VentoyPersistenceJson.upsertLink("\uFEFF$initial", "/ubuntu.iso", "/persistence/ubuntu.dat", true)
        assertTrue(added.contains("\"theme\""))
        assertTrue(added.contains("\"menu_alias\""))
        assertTrue(added.contains("\"VTOY_WIN11_BYPASS_CHECK\""))
        val links1 = VentoyPersistenceJson.extractLinks(added)
        assertEquals(1, links1.size)
        assertEquals("/ubuntu.iso", links1[0].imagePath)
        assertEquals("/persistence/ubuntu.dat", links1[0].backendPath)
        assertEquals(1, links1[0].autosel)

        // Relink to a different ISO without losing theme/control
        val relinked = VentoyPersistenceJson.relinkBackend(added, "/ubuntu.iso", "/mint.iso", "/persistence/ubuntu.dat", false)
        val links2 = VentoyPersistenceJson.extractLinks(relinked)
        assertEquals(1, links2.size)
        assertEquals("/mint.iso", links2[0].imagePath)
        assertNull(links2[0].autosel)
        assertTrue(relinked.contains("\"theme\""))

        // mergeControl updates control while keeping persistence
        val newControl = """{ "control": [ { "VTOY_MENU_TIMEOUT": "10" } ] }"""
        val merged = VentoyPersistenceJson.mergeControl(relinked, newControl)
        assertTrue(merged.contains("\"VTOY_MENU_TIMEOUT\""))
        assertFalse(merged.contains("\"VTOY_WIN11_BYPASS_CHECK\""))
        assertEquals(1, VentoyPersistenceJson.extractLinks(merged).size)
        assertTrue(merged.contains("\"theme\""))

        // Remove link also cleans up empty persistence array
        val removed = VentoyPersistenceJson.removeLink(merged, "/mint.iso", "/persistence/ubuntu.dat")
        assertTrue(VentoyPersistenceJson.extractLinks(removed).isEmpty())
        assertFalse(removed.contains("\"persistence\""))
        assertTrue(removed.contains("\"VTOY_MENU_TIMEOUT\""))
    }

    @Test
    fun json_handlesMultiBackendArray() {
        val raw = """
            {
                "persistence": [
                    {
                        "image": "/kali.iso",
                        "backend": ["/persistence/k1.dat", "/persistence/k2.dat"],
                        "autosel": 2,
                        "timeout": 10
                    }
                ]
            }
        """.trimIndent()

        val links = VentoyPersistenceJson.extractLinks(raw)
        assertEquals(2, links.size)

        val appended = VentoyPersistenceJson.upsertLink(raw, "/kali.iso", "/persistence/k3.dat", true)
        val linksAfter = VentoyPersistenceJson.extractLinks(appended)
        assertEquals(3, linksAfter.size)
        assertEquals(3, linksAfter[0].autosel)
        assertTrue(appended.contains("\"timeout\": 10"))

        val droppedOne = VentoyPersistenceJson.removeLink(appended, "/kali.iso", "/persistence/k3.dat")
        assertEquals(2, VentoyPersistenceJson.extractLinks(droppedOne).size)
    }

    @Test(expected = IOException::class)
    fun json_rejectsInvalidSyntax() {
        VentoyPersistenceJson.parseRootObject("{ invalid json")
    }

    @Test
    fun compactSparseImage_skipsZeroPagesAndReadsAccurately() {
        val logicalSize = 8L * 1024L * 1024L // 8 MiB
        val cache = tempFolder.newFolder("sparse-cache")
        val backingFile = CompactSparseImage(logicalSize, cache).use { img ->
            // Write 512 bytes of zeros (should not allocate any page)
            img.writeSectors(0L, 1, ByteArray(512))
            assertEquals(0, img.allocatedPageCount)

            // Write 1 sector at offset 1024 (partial page 0, like ext4 superblock)
            val sb = ByteArray(512) { i -> ((i * 7 + 1) and 0xFF).toByte() }
            img.writeSectors(2L, 1, sb)
            assertEquals(1, img.allocatedPageCount)

            // Write 1 full 4 KB page at LBA 1001 (unaligned across 2 pages)
            val block = ByteArray(4096) { i -> ((i * 13 + 5) and 0xFF).toByte() }
            img.writeSectors(1001L, 8, block)
            assertEquals(3, img.allocatedPageCount) // LBA 1001 is not 4 KB aligned -> spans 2 pages

            // Backing file is tiny compared to 8 MiB logical size
            assertTrue("Expected compact backing file, got ${img.backingFileBytes}", img.backingFileBytes <= 32_768L)

            // Verify reads
            val readSb = ByteArray(512)
            img.readSectors(2L, 1, readSb)
            assertArrayEquals(sb, readSb)

            val readBlock = ByteArray(4096)
            img.readSectors(1001L, 8, readBlock)
            assertArrayEquals(block, readBlock)

            // Unwritten middle sector is all zeros
            val readZero = ByteArray(512) { 0x5A.toByte() }
            img.readSectors(500L, 1, readZero)
            assertArrayEquals(ByteArray(512), readZero)

            // Sequential reader emits exact logical size
            val reader = img.openSequentialReader()
            val buf = ByteArray(256 * 1024)
            var total = 0L
            while (true) {
                val n = reader(buf, buf.size)
                if (n <= 0) break
                total += n.toLong()
            }
            assertEquals(logicalSize, total)

            // Overwriting page 0 back to zero releases it from map
            img.writeSectors(2L, 1, ByteArray(512))
            assertEquals(2, img.allocatedPageCount)

            img.tempFile
        }
        assertFalse("Temp backing file should be deleted on close", backingFile.exists())
    }

    @Test
    fun helpers_sanitizeAndValidateFat32Limit() {
        assertEquals("ubuntu.dat", VentoyPersistenceEngine.sanitizeDatFileName("ubuntu"))
        assertEquals("ubuntu.dat", VentoyPersistenceEngine.sanitizeDatFileName("../dir/ubuntu.dat"))
        assertEquals("a_b_c.dat", VentoyPersistenceEngine.sanitizeDatFileName("a:b*c"))
        assertEquals("persistence.dat", VentoyPersistenceEngine.sanitizeDatFileName("..."))
        assertEquals("kali-linux.dat", VentoyPersistenceEngine.suggestDatFileName("/iso/kali-linux.iso", VentoyPersistencePreset.DEBIAN_KALI))
        assertEquals("debian.dat", VentoyPersistenceEngine.suggestDatFileName(null, VentoyPersistencePreset.DEBIAN_KALI))

        val fat32 = UsbPartitionInfo(1, 2048L, 10_000_000L, UsbFsType.FAT_EXFAT, "FAT32")
        val exfat = UsbPartitionInfo(1, 2048L, 10_000_000L, UsbFsType.FAT_EXFAT, "exFAT")
        val fourGbReq = VentoyPersistenceRequest(
            fileName = "big.dat",
            sizeBytes = 4L * 1024L * 1024L * 1024L, // 4 GiB exactly (1 byte over FAT32 limit)
            volumeLabel = "writable",
            createPersistenceConf = false,
            imagePath = null
        )
        assertNotNull(VentoyPersistenceEngine.validateRequest(fourGbReq, fat32))
        assertNull(VentoyPersistenceEngine.validateRequest(fourGbReq, exfat))

        val safeFatReq = fourGbReq.copy(sizeBytes = 4095L * 1024L * 1024L)
        assertNull(VentoyPersistenceEngine.validateRequest(safeFatReq, fat32))

        val badLabel = safeFatReq.copy(volumeLabel = "this-label-is-way-too-long")
        assertNotNull(VentoyPersistenceEngine.validateRequest(badLabel, exfat))
    }

    @Test
    fun roundTrip_createScanRelinkUnlinkDelete_onExfatMockUsb() = runTest {
        if (System.getenv("RUFUS_REQUIRE_NATIVE") == "true") {
            assertTrue("Native library required in CI: ${NativeBridge.loadError}", NativeBridge.isLoaded)
        } else {
            assumeTrue("Native library not loaded", NativeBridge.isLoaded)
        }

        val log: (String) -> Unit = { msg -> println("[persist-test] $msg") }
        val usbFile = tempFolder.newFile("ventoy-persist-usb.img")
        val cacheDir = tempFolder.newFolder("persist-cache")
        val usbBlocks = 64L * 1024L * 1024L / 512L // 64 MiB

        FileMockBlockDevice(usbFile, blockCount = usbBlocks).use { dev ->
            DiskFormatter.execute(
                dev,
                FormatRequest(scheme = PartitionScheme.MBR, filesystem = TargetFilesystem.EXFAT, volumeLabel = "Ventoy")
            )
            val part = PartitionScanner.scan(dev).single()

            // Seed dummy ISOs and existing ventoy.json with control section
            UsbFileManager.importFile(dev, part, "/debian-12.iso", bytesSource("debian-12.iso", ByteArray(4096)), log)
            UsbFileManager.createDirectory(dev, part, "/linux", log)
            UsbFileManager.importFile(dev, part, "/linux/ubuntu.iso", bytesSource("ubuntu.iso", ByteArray(4096)), log)
            val initialJson = """{ "control": [ { "VTOY_WIN11_BYPASS_CHECK": "1" } ] }"""
            VentoyPersistenceEngine.writeVentoyJson(dev, part, initialJson, log)

            // Create 16 MiB Debian persistence .dat with persistence.conf
            val datSize = 16L * 1024L * 1024L
            val createdPath = VentoyPersistenceEngine.createPersistence(
                device = dev,
                partition = part,
                request = VentoyPersistenceRequest(
                    fileName = "debian-12.dat",
                    sizeBytes = datSize,
                    volumeLabel = "persistence",
                    createPersistenceConf = true,
                    imagePath = "/debian-12.iso",
                    overwriteExisting = false,
                    autoSelect = true
                ),
                cacheDir = cacheDir,
                logger = log
            )
            assertEquals("/persistence/debian-12.dat", createdPath)

            // Scan & verify discovered ISOs, .dat file, and link
            val scan = VentoyPersistenceEngine.scan(dev, part, log)
            assertTrue(scan.isoPaths.any { it.equals("/debian-12.iso", ignoreCase = true) })
            assertTrue(scan.isoPaths.any { it.equals("/linux/ubuntu.iso", ignoreCase = true) })
            assertEquals(1, scan.datFiles.size)
            assertEquals(datSize, scan.datFiles[0].sizeBytes)
            assertEquals(1, scan.links.size)
            assertEquals("/debian-12.iso", scan.links[0].imagePath)
            assertEquals("/persistence/debian-12.dat", scan.links[0].backendPath)
            assertEquals(1, scan.links[0].autosel)

            // Verify existing control entry was preserved
            val jsonAfter = VentoyPersistenceEngine.readVentoyJson(dev, part, log)
            assertNotNull(jsonAfter)
            assertTrue(jsonAfter!!.contains("VTOY_WIN11_BYPASS_CHECK"))

            // Export the .dat and verify ext4 superblock magic, label, and /persistence.conf
            val exportedDat = tempFolder.newFile("exported-debian.dat")
            FileOutputStream(exportedDat).use { fos ->
                UsbFileManager.exportFile(dev, part, createdPath, fos, log)
            }
            assertEquals(datSize, exportedDat.length())

            RandomAccessFile(exportedDat, "r").use { raf ->
                val sb = ByteArray(1024)
                raf.seek(1024L)
                raf.readFully(sb)
                val magic = (sb[56].toInt() and 0xFF) or ((sb[57].toInt() and 0xFF) shl 8)
                assertEquals("ext4 superblock magic mismatch", 0xEF53, magic)
                val labelBytes = sb.copyOfRange(120, 136)
                val label = String(labelBytes, Charsets.UTF_8).trimEnd('\u0000')
                assertEquals("persistence", label)
            }

            FileMockBlockDevice(exportedDat, blockCount = datSize / 512L).use { datDev ->
                val ext4Part = UsbPartitionInfo(1, 0L, datSize / 512L, UsbFsType.EXT4, "ext4")
                val confOut = ByteArrayOutputStream()
                UsbFileManager.exportFile(datDev, ext4Part, "/persistence.conf", confOut, log)
                assertEquals("/ union\n", confOut.toString(Charsets.UTF_8.name()))
            }

            // Duplicate create without overwrite must fail
            var dupFailed = false
            try {
                VentoyPersistenceEngine.createPersistence(
                    device = dev,
                    partition = part,
                    request = VentoyPersistenceRequest(
                        fileName = "debian-12.dat",
                        sizeBytes = datSize,
                        volumeLabel = "persistence",
                        createPersistenceConf = false,
                        imagePath = null,
                        overwriteExisting = false
                    ),
                    cacheDir = cacheDir,
                    logger = log
                )
            } catch (_: IOException) {
                dupFailed = true
            }
            assertTrue("Expected duplicate .dat creation to fail", dupFailed)

            // Relink to /linux/ubuntu.iso
            VentoyPersistenceEngine.relinkDat(dev, part, createdPath, "/debian-12.iso", "/linux/ubuntu.iso", false, log)
            val afterRelink = VentoyPersistenceEngine.scan(dev, part, log)
            assertEquals(1, afterRelink.links.size)
            assertEquals("/linux/ubuntu.iso", afterRelink.links[0].imagePath)

            // Delete removes both the .dat and the link in ventoy.json
            VentoyPersistenceEngine.deleteDatFile(dev, part, createdPath, log)
            val afterDelete = VentoyPersistenceEngine.scan(dev, part, log)
            assertTrue(afterDelete.datFiles.isEmpty())
            assertTrue(afterDelete.links.isEmpty())
            assertTrue(VentoyPersistenceEngine.readVentoyJson(dev, part, log)!!.contains("VTOY_WIN11_BYPASS_CHECK"))
        }
    }
}
