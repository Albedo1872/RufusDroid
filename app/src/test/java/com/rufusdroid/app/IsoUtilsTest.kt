package com.rufusdroid.app

import com.rufusdroid.app.engine.ChecksumCalculator
import com.rufusdroid.app.engine.FileImageSource
import com.rufusdroid.app.engine.IsoMetadataReader
import com.rufusdroid.app.usb.ScsiProtocol
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IsoUtilsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun isoMetadataReader_readsVolumeLabelAndFlags() {
        val iso = ByteArray(18 * 2048)
        // Hybrid MBR signature
        iso[510] = 0x55
        iso[511] = 0xAA.toByte()
        // ISO9660 PVD at sector 16 (0x8000)
        val pvd = 16 * 2048
        iso[pvd] = 0x01
        "CD001".toByteArray(Charsets.US_ASCII).copyInto(iso, pvd + 1)
        "COS_202611".padEnd(32, ' ').toByteArray(Charsets.US_ASCII).copyInto(iso, pvd + 40)

        val file = tempFolder.newFile("hybrid.iso").apply { writeBytes(iso) }
        val meta = FileImageSource(file).use { IsoMetadataReader.read(it) }
        assertTrue(meta.isIso9660)
        assertTrue(meta.isHybridMbr)
        assertFalse(meta.hasUdf)
        assertEquals("COS_202611", meta.volumeLabel)
    }

    @Test
    fun checksumCalculator_matchesKnownHashes() = runTest {
        val file = tempFolder.newFile("hello.bin").apply { writeBytes("hello".toByteArray(Charsets.US_ASCII)) }
        val res = FileImageSource(file).use { ChecksumCalculator.compute(it) {} }
        assertEquals("5d41402abc4b2a76b9719d911017c592", res.md5)
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", res.sha256)
    }

    @Test
    fun startStopUnit_encodesEjectBits() {
        val cdb = ScsiProtocol.cdbStartStopUnit(start = false, loadEject = true)
        assertEquals(6, cdb.size)
        assertEquals(0x1B.toByte(), cdb[0])
        assertEquals(0x02.toByte(), cdb[4])
    }
}
