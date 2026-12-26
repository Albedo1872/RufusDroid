package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice
import kotlinx.coroutines.ensureActive
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext

/**
 * Pure Kotlin Ventoy installer, updater (non-destructive to ISO partition), and cleaner.
 * Uses pre-verified assets extracted from the official Ventoy release at CI build time.
 */
object VentoyInstaller {
    private const val SECTOR_SIZE = 512
    private const val PART1_START_LBA = 2048L
    private const val STREAM_CHUNK_SECTORS = 128 // 64 KB
    private val random = SecureRandom()

    suspend fun install(
        device: RawBlockDevice,
        assets: VentoyAssetProvider,
        request: VentoyRequest,
        logger: (String) -> Unit = {},
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ) {
        val meta = assets.loadMeta()
            ?: throw IOException("Aset Ventoy tidak ditemukan di dalam APK.")
        require(device.blockSize == SECTOR_SIZE) {
            "Ventoy membutuhkan ukuran sektor 512 byte (drive ini ${device.blockSize} byte)."
        }

        val reservedTail = if (request.scheme == PartitionScheme.GPT) 33L else 0L
        val rawPart2Start = device.blockCount - reservedTail - meta.part2Sectors
        val part2Start = if (request.align4k) (rawPart2Start / 8L) * 8L else rawPart2Start
        val part1Count = part2Start - PART1_START_LBA
        require(part1Count >= 65536L) {
            "Kapasitas drive terlalu kecil untuk Ventoy (minimal ~64 MB)."
        }
        if (request.scheme == PartitionScheme.MBR) {
            require(device.blockCount <= 0x100000000L) {
                "Drive melebihi batas 2 TiB untuk MBR. Gunakan GPT."
            }
        }

        val effectiveSb = if (!request.secureBoot && !meta.nosbSupported) {
            logger("VENTOY: Peringatan — varian non-Secure Boot tidak tersedia di paket ini, menggunakan Secure Boot ON.")
            true
        } else {
            request.secureBoot
        }

        val p1Layout = PartitionLayout(PART1_START_LBA, part1Count)
        val p2Layout = PartitionLayout(part2Start, meta.part2Sectors)

        logger(
            "VENTOY: Instal v${meta.version} (${request.scheme.name}, ${request.filesystem.label}, " +
                "SB=$effectiveSb, align4k=${request.align4k})"
        )
        logger("VENTOY: Part1 LBA=${p1Layout.startLba}..${p1Layout.endLbaInclusive} ($part1Count sektor)")
        logger("VENTOY: Part2 (VTOYEFI) LBA=${p2Layout.startLba}..${p2Layout.endLbaInclusive} (${meta.part2Sectors} sektor)")

        onProgress(0.02f, "Menghapus tabel partisi lama...")
        PartitionTableWriter.wipePartitionTables(device, logger)

        onProgress(0.06f, "Menulis tabel partisi ${request.scheme.name}...")
        when (request.scheme) {
            PartitionScheme.MBR -> {
                val bootCode = assets.open("boot_mbr.bin").use { it.readBytes() }
                randomizeGuid(bootCode, meta.mbrGuidOffset, meta.mbrGuidLen)
                val p1Type = when (request.filesystem) {
                    TargetFilesystem.EXFAT, TargetFilesystem.NTFS -> PartitionTableWriter.MBR_TYPE_NTFS_EXFAT
                    TargetFilesystem.FAT32 -> PartitionTableWriter.MBR_TYPE_FAT32_LBA
                    TargetFilesystem.EXT4 -> PartitionTableWriter.MBR_TYPE_LINUX
                }
                PartitionTableWriter.writeMbrMulti(
                    device = device,
                    partitions = listOf(
                        MbrPartitionSpec(p1Layout, p1Type, meta.mbrPart1BootFlag),
                        MbrPartitionSpec(p2Layout, meta.mbrPart2Type, meta.mbrPart2BootFlag)
                    ),
                    bootCode = bootCode,
                    logger = logger
                )
            }
            PartitionScheme.GPT -> {
                val bootCode = assets.open("boot_gpt.bin").use { it.readBytes() }
                randomizeGuid(bootCode, meta.gptGuidOffset, meta.gptGuidLen)
                PartitionTableWriter.writeGptMulti(
                    device = device,
                    partitions = listOf(
                        GptPartitionSpec(p1Layout, meta.gptPart1TypeGuid, meta.gptPart1Attrs, "Ventoy"),
                        GptPartitionSpec(p2Layout, meta.gptPart2TypeGuid, meta.gptPart2Attrs, "VTOYEFI")
                    ),
                    pmbrBootCode = bootCode,
                    pmbrBootFlag = meta.gptPmbrBootFlag,
                    logger = logger
                )
            }
        }

        onProgress(0.10f, "Menulis bootloader core.img...")
        writeCoreImage(device, assets, meta, request.scheme, logger)

        writeVtoyEfi(device, assets, meta, part2Start, effectiveSb, logger) { frac ->
            onProgress(0.12f + frac * 0.63f, "Menulis partisi VTOYEFI (32 MB)...")
        }

        onProgress(0.76f, "Memformat partisi data (${request.filesystem.label})...")
        when (request.filesystem) {
            TargetFilesystem.EXFAT -> ExFatFormatter.format(
                device = device,
                layout = p1Layout,
                volumeLabel = "Ventoy",
                requestedClusterBytes = request.clusterSizeBytes,
                logger = logger
            ) { frac, msg ->
                onProgress(0.76f + frac * 0.21f, msg)
            }
            TargetFilesystem.FAT32 -> Fat32Formatter.format(
                device = device,
                layout = p1Layout,
                volumeLabel = "VENTOY",
                requestedClusterBytes = request.clusterSizeBytes,
                logger = logger
            ) { frac, msg ->
                onProgress(0.76f + frac * 0.21f, msg)
            }
            TargetFilesystem.NTFS -> NtfsFormatter.format(
                device = device,
                layout = p1Layout,
                volumeLabel = "Ventoy",
                requestedClusterBytes = request.clusterSizeBytes,
                logger = logger
            ) { frac, msg ->
                onProgress(0.76f + frac * 0.21f, msg)
            }
            TargetFilesystem.EXT4 -> Ext4Formatter.format(
                device = device,
                layout = p1Layout,
                volumeLabel = "Ventoy",
                requestedBlockSizeBytes = request.clusterSizeBytes,
                logger = logger
            ) { frac, msg ->
                onProgress(0.76f + frac * 0.21f, msg)
            }
        }

        coroutineContext.ensureActive()
        onProgress(0.98f, "Menyinkronkan cache...")
        device.syncCache()
        onProgress(1.0f, "Ventoy v${meta.version} berhasil diinstal!")
        logger("VENTOY: Instalasi selesai.")
    }

    suspend fun update(
        device: RawBlockDevice,
        assets: VentoyAssetProvider,
        secureBoot: Boolean,
        logger: (String) -> Unit = {},
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ) {
        val meta = assets.loadMeta()
            ?: throw IOException("Aset Ventoy tidak ditemukan di dalam APK.")
        require(device.blockSize == SECTOR_SIZE) {
            "Ventoy membutuhkan ukuran sektor 512 byte."
        }

        onProgress(0.02f, "Memeriksa instalasi Ventoy yang ada...")
        val existing = VentoyDetector.detect(device, meta)
            ?: throw IOException("Ventoy tidak terdeteksi di drive ini. Gunakan Instal untuk pemasangan baru.")

        if (existing.part2SectorCount != meta.part2Sectors) {
            throw IOException(
                "Ukuran partisi VTOYEFI tidak cocok (${existing.part2SectorCount} vs ${meta.part2Sectors} sektor). " +
                    "Backup ISO lalu lakukan Instal ulang."
            )
        }

        val effectiveSb = if (!secureBoot && !meta.nosbSupported) {
            logger("VENTOY: Peringatan — varian non-Secure Boot tidak tersedia, menggunakan Secure Boot ON.")
            true
        } else {
            secureBoot
        }

        logger(
            "VENTOY: Memperbarui v${existing.version} -> v${meta.version} " +
                "(${existing.scheme.name}, SB=$effectiveSb). Partisi data tidak disentuh."
        )

        onProgress(0.06f, "Memperbarui boot sector (mempertahankan tabel partisi)...")
        val currentMbr = ByteArray(SECTOR_SIZE)
        device.readSectors(0L, 1, currentMbr, 0)
        val bootAssetName = if (existing.scheme == PartitionScheme.GPT) "boot_gpt.bin" else "boot_mbr.bin"
        val newBoot = assets.open(bootAssetName).use { it.readBytes() }
        val guidOff = if (existing.scheme == PartitionScheme.GPT) meta.gptGuidOffset else meta.mbrGuidOffset
        val guidLen = if (existing.scheme == PartitionScheme.GPT) meta.gptGuidLen else meta.mbrGuidLen

        val savedGuid = if (guidLen > 0 && guidOff + guidLen <= 440) {
            currentMbr.copyOfRange(guidOff, guidOff + guidLen)
        } else null

        newBoot.copyInto(currentMbr, destinationOffset = 0, startIndex = 0, endIndex = minOf(440, newBoot.size))
        if (savedGuid != null) {
            savedGuid.copyInto(currentMbr, destinationOffset = guidOff)
        }
        device.writeSectors(0L, 1, currentMbr, 0)

        onProgress(0.10f, "Memperbarui bootloader core.img...")
        writeCoreImage(device, assets, meta, existing.scheme, logger)

        writeVtoyEfi(device, assets, meta, existing.part2StartLba, effectiveSb, logger) { frac ->
            onProgress(0.15f + frac * 0.80f, "Memperbarui partisi VTOYEFI...")
        }

        coroutineContext.ensureActive()
        onProgress(0.97f, "Menyinkronkan cache...")
        device.syncCache()
        onProgress(1.0f, "Ventoy berhasil diperbarui ke v${meta.version}!")
        logger("VENTOY: Pembaruan selesai tanpa menyentuh partisi ISO.")
    }

    suspend fun clean(
        device: RawBlockDevice,
        logger: (String) -> Unit = {},
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ) {
        require(device.blockSize == SECTOR_SIZE) {
            "Operasi ini membutuhkan ukuran sektor 512 byte."
        }
        onProgress(0.10f, "Memeriksa partisi Ventoy...")
        val existing = runCatching { VentoyDetector.detect(device, null) }.getOrNull()
        if (existing != null) {
            val wipeLen = minOf(2048L, existing.part2SectorCount)
            logger("VENTOY: Menghapus header VTOYEFI ($wipeLen sektor di LBA ${existing.part2StartLba})...")
            onProgress(0.30f, "Menghapus header VTOYEFI...")
            PartitionTableWriter.wipeZero(device, existing.part2StartLba, wipeLen)
        }

        onProgress(0.65f, "Menghapus bootloader & tabel partisi...")
        PartitionTableWriter.wipePartitionTables(device, logger)

        onProgress(0.95f, "Menyinkronkan cache...")
        device.syncCache()
        onProgress(1.0f, "Ventoy berhasil dibersihkan.")
        logger("VENTOY: Pembersihan selesai.")
    }

    private suspend fun writeCoreImage(
        device: RawBlockDevice,
        assets: VentoyAssetProvider,
        meta: VentoyAssetMeta,
        scheme: PartitionScheme,
        logger: (String) -> Unit
    ) {
        val assetName = if (scheme == PartitionScheme.GPT) "core_gpt.img.gzbin" else "core_mbr.img.gzbin"
        val startLba = if (scheme == PartitionScheme.GPT) meta.coreGptStartLba else meta.coreMbrStartLba
        val sectorCount = if (scheme == PartitionScheme.GPT) meta.coreGptSectors else meta.coreMbrSectors
        val maxSectors = PART1_START_LBA - startLba
        require(sectorCount <= maxSectors) {
            "core.img ($sectorCount sektor) tidak muat di celah sebelum LBA $PART1_START_LBA (maks $maxSectors)."
        }
        GZIPInputStream(BufferedInputStream(assets.open(assetName), 65536), 65536).use { gz ->
            streamToSectors(gz, device, startLba, sectorCount.toLong()) {}
        }
        logger("VENTOY: $assetName ditulis di LBA $startLba ($sectorCount sektor)")
    }

    private suspend fun writeVtoyEfi(
        device: RawBlockDevice,
        assets: VentoyAssetProvider,
        meta: VentoyAssetMeta,
        part2StartLba: Long,
        secureBoot: Boolean,
        logger: (String) -> Unit,
        onProgress: (Float) -> Unit
    ) {
        val baseWeight = if (secureBoot) 1.0f else 0.90f
        GZIPInputStream(BufferedInputStream(assets.open("vtoyefi_sb.img.gzbin"), 65536), 65536).use { gz ->
            streamToSectors(gz, device, part2StartLba, meta.part2Sectors) { frac ->
                onProgress(frac * baseWeight)
            }
        }
        logger("VENTOY: vtoyefi_sb.img ditulis (${meta.part2Sectors} sektor)")

        if (!secureBoot && meta.nosbSupported && assets.exists("vtoyefi_nosb_patch.gzbin")) {
            logger("VENTOY: Menerapkan patch non-Secure Boot (${meta.nosbPatchSectors} sektor)...")
            GZIPInputStream(BufferedInputStream(assets.open("vtoyefi_nosb_patch.gzbin"), 65536), 65536).use { gz ->
                applySectorPatch(gz, device, part2StartLba, meta.part2Sectors, meta.nosbPatchSectors) { frac ->
                    onProgress(baseWeight + frac * (1.0f - baseWeight))
                }
            }
            logger("VENTOY: Patch non-Secure Boot selesai.")
        }
    }

    private suspend fun streamToSectors(
        input: InputStream,
        device: RawBlockDevice,
        startLba: Long,
        expectedSectors: Long,
        onProgress: (Float) -> Unit
    ) {
        val buf = ByteArray(STREAM_CHUNK_SECTORS * SECTOR_SIZE)
        var currentLba = startLba
        var writtenSectors = 0L
        var lastEmitNs = System.nanoTime() - 120_000_000L

        while (writtenSectors < expectedSectors) {
            coroutineContext.ensureActive()
            val wantSectors = minOf(STREAM_CHUNK_SECTORS.toLong(), expectedSectors - writtenSectors).toInt()
            val wantBytes = wantSectors * SECTOR_SIZE
            val read = readFully(input, buf, wantBytes)
            if (read <= 0) break
            val sectors = (read + SECTOR_SIZE - 1) / SECTOR_SIZE
            val padded = sectors * SECTOR_SIZE
            if (padded > read) buf.fill(0, read, padded)
            device.writeSectors(currentLba, sectors, buf, 0)
            currentLba += sectors
            writtenSectors += sectors

            val now = System.nanoTime()
            if (writtenSectors >= expectedSectors || now - lastEmitNs >= 120_000_000L) {
                onProgress((writtenSectors.toFloat() / maxOf(1L, expectedSectors).toFloat()).coerceIn(0f, 1f))
                lastEmitNs = now
            }
        }
    }

    private suspend fun applySectorPatch(
        input: InputStream,
        device: RawBlockDevice,
        baseLba: Long,
        maxSectorCount: Long,
        expectedRecords: Int,
        onProgress: (Float) -> Unit
    ) {
        val hdr = ByteArray(4)
        val hdrBuf = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
        val runBuf = ByteArray(STREAM_CHUNK_SECTORS * SECTOR_SIZE)
        val secBuf = ByteArray(SECTOR_SIZE)

        var runStart = -1L
        var runCount = 0
        var applied = 0

        fun flushRun() {
            if (runCount > 0) {
                device.writeSectors(baseLba + runStart, runCount, runBuf, 0)
                runCount = 0
                runStart = -1L
            }
        }

        while (true) {
            coroutineContext.ensureActive()
            val hr = readFully(input, hdr, 4)
            if (hr == 0) break
            if (hr != 4) throw IOException("Patch sector header terpotong.")
            val sectorIdx = hdrBuf.getInt(0).toLong() and 0xFFFFFFFFL
            if (sectorIdx >= maxSectorCount) throw IOException("Patch sector index di luar batas: $sectorIdx")

            val dr = readFully(input, secBuf, SECTOR_SIZE)
            if (dr != SECTOR_SIZE) throw IOException("Patch sector data terpotong.")

            if (runCount > 0 && (sectorIdx != runStart + runCount || runCount >= STREAM_CHUNK_SECTORS)) {
                flushRun()
            }
            if (runCount == 0) {
                runStart = sectorIdx
            }
            secBuf.copyInto(runBuf, runCount * SECTOR_SIZE)
            runCount++
            applied++

            if (expectedRecords > 0 && applied % 64 == 0) {
                onProgress((applied.toFloat() / expectedRecords.toFloat()).coerceIn(0f, 1f))
            }
        }
        flushRun()
        onProgress(1.0f)
    }

    private fun readFully(input: InputStream, buf: ByteArray, length: Int): Int {
        var total = 0
        while (total < length) {
            val n = input.read(buf, total, length - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    private fun randomizeGuid(bootSector: ByteArray, offset: Int, length: Int) {
        if (length > 0 && offset >= 0 && offset + length <= minOf(440, bootSector.size)) {
            val bytes = ByteArray(length)
            random.nextBytes(bytes)
            bytes.copyInto(bootSector, offset)
        }
    }
}
