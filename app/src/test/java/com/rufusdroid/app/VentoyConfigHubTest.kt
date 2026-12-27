package com.rufusdroid.app

import com.rufusdroid.app.engine.DiskFormatter
import com.rufusdroid.app.engine.FormatRequest
import com.rufusdroid.app.engine.ImageSource
import com.rufusdroid.app.engine.NativeBridge
import com.rufusdroid.app.engine.PartitionScanner
import com.rufusdroid.app.engine.PartitionScheme
import com.rufusdroid.app.engine.TargetFilesystem
import com.rufusdroid.app.engine.UsbFileManager
import com.rufusdroid.app.engine.VentoyConfigHubEngine
import com.rufusdroid.app.engine.VentoyConfigHubJson
import com.rufusdroid.app.engine.VentoyMenuAlias
import com.rufusdroid.app.engine.VentoyMenuTip
import com.rufusdroid.app.engine.VentoyPersistenceEngine
import com.rufusdroid.app.engine.VentoyPersistenceJson
import com.rufusdroid.app.engine.VentoyThemeArchive
import com.rufusdroid.app.engine.VentoyThemePreset
import com.rufusdroid.app.usb.FileMockBlockDevice
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class VentoyConfigHubTest {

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

    private fun buildZip(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun buildTarGz(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gz ->
            for ((name, data) in entries) {
                val hdr = ByteArray(512)
                val nameBytes = name.toByteArray(Charsets.UTF_8)
                nameBytes.copyInto(hdr, 0, 0, minOf(nameBytes.size, 100))
                "0000644\u0000".toByteArray(Charsets.US_ASCII).copyInto(hdr, 100)
                "0000000\u0000".toByteArray(Charsets.US_ASCII).copyInto(hdr, 108)
                "0000000\u0000".toByteArray(Charsets.US_ASCII).copyInto(hdr, 116)
                val sizeOct = String.format(Locale.US, "%011o\u0000", data.size)
                sizeOct.toByteArray(Charsets.US_ASCII).copyInto(hdr, 124)
                "00000000000\u0000".toByteArray(Charsets.US_ASCII).copyInto(hdr, 136)
                hdr.fill(' '.code.toByte(), 148, 156)
                hdr[156] = '0'.code.toByte()
                "ustar\u0000".toByteArray(Charsets.US_ASCII).copyInto(hdr, 257)
                "00".toByteArray(Charsets.US_ASCII).copyInto(hdr, 263)
                var sum = 0
                for (b in hdr) sum += (b.toInt() and 0xFF)
                String.format(Locale.US, "%06o\u0000 ", sum).toByteArray(Charsets.US_ASCII).copyInto(hdr, 148)
                gz.write(hdr)
                gz.write(data)
                val pad = (512 - (data.size % 512)) % 512
                if (pad > 0) gz.write(ByteArray(pad))
            }
            gz.write(ByteArray(1024))
        }
        return baos.toByteArray()
    }

    @Test
    fun json_parseAndApply_preservesPersistenceAndUnknownKeys() {
        val existing = """
            {
                "control": [
                    { "VTOY_WIN11_BYPASS_CHECK": "1" },
                    { "VTOY_CUSTOM_FLAG": "keep-me" }
                ],
                "control_uefi": [
                    { "VTOY_MENU_TIMEOUT": "3" }
                ],
                "theme": {
                    "serial_param": "--unit=0 --speed=115200"
                },
                "persistence": [
                    { "image": "/debian.iso", "backend": "/persistence/debian.dat", "autosel": 1 }
                ],
                "menu_tip": {
                    "left": "10%",
                    "top": "88%",
                    "color": "#00ff00",
                    "tips": [
                        { "image": "/debian.iso", "tip": "Old tip" }
                    ]
                }
            }
        """.trimIndent()

        val parsed = VentoyConfigHubJson.parseConfig(existing)
        assertTrue(parsed.control.win11BypassCheck)
        assertEquals(1, parsed.tips.size)
        assertEquals("Old tip", parsed.tips[0].tip)

        val updated = parsed.copy(
            control = parsed.control.copy(
                linuxRemount = true,
                menuTimeoutSeconds = 10,
                defaultSearchRoot = "/ISO",
                maxSearchLevel = "2",
                keyboardLayout = "DVORAK",
                treeViewMode = true
            ),
            theme = parsed.theme.copy(
                file = "/ventoy/themes/sektor-dark/theme.txt",
                gfxmode = "1366x768",
                fonts = listOf("/ventoy/themes/sektor-dark/font.pf2")
            ),
            aliases = listOf(VentoyMenuAlias("/ISO/ubuntu.iso", "Ubuntu 24.04")),
            tips = listOf(VentoyMenuTip("/debian.iso", "New tip")),
            blacklist = listOf("/old.iso"),
            autoMemdisk = listOf("/tools/tiny.img")
        )

        val out = VentoyConfigHubJson.applyConfig(existing, updated)
        assertTrue(out.contains("\"VTOY_CUSTOM_FLAG\": \"keep-me\""))
        assertTrue(out.contains("\"control_uefi\""))
        assertTrue(out.contains("\"serial_param\": \"--unit=0 --speed=115200\""))
        assertTrue(out.contains("\"color\": \"#00ff00\""))
        assertEquals(1, VentoyPersistenceJson.extractLinks(out).size)

        val reparsed = VentoyConfigHubJson.parseConfig(out)
        assertTrue(reparsed.control.linuxRemount)
        assertEquals(10, reparsed.control.menuTimeoutSeconds)
        assertEquals("/ISO", reparsed.control.defaultSearchRoot)
        assertEquals("2", reparsed.control.maxSearchLevel)
        assertEquals("DVORAK", reparsed.control.keyboardLayout)
        assertEquals("/ventoy/themes/sektor-dark/theme.txt", reparsed.theme.file)
        assertEquals("1366x768", reparsed.theme.gfxmode)
        assertEquals(listOf("/ventoy/themes/sektor-dark/font.pf2"), reparsed.theme.fonts)
        assertEquals("Ubuntu 24.04", reparsed.aliases.single().alias)
        assertEquals("New tip", reparsed.tips.single().tip)
        assertEquals(listOf("/old.iso"), reparsed.blacklist)
        assertEquals(listOf("/tools/tiny.img"), reparsed.autoMemdisk)
    }

    @Test(expected = IOException::class)
    fun json_validateRejectsBrokenJson() {
        VentoyConfigHubJson.validateAndFormat("{ not valid }")
    }

    @Test
    fun archive_extractsZipAndTarGz_blocksZipSlipAndMacOsJunk() {
        assertEquals("my-cool-theme", VentoyThemeArchive.sanitizeThemeSlug("My Cool Theme.tar.gz"))
        assertEquals("custom-theme", VentoyThemeArchive.sanitizeThemeSlug("...zip"))
        assertNull(VentoyThemeArchive.isSafeRelativePath("../evil.txt"))
        assertNull(VentoyThemeArchive.isSafeRelativePath("a/../../evil.txt"))
        assertNull(VentoyThemeArchive.isSafeRelativePath("__MACOSX/theme.txt"))
        assertNull(VentoyThemeArchive.isSafeRelativePath("mytheme/._theme.txt"))

        val zipBytes = buildZip(
            mapOf(
                "wrapper/mytheme/theme.txt" to "title-text: \"Hi\"\n".toByteArray(),
                "wrapper/mytheme/DejaVu.pf2" to byteArrayOf(1, 2, 3),
                "__MACOSX/._theme.txt" to byteArrayOf(9),
                "../escape.txt" to "nope".toByteArray()
            )
        )
        val zipOut = tempFolder.newFolder("zip-out")
        VentoyThemeArchive.extractToTempDir("cool.zip", ByteArrayInputStream(zipBytes), zipOut)
        assertFalse(File(zipOut.parentFile, "escape.txt").exists())
        val zipRoot = VentoyThemeArchive.locateThemeRoot(zipOut)
        assertNotNull(zipRoot)
        assertTrue(File(zipRoot, "theme.txt").exists())
        assertTrue(File(zipRoot, "DejaVu.pf2").exists())

        val tarGzBytes = buildTarGz(
            mapOf(
                "nord-theme/theme.txt" to "desktop-color: \"#2E3440\"\n".toByteArray(),
                "nord-theme/icons/ubuntu.png" to byteArrayOf(4, 5, 6)
            )
        )
        val tarOut = tempFolder.newFolder("tar-out")
        VentoyThemeArchive.extractToTempDir("nord.tar.gz", ByteArrayInputStream(tarGzBytes), tarOut)
        val tarRoot = VentoyThemeArchive.locateThemeRoot(tarOut)
        assertNotNull(tarRoot)
        assertTrue(File(tarRoot, "theme.txt").exists())
        assertTrue(File(tarRoot, "icons/ubuntu.png").exists())
    }

    @Test
    fun patchDesktopImage_replacesOrAppends() {
        val withImg = "title-text: \"A\"\ndesktop-image: \"old.png\"\ndesktop-color: \"#000\"\n"
        val replaced = VentoyConfigHubEngine.patchDesktopImage(withImg, "background.jpg")
        assertTrue(replaced.contains("desktop-image: \"background.jpg\""))
        assertFalse(replaced.contains("old.png"))

        val withoutImg = "title-text: \"A\"\n"
        val appended = VentoyConfigHubEngine.patchDesktopImage(withoutImg, "background.png")
        assertTrue(appended.contains("desktop-image: \"background.png\""))
    }

    @Test
    fun roundTrip_presetArchiveWallpaperAndDelete_onExfatMockUsb() = runTest {
        if (System.getenv("RUFUS_REQUIRE_NATIVE") == "true") {
            assertTrue("Native library required in CI: ${NativeBridge.loadError}", NativeBridge.isLoaded)
        } else {
            assumeTrue("Native library not loaded", NativeBridge.isLoaded)
        }

        val log: (String) -> Unit = { msg -> println("[hub-test] $msg") }
        val usbFile = tempFolder.newFile("ventoy-hub-usb.img")
        val cacheDir = tempFolder.newFolder("hub-cache")
        val usbBlocks = 32L * 1024L * 1024L / 512L

        FileMockBlockDevice(usbFile, blockCount = usbBlocks).use { dev ->
            DiskFormatter.execute(
                dev,
                FormatRequest(scheme = PartitionScheme.MBR, filesystem = TargetFilesystem.EXFAT, volumeLabel = "Ventoy")
            )
            val part = PartitionScanner.scan(dev).single()

            // Seed ISO and existing persistence link
            UsbFileManager.importFile(dev, part, "/ubuntu.iso", bytesSource("ubuntu.iso", ByteArray(2048)), log)
            val seedJson = """{ "persistence": [ { "image": "/ubuntu.iso", "backend": "/persistence/ubuntu.dat" } ] }"""
            VentoyPersistenceEngine.writeVentoyJson(dev, part, seedJson, log)

            // Install built-in preset theme
            val presetTheme = VentoyConfigHubEngine.installPresetTheme(dev, part, VentoyThemePreset.SEKTOR_DARK, activate = true, logger = log)
            assertEquals("/ventoy/themes/sektor-dark/theme.txt", presetTheme.themeTxtPath)

            // Set wallpaper on preset theme
            VentoyConfigHubEngine.setThemeWallpaper(
                dev, part, presetTheme.dirPath, presetTheme.themeTxtPath, "wall.png",
                bytesSource("wall.png", byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)), log
            )
            val txtOut = ByteArrayOutputStream()
            UsbFileManager.exportFile(dev, part, presetTheme.themeTxtPath, txtOut, log)
            assertTrue(txtOut.toString(Charsets.UTF_8.name()).contains("desktop-image: \"background.png\""))

            // Install custom ZIP theme with nested folder and .pf2 font
            val zipBytes = buildZip(
                mapOf(
                    "sleek-master/sleek/theme.txt" to "title-text: \"Sleek\"\n".toByteArray(),
                    "sleek-master/sleek/font16.pf2" to byteArrayOf(7, 8, 9, 10)
                )
            )
            val imported = VentoyConfigHubEngine.installThemeArchive(
                device = dev,
                partition = part,
                archiveName = "sleek-dark.zip",
                inputStream = ByteArrayInputStream(zipBytes),
                activate = true,
                cacheDir = cacheDir,
                logger = log
            )
            assertEquals("sleek-dark", imported.name)
            assertEquals(listOf("/ventoy/themes/sleek-dark/font16.pf2"), imported.fontPaths)

            // Scan confirms 2 themes, active is sleek-dark, persistence preserved
            val scan = VentoyConfigHubEngine.scan(dev, part, log)
            assertEquals(2, scan.installedThemes.size)
            assertEquals("/ventoy/themes/sleek-dark/theme.txt", scan.config.theme.file)
            assertEquals(listOf("/ventoy/themes/sleek-dark/font16.pf2"), scan.config.theme.fonts)
            assertEquals(1, VentoyPersistenceJson.extractLinks(scan.rawJson).size)

            // Delete active theme clears theme.file in ventoy.json
            VentoyConfigHubEngine.deleteTheme(dev, part, imported.dirPath, imported.themeTxtPath, log)
            val afterDel = VentoyConfigHubEngine.scan(dev, part, log)
            assertEquals(1, afterDel.installedThemes.size)
            assertEquals("", afterDel.config.theme.file)
            assertEquals(1, VentoyPersistenceJson.extractLinks(afterDel.rawJson).size)
        }
    }
}
