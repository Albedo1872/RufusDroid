package com.rufusdroid.app.engine

/**
 * Lightweight metadata inspector for ISO/IMG files using 64-bit random access.
 * Reads ISO9660 Primary Volume Descriptor (offset 0x8000), MBR hybrid flag, and UDF markers.
 */
data class IsoMetadata(
    val volumeLabel: String? = null,
    val isIso9660: Boolean = false,
    val isHybridMbr: Boolean = false,
    val hasUdf: Boolean = false
) {
    val isLikelyNonHybridUdf: Boolean
        get() = hasUdf && !isHybridMbr
}

object IsoMetadataReader {
    private const val ISO_SECTOR_SIZE = 2048L
    private const val PVD_OFFSET = 16L * ISO_SECTOR_SIZE // 0x8000

    fun read(source: ImageSource): IsoMetadata {
        var isHybridMbr = false
        if (source.sizeBytes >= 512L) {
            val mbr = ByteArray(512)
            if (readFully(source, 0L, mbr) == 512) {
                isHybridMbr = (mbr[510].toInt() and 0xFF) == 0x55 &&
                    (mbr[511].toInt() and 0xFF) == 0xAA
            }
        }

        var isIso9660 = false
        var volumeLabel: String? = null
        var hasUdf = false

        val sector = ByteArray(ISO_SECTOR_SIZE.toInt())
        // Scan volume descriptor sequence starting at sector 16 (up to 16 descriptors).
        for (idx in 0 until 16) {
            val offset = PVD_OFFSET + idx * ISO_SECTOR_SIZE
            if (offset + ISO_SECTOR_SIZE > source.sizeBytes) break
            if (readFully(source, offset, sector) < 128) break

            val ident = String(sector, 1, 5, Charsets.US_ASCII)
            val type = sector[0].toInt() and 0xFF
            if (ident == "CD001") {
                isIso9660 = true
                if (type == 1 && volumeLabel == null) {
                    val rawLabel = String(sector, 40, 32, Charsets.US_ASCII).trim()
                    if (rawLabel.isNotEmpty()) {
                        volumeLabel = rawLabel
                    }
                }
            } else if (ident == "BEA01" || ident == "NSR02" || ident == "NSR03") {
                hasUdf = true
            } else if (ident == "TEA01") {
                break
            }
        }

        return IsoMetadata(
            volumeLabel = volumeLabel,
            isIso9660 = isIso9660,
            isHybridMbr = isHybridMbr,
            hasUdf = hasUdf
        )
    }

    private fun readFully(source: ImageSource, pos: Long, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = source.readAt(pos + total, buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }
}
