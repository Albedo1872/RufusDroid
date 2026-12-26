package com.rufusdroid.app

import com.rufusdroid.app.engine.DiskFormatter
import com.rufusdroid.app.engine.FormatRequest
import com.rufusdroid.app.engine.ImageSource
import com.rufusdroid.app.engine.NativeBridge
import com.rufusdroid.app.engine.PartitionScanner
import com.rufusdroid.app.engine.PartitionScheme
import com.rufusdroid.app.engine.TargetFilesystem
import com.rufusdroid.app.engine.UsbFileManager
import com.rufusdroid.app.usb.FileMockBlockDevice
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.File

private class ByteArrayImageSource(
    override val displayName: String,
    private val data: ByteArray
) : ImageSource {
    override val sizeBytes: Long = data.size.toLong()
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (position >= sizeBytes) return -1
        val n = minOf(length, data.size - position.toInt())
        data.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
        return n
    }
    override fun close() {}
}

class FsManagerTest {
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

    private fun requireNative() {
        if (System.getenv("RUFUS_REQUIRE_NATIVE") == "true") {
            assertTrue("Native library required in CI: ${NativeBridge.loadError}", NativeBridge.isLoaded)
        } else {
            assumeTrue("Native library not loaded", NativeBridge.isLoaded)
        }
    }

    private suspend fun verifyRoundTrip(imgName: String, scheme: PartitionScheme, fs: TargetFilesystem, label: String) {
        val log: (String) -> Unit = { msg -> println("[$imgName] $msg") }
        val file = prepareImageFile(imgName)
        FileMockBlockDevice(file, blockCount = testBlockCount).use { dev ->
            DiskFormatter.execute(
                dev,
                FormatRequest(scheme = scheme, filesystem = fs, volumeLabel = label)
            )
            val parts = PartitionScanner.scan(dev)
            assertEquals("Expected 1 partition in $imgName", 1, parts.size)
            val part = parts[0]
            assertTrue("Partition should be supported: $part", part.isSupported)

            // 1. mkdir /docs and /docs/nested
            UsbFileManager.createDirectory(dev, part, "/docs")
            UsbFileManager.createDirectory(dev, part, "/docs/nested")

            // 2. import two files (one kept, one inside nested dir to test recursive delete)
            val payload = ByteArray(180_000) { i -> ((i * 31 + 7) and 0xFF).toByte() }
            UsbFileManager.importFile(dev, part, "/docs/sample.bin", ByteArrayImageSource("sample.bin", payload))
            val tempData = "hapus saya".toByteArray(Charsets.UTF_8)
            UsbFileManager.importFile(dev, part, "/docs/nested/tmp.txt", ByteArrayImageSource("tmp.txt", tempData))

            // 3. list /docs & export /docs/sample.bin
            val list = UsbFileManager.listDirectory(dev, part, "/docs")
            assertTrue(list.totalBytes > 0L)
            assertTrue(list.freeBytes > 0L)
            assertTrue(list.entries.any { it.name.equals("nested", ignoreCase = true) && it.isDirectory })
            assertTrue(list.entries.any { it.name.equals("sample.bin", ignoreCase = true) && it.sizeBytes == payload.size.toLong() })

            val out = ByteArrayOutputStream()
            UsbFileManager.exportFile(dev, part, "/docs/sample.bin", out)
            assertArrayEquals("Exported payload mismatch in $imgName", payload, out.toByteArray())

            // 4. rename file /docs/sample.bin -> /docs/renamed.bin and verify payload
            UsbFileManager.renamePath(dev, part, "/docs/sample.bin", "/docs/renamed.bin", log)
            val afterFileRename = UsbFileManager.listDirectory(dev, part, "/docs")
            assertFalse(afterFileRename.entries.any { it.name.equals("sample.bin", ignoreCase = true) })
            assertTrue(afterFileRename.entries.any { it.name.equals("renamed.bin", ignoreCase = true) })
            val outRenamed = ByteArrayOutputStream()
            UsbFileManager.exportFile(dev, part, "/docs/renamed.bin", outRenamed)
            assertArrayEquals("Renamed payload mismatch in $imgName", payload, outRenamed.toByteArray())

            // 5. rename non-empty dir /docs/nested -> /docs/nested_renamed and verify child still exists
            UsbFileManager.renamePath(dev, part, "/docs/nested", "/docs/nested_renamed", log)
            val renamedDirList = UsbFileManager.listDirectory(dev, part, "/docs/nested_renamed")
            assertTrue(renamedDirList.entries.any { it.name.equals("tmp.txt", ignoreCase = true) })

            // 6. renaming onto an existing target must fail
            var dupFailed = false
            try {
                UsbFileManager.renamePath(dev, part, "/docs/renamed.bin", "/docs/nested_renamed")
            } catch (_: IOException) {
                dupFailed = true
            }
            assertTrue("Expected duplicate rename error in $imgName", dupFailed)

            // 7. recursive delete /docs/nested_renamed
            UsbFileManager.deletePath(dev, part, "/docs/nested_renamed")
            val after = UsbFileManager.listDirectory(dev, part, "/docs")
            assertFalse(after.entries.any { it.name.equals("nested_renamed", ignoreCase = true) })
            assertTrue(after.entries.any { it.name.equals("renamed.bin", ignoreCase = true) })

            // 8. cross-folder move file: /docs/renamed.bin -> /archive/moved.bin
            UsbFileManager.createDirectory(dev, part, "/archive", log)
            UsbFileManager.renamePath(dev, part, "/docs/renamed.bin", "/archive/moved.bin", log)
            assertFalse(UsbFileManager.listDirectory(dev, part, "/docs").entries.any { it.name.equals("renamed.bin", ignoreCase = true) })
            assertTrue(UsbFileManager.listDirectory(dev, part, "/archive").entries.any { it.name.equals("moved.bin", ignoreCase = true) })

            // 9. cross-folder move non-empty dir: /docs/sub -> /archive/sub
            UsbFileManager.createDirectory(dev, part, "/docs/sub", log)
            UsbFileManager.importFile(dev, part, "/docs/sub/note.txt", ByteArrayImageSource("note.txt", "halo".toByteArray()))
            UsbFileManager.renamePath(dev, part, "/docs/sub", "/archive/sub", log)
            assertTrue(UsbFileManager.listDirectory(dev, part, "/archive/sub").entries.any { it.name.equals("note.txt", ignoreCase = true) })

            // 10. moving a directory into itself must fail
            var selfMoveFailed = false
            try {
                UsbFileManager.renamePath(dev, part, "/archive/sub", "/archive/sub/inside")
            } catch (_: IOException) {
                selfMoveFailed = true
            }
            assertTrue("Expected self-move error in $imgName", selfMoveFailed)

            // 11. internal USB -> USB file copy & byte-for-byte verify
            UsbFileManager.copyFile(dev, part, "/archive/moved.bin", "/docs/copied.bin", log)
            val copiedOut = ByteArrayOutputStream()
            UsbFileManager.exportFile(dev, part, "/docs/copied.bin", copiedOut)
            assertArrayEquals("Copied payload mismatch in $imgName", payload, copiedOut.toByteArray())
            // Source file must remain intact
            val srcStillThere = ByteArrayOutputStream()
            UsbFileManager.exportFile(dev, part, "/archive/moved.bin", srcStillThere)
            assertArrayEquals("Source payload mismatch after copy in $imgName", payload, srcStillThere.toByteArray())

            // 12. copying onto existing destination or from directory must fail
            var copyDupFailed = false
            try {
                UsbFileManager.copyFile(dev, part, "/archive/moved.bin", "/docs/copied.bin")
            } catch (_: IOException) {
                copyDupFailed = true
            }
            assertTrue("Expected duplicate copy error in $imgName", copyDupFailed)

            var copyDirFailed = false
            try {
                UsbFileManager.copyFile(dev, part, "/archive/sub", "/docs/sub_copy")
            } catch (_: IOException) {
                copyDirFailed = true
            }
            assertTrue("Expected directory copy error in $imgName", copyDirFailed)

            // 13. direct /ventoy/ventoy.json save round-trip
            val ventoyJson = "{\"control\":[{\"VTOY_DEFAULT_MENU_MODE\":\"0\"}]}\n".toByteArray(Charsets.UTF_8)
            UsbFileManager.createDirectory(dev, part, "/ventoy")
            UsbFileManager.importFile(dev, part, "/ventoy/ventoy.json", ByteArrayImageSource("ventoy.json", ventoyJson))
            val jsonOut = ByteArrayOutputStream()
            UsbFileManager.exportFile(dev, part, "/ventoy/ventoy.json", jsonOut)
            assertArrayEquals("ventoy.json mismatch in $imgName", ventoyJson, jsonOut.toByteArray())
        }
    }

    @Test
    fun pathHelpers_uniqueNameAndSubPath() {
        assertEquals("a.iso", UsbFileManager.resolveUniqueName("a.iso", false, emptyList()))
        assertEquals("a (1).iso", UsbFileManager.resolveUniqueName("a.iso", false, listOf("A.ISO")))
        assertEquals("a (2).iso", UsbFileManager.resolveUniqueName("a.iso", false, listOf("a.iso", "a (1).iso")))
        assertEquals("my.dir (1)", UsbFileManager.resolveUniqueName("my.dir", true, listOf("MY.DIR")))
        assertEquals("README (1)", UsbFileManager.resolveUniqueName("README", false, listOf("readme")))

        assertTrue(UsbFileManager.isSameOrSubPath("/docs", "/docs"))
        assertTrue(UsbFileManager.isSameOrSubPath("/docs", "/docs/sub/a"))
        assertTrue(UsbFileManager.isSameOrSubPath("/", "/anything"))
        assertFalse(UsbFileManager.isSameOrSubPath("/docs", "/docs2"))
        assertFalse(UsbFileManager.isSameOrSubPath("/docs/sub", "/docs"))
    }

    @Test
    fun roundTrip_ntfs() = runTest {
        requireNative()
        verifyRoundTrip("fs-ntfs.img", PartitionScheme.GPT, TargetFilesystem.NTFS, "FS_NTFS")
    }

    @Test
    fun roundTrip_ext4() = runTest {
        requireNative()
        verifyRoundTrip("fs-ext4.img", PartitionScheme.GPT, TargetFilesystem.EXT4, "FS_EXT4")
    }

    @Test
    fun roundTrip_fat32() = runTest {
        requireNative()
        verifyRoundTrip("fs-fat32.img", PartitionScheme.MBR, TargetFilesystem.FAT32, "FS_FAT32")
    }

    @Test
    fun roundTrip_exfat() = runTest {
        requireNative()
        verifyRoundTrip("fs-exfat.img", PartitionScheme.MBR, TargetFilesystem.EXFAT, "FS_EXFAT")
    }
}
