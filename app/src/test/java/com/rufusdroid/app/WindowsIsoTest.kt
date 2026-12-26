package com.rufusdroid.app

import com.rufusdroid.app.engine.FileUefiNtfsProvider
import com.rufusdroid.app.engine.ImageSource
import com.rufusdroid.app.engine.NativeBridge
import com.rufusdroid.app.engine.PartitionScheme
import com.rufusdroid.app.engine.WindowsIsoFlasher
import com.rufusdroid.app.engine.WindowsIsoRequest
import com.rufusdroid.app.engine.WindowsUnattendGenerator
import com.rufusdroid.app.usb.FileMockBlockDevice
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.xml.sax.InputSource
import java.io.File
import java.io.RandomAccessFile
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

private class LocalFileImageSource(private val file: File) : ImageSource {
    private val raf = RandomAccessFile(file, "r")
    override val displayName: String = file.name
    override val sizeBytes: Long = file.length()
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (position >= sizeBytes) return -1
        raf.seek(position)
        return raf.read(buffer, offset, length)
    }
    override fun close() = raf.close()
}

class WindowsIsoTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testBlockCount = 40L * 1024L * 1024L / 512L // 40 MiB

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
    fun unattend_allDisabled_returnsNull() {
        val xml = WindowsUnattendGenerator.generateOrNull(
            WindowsIsoRequest(
                bypassTpmRamSecureBoot = false,
                bypassOnlineAccount = false,
                disableBitLocker = false,
                disableDataCollection = false,
                localUsername = ""
            )
        )
        assertNull(xml)
    }

    @Test
    fun unattend_generatesValidEscapedXml() {
        val xml = WindowsUnattendGenerator.generateOrNull(
            WindowsIsoRequest(
                bypassTpmRamSecureBoot = true,
                bypassOnlineAccount = true,
                disableBitLocker = true,
                disableDataCollection = true,
                localUsername = "Awan&Co"
            )
        )
        assertNotNull(xml)
        val text = xml!!
        assertTrue(text.contains("BypassTPMCheck"))
        assertTrue(text.contains("BypassNRO"))
        assertTrue(text.contains("PreventDeviceEncryption"))
        assertTrue(text.contains("<ProtectYourPC>3</ProtectYourPC>"))
        assertTrue(text.contains("<Name>Awan&amp;Co</Name>"))

        // Verify strict XML parsing
        val dbf = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = dbf.newDocumentBuilder().parse(InputSource(StringReader(text)))
        assertEquals("unattend", doc.documentElement.localName)
    }

    @Test
    fun flashWindowsIso_udf_createsGptNtfsAndUefiNtfs() = runTest {
        val isoPath = System.getenv("RUFUS_TEST_WIN_ISO")
        assumeTrue("RUFUS_TEST_WIN_ISO not set", !isoPath.isNullOrBlank() && File(isoPath).isFile)
        val uefiDir = File("src/main/assets/uefi")
        assumeTrue("UEFI:NTFS assets not present", File(uefiDir, "meta.properties").isFile)
        if (System.getenv("RUFUS_REQUIRE_NATIVE") == "true") {
            assertTrue("Native library required in CI: ${NativeBridge.loadError}", NativeBridge.isLoaded)
        } else {
            assumeTrue("Native library not loaded", NativeBridge.isLoaded)
        }

        val outFile = prepareImageFile("win-gpt-ntfs.img")
        LocalFileImageSource(File(isoPath!!)).use { src ->
            FileMockBlockDevice(outFile, blockCount = testBlockCount).use { dev ->
                WindowsIsoFlasher.flash(
                    source = src,
                    device = dev,
                    assetProvider = FileUefiNtfsProvider(uefiDir),
                    request = WindowsIsoRequest(
                        scheme = PartitionScheme.GPT,
                        volumeLabel = "WIN11_TEST",
                        bypassTpmRamSecureBoot = true,
                        bypassOnlineAccount = true,
                        disableBitLocker = true,
                        localUsername = "Awan"
                    )
                )
            }
        }

        RandomAccessFile(outFile, "r").use { raf ->
            raf.seek(512L)
            val gpt = ByteArray(8).also { raf.readFully(it) }
            assertEquals("EFI PART", String(gpt, Charsets.US_ASCII))
            raf.seek(2048L * 512L)
            val boot = ByteArray(11).also { raf.readFully(it) }
            assertEquals("NTFS    ", String(boot, 3, 8, Charsets.US_ASCII))
        }
    }

    @Test
    fun flashWindowsIso_jolietFallback_createsMbrNtfsAndUefiNtfs() = runTest {
        val isoPath = System.getenv("RUFUS_TEST_WIN_JOLIET_ISO")
        assumeTrue("RUFUS_TEST_WIN_JOLIET_ISO not set", !isoPath.isNullOrBlank() && File(isoPath).isFile)
        val uefiDir = File("src/main/assets/uefi")
        assumeTrue("UEFI:NTFS assets not present", File(uefiDir, "meta.properties").isFile)
        assumeTrue("Native library not loaded", NativeBridge.isLoaded)

        val outFile = prepareImageFile("win-mbr-joliet.img")
        LocalFileImageSource(File(isoPath!!)).use { src ->
            FileMockBlockDevice(outFile, blockCount = testBlockCount).use { dev ->
                WindowsIsoFlasher.flash(
                    source = src,
                    device = dev,
                    assetProvider = FileUefiNtfsProvider(uefiDir),
                    request = WindowsIsoRequest(
                        scheme = PartitionScheme.MBR,
                        volumeLabel = "WIN_JOLIET",
                        bypassTpmRamSecureBoot = true,
                        bypassOnlineAccount = false,
                        disableBitLocker = false
                    )
                )
            }
        }
    }
}
