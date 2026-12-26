package com.rufusdroid.app

import com.rufusdroid.app.usb.ScsiProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ScsiProtocolTest {

    @Test
    fun buildCbw_encodesLittleEndianHeaderAndCdb() {
        val cdb = ScsiProtocol.cdbReadCapacity10()
        val cbw = ScsiProtocol.buildCbw(
            tag = 42,
            transferLength = 8,
            directionFlag = ScsiProtocol.FLAG_DATA_IN,
            cdb = cdb,
            lun = 0
        )

        assertEquals(31, cbw.size)
        val buf = ByteBuffer.wrap(cbw).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x43425355, buf.int)
        assertEquals(42, buf.int)
        assertEquals(8, buf.int)
        assertEquals(0x80.toByte(), buf.get())
        assertEquals(0x00.toByte(), buf.get())
        assertEquals(10.toByte(), buf.get())
        assertEquals(0x25.toByte(), cbw[15])
    }

    @Test
    fun parseCsw_validAndErrorCases() {
        val valid = ByteArray(13)
        ByteBuffer.wrap(valid).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0x53425355)
            putInt(99)
            putInt(0)
            put(0x00)
        }
        val csw = ScsiProtocol.parseCsw(valid, expectedTag = 99)
        assertEquals(99, csw.tag)
        assertEquals(0, csw.dataResidue)
        assertEquals(ScsiProtocol.CSW_STATUS_PASSED, csw.status)

        assertThrows(IOException::class.java) {
            ScsiProtocol.parseCsw(valid, expectedTag = 100)
        }

        val badSig = valid.copyOf()
        badSig[0] = 0x00
        assertThrows(IOException::class.java) {
            ScsiProtocol.parseCsw(badSig, expectedTag = 99)
        }
    }

    @Test
    fun parseReadCapacity10_handlesUnsigned32BitLba() {
        // 0x80000000 exceeds signed Int.MAX_VALUE (~1 TB at 512B/sector).
        val raw = ByteArray(8)
        ByteBuffer.wrap(raw).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0x80000000.toInt())
            putInt(512)
        }
        val cap = ScsiProtocol.parseReadCapacity10(raw)
        assertEquals(0x80000000L, cap.lastLba)
        assertEquals(0x80000001L, cap.blockCount)
        assertEquals(512, cap.blockSize)
    }

    @Test
    fun parseInquiry_extractsTrimmedVendorAndProduct() {
        val raw = ByteArray(36)
        "SanDisk ".toByteArray(Charsets.US_ASCII).copyInto(raw, 8)
        "Ultra Fit       ".toByteArray(Charsets.US_ASCII).copyInto(raw, 16)
        val inq = ScsiProtocol.parseInquiry(raw)
        assertEquals("SanDisk", inq.vendor)
        assertEquals("Ultra Fit", inq.product)
    }
}
