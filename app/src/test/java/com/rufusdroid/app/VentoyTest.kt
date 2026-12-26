package com.rufusdroid.app

import com.rufusdroid.app.engine.FileVentoyAssetProvider
import com.rufusdroid.app.engine.NativeBridge
import com.rufusdroid.app.engine.PartitionScheme
import com.rufusdroid.app.engine.TargetFilesystem
import com.rufusdroid.app.engine.VentoyAssetMeta
import com.rufusdroid.app.engine.VentoyConfig
import com.rufusdroid.app.engine.VentoyDetector
import com.rufusdroid.app.engine.VentoyInstaller
import com.rufusdroid.app.engine.VentoyOperation
import com.rufusdroid.app.engine.VentoyRequest
import com.rufusdroid.app.usb.FileMockBlockDevice
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class VentoyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // 200 MiB = 409,600 sectors (intentionally different from 256 MiB CI reference)
    private val testBlockCount = 200L * 1024L * 1024L / 512L

    private fun assetsDir(): File = File("src/main/assets/ventoy")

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
    fun ventoyConfig_generatesExpectedJson() {
        val json = VentoyConfig(
            win11BypassCheck = true,
            win11BypassNro = true,
            menuTimeoutSeconds = 10,
            displayMode = "CLI",
            treeViewMode = true,
            sortCaseSensitive = true
        ).toJson()

        assertTrue(json.contains("\"VTOY_WIN11_BYPASS_CHECK\": \"1\""))
        assertTrue(json.contains("\"VTOY_WIN11_BYPASS_NRO\": \"1\""))
        assertTrue(json.contains("\"VTOY_MENU_TIMEOUT\": \"10\""))
        assertTrue(json.contains("\"VTOY_DISPLAY_MODE\": \"CLI\""))
        assertTrue(json.contains("\"VTOY_TREE_VIEW_MENU_STYLE\": \"1\""))
        assertTrue(json.contains("\"VTOY_SORT_CASE_SENSITIVE\": \"1\""))
    }

    @Test
    fun ventoyAssetMeta_parsesUnsigned64BitAttrs() {
        val props = listOf(
            "version=1.1.05",
            "part2_sectors=65536",
            "core_sectors=1024",
            "gpt_part2_attrs=13835058055282163712",
            "nosb_supported=true"
        ).joinToString("\n")
        val meta = VentoyAssetMeta.parse(ByteArrayInputStream(props.toByteArray()))
        assertEquals("1.1.05", meta.version)
        assertEquals(65536L, meta.part2Sectors)
        assertEquals(0xC000000000000000UL.toLong(), meta.gptPart2Attrs)
        assertTrue(meta.nosbSupported)
    }

    @Test
    fun ventoy_installMbrExfatSb_detectsCorrectly() = runTest {
        val dir = assetsDir()
        assumeTrue("Ventoy assets not present", File(dir, "meta.properties").exists())
        val provider = FileVentoyAssetProvider(dir)
        val meta = provider.loadMeta()!!

        val file = prepareImageFile("ventoy-mbr-sb.img")
        FileMockBlockDevice(file, testBlockCount).use { dev ->
            VentoyInstaller.install(
                dev,
                provider,
                VentoyRequest(
                    operation = VentoyOperation.INSTALL,
                    scheme = PartitionScheme.MBR,
                    filesystem = TargetFilesystem.EXFAT,
                    secureBoot = true,
                    align4k = true
                )
            )
            val info = VentoyDetector.detect(dev, meta)
            assertNotNull("Expected Ventoy to be detected", info)
            assertEquals(meta.version, info!!.version)
            assertEquals(PartitionScheme.MBR, info.scheme)
            assertEquals(true, info.secureBoot)
            assertEquals("exFAT", info.part1Fs)
        }
    }

    @Test
    fun ventoy_installGptExfatSb_detectsCorrectly() = runTest {
        val dir = assetsDir()
        assumeTrue("Ventoy assets not present", File(dir, "meta.properties").exists())
        val provider = FileVentoyAssetProvider(dir)
        val meta = provider.loadMeta()!!

        val file = prepareImageFile("ventoy-gpt-sb.img")
        FileMockBlockDevice(file, testBlockCount).use { dev ->
            VentoyInstaller.install(
                dev,
                provider,
                VentoyRequest(
                    operation = VentoyOperation.INSTALL,
                    scheme = PartitionScheme.GPT,
                    filesystem = TargetFilesystem.EXFAT,
                    secureBoot = true,
                    align4k = true
                )
            )
            val info = VentoyDetector.detect(dev, meta)
            assertNotNull("Expected GPT Ventoy to be detected", info)
            assertEquals(meta.version, info!!.version)
            assertEquals(PartitionScheme.GPT, info.scheme)
            assertEquals(true, info.secureBoot)
            assertEquals("exFAT", info.part1Fs)
        }
    }

    @Test
    fun ventoy_installMbrFat32NoSb_detectsCorrectly() = runTest {
        val dir = assetsDir()
        assumeTrue("Ventoy assets not present", File(dir, "meta.properties").exists())
        val provider = FileVentoyAssetProvider(dir)
        val meta = provider.loadMeta()!!
        assumeTrue("non-SB variant not supported", meta.nosbSupported)

        val file = prepareImageFile("ventoy-mbr-nosb.img")
        FileMockBlockDevice(file, testBlockCount).use { dev ->
            VentoyInstaller.install(
                dev,
                provider,
                VentoyRequest(
                    operation = VentoyOperation.INSTALL,
                    scheme = PartitionScheme.MBR,
                    filesystem = TargetFilesystem.FAT32,
                    secureBoot = false,
                    align4k = true
                )
            )
            val info = VentoyDetector.detect(dev, meta)
            assertNotNull(info)
            assertEquals(meta.version, info!!.version)
            assertEquals(PartitionScheme.MBR, info.scheme)
            assertEquals(false, info.secureBoot)
            assertEquals("FAT32", info.part1Fs)
        }
    }

    @Test
    fun ventoy_updatePreservesPartition1DataAndCleanRemovesSignatures() = runTest {
        val dir = assetsDir()
        assumeTrue("Ventoy assets not present", File(dir, "meta.properties").exists())
        val provider = FileVentoyAssetProvider(dir)
        val meta = provider.loadMeta()!!

        val file = tempFolder.newFile("ventoy-update.img")
        FileMockBlockDevice(file, testBlockCount).use { dev ->
            VentoyInstaller.install(
                dev,
                provider,
                VentoyRequest(scheme = PartitionScheme.MBR, filesystem = TargetFilesystem.EXFAT, secureBoot = true)
            )

            val sentinelLba = 100_000L
            val sentinel = ByteArray(512) { (it * 7 + 3).toByte() }
            dev.writeSectors(sentinelLba, 1, sentinel, 0)

            val targetSb = !meta.nosbSupported
            VentoyInstaller.update(dev, provider, secureBoot = targetSb)

            val readBack = ByteArray(512)
            dev.readSectors(sentinelLba, 1, readBack, 0)
            assertArrayEquals("Partition 1 data must survive Ventoy update!", sentinel, readBack)

            val info = VentoyDetector.detect(dev, meta)
            assertNotNull(info)
            if (meta.nosbSupported) {
                assertEquals(false, info!!.secureBoot)
            }

            VentoyInstaller.clean(dev)
            assertNull("Ventoy should no longer be detected after clean", VentoyDetector.detect(dev, meta))
        }
    }

    @Test
    fun ventoy_installMbrNtfsSb_detectsCorrectly() = runTest {
        val dir = assetsDir()
        assumeTrue("Ventoy assets not present", File(dir, "meta.properties").exists())
        if (System.getenv("RUFUS_REQUIRE_NATIVE") == "true") {
            assertTrue("Native library required in CI: ${NativeBridge.loadError}", NativeBridge.isLoaded)
        } else {
            assumeTrue("Native library not loaded", NativeBridge.isLoaded)
        }
        val provider = FileVentoyAssetProvider(dir)
        val meta = provider.loadMeta()!!

        val file = prepareImageFile("ventoy-mbr-ntfs-sb.img")
        FileMockBlockDevice(file, testBlockCount).use { dev ->
            VentoyInstaller.install(
                dev,
                provider,
                VentoyRequest(
                    operation = VentoyOperation.INSTALL,
                    scheme = PartitionScheme.MBR,
                    filesystem = TargetFilesystem.NTFS,
                    secureBoot = true,
                    align4k = true
                )
            )
            val info = VentoyDetector.detect(dev, meta)
            assertNotNull("Expected Ventoy NTFS to be detected", info)
            assertEquals(meta.version, info!!.version)
            assertEquals(PartitionScheme.MBR, info.scheme)
            assertEquals(true, info.secureBoot)
            assertEquals("NTFS", info.part1Fs)
        }
    }
}
