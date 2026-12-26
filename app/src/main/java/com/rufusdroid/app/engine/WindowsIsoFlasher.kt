package com.rufusdroid.app.engine

import android.content.res.AssetManager
import com.rufusdroid.app.usb.RawBlockDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Properties
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext

data class WindowsIsoRequest(
    val scheme: PartitionScheme = PartitionScheme.GPT,
    val volumeLabel: String = "WIN_INSTALL",
    val clusterSizeBytes: Int = 0, // 0 = auto (4 KB)
    val bypassTpmRamSecureBoot: Boolean = true,
    val bypassOnlineAccount: Boolean = true,
    val disableBitLocker: Boolean = true,
    val disableDataCollection: Boolean = false,
    val localUsername: String = ""
)

data class UefiNtfsMeta(
    val sizeBytes: Long,
    val sectors: Long,
    val sha256: String
)

interface UefiNtfsAssetProvider {
    fun loadMeta(): UefiNtfsMeta?
    fun openImageStream(): InputStream
}

class AndroidUefiNtfsProvider(private val assets: AssetManager) : UefiNtfsAssetProvider {
    override fun loadMeta(): UefiNtfsMeta? = runCatching {
        assets.open("uefi/meta.properties").use { parseUefiMeta(it) }
    }.getOrNull()

    override fun openImageStream(): InputStream = GZIPInputStream(assets.open("uefi/uefi-ntfs.img.gzbin"))
}

class FileUefiNtfsProvider(private val dir: File) : UefiNtfsAssetProvider {
    override fun loadMeta(): UefiNtfsMeta? = runCatching {
        FileInputStream(File(dir, "meta.properties")).use { parseUefiMeta(it) }
    }.getOrNull()

    override fun openImageStream(): InputStream = GZIPInputStream(FileInputStream(File(dir, "uefi-ntfs.img.gzbin")))
}

private fun parseUefiMeta(stream: InputStream): UefiNtfsMeta {
    val props = Properties().apply { load(stream) }
    return UefiNtfsMeta(
        sizeBytes = props.getProperty("size_bytes").toLong(),
        sectors = props.getProperty("sectors").toLong(),
        sha256 = props.getProperty("sha256").orEmpty()
    )
}

enum class WindowsIsoPhase {
    PARTITIONING,
    FORMATTING_NTFS,
    WRITING_UEFI,
    EXTRACTING,
    SYNCING
}

data class WindowsIsoProgress(
    val phase: WindowsIsoPhase,
    val fraction: Float,
    val bytesDone: Long = 0L,
    val totalBytes: Long = 0L,
    val message: String = ""
)

/**
 * Creates a Rufus-style bootable Windows 10/11 USB drive:
 *  - Partition 1: NTFS (supports install.wim > 4 GB) containing extracted ISO + optional /autounattend.xml
 *  - Partition 2: UEFI:NTFS FAT bootloader at the tail of the drive for UEFI booting
 */
object WindowsIsoFlasher {
    private const val SECTOR_SIZE = 512
    private const val PART1_START_LBA = 2048L // 1 MiB

    suspend fun flash(
        source: ImageSource,
        device: RawBlockDevice,
        assetProvider: UefiNtfsAssetProvider,
        request: WindowsIsoRequest,
        logger: (String) -> Unit = {},
        onProgress: (WindowsIsoProgress) -> Unit = {}
    ) {
        coroutineContext.ensureActive()
        if (!NativeBridge.isLoaded) {
            throw IOException("Engine native tidak tersedia: ${NativeBridge.loadError ?: "library tidak dimuat"}")
        }
        require(device.blockSize == SECTOR_SIZE) {
            "Mode ISO Windows membutuhkan sektor 512 byte (drive ini ${device.blockSize} byte)."
        }

        val uefiMeta = assetProvider.loadMeta()
            ?: throw IOException("Aset bootloader UEFI:NTFS tidak ditemukan di dalam aplikasi.")
        val uefiBytes = assetProvider.openImageStream().use { it.readBytes() }
        require(uefiBytes.size.toLong() == uefiMeta.sizeBytes && uefiBytes.size % SECTOR_SIZE == 0) {
            "Ukuran aset UEFI:NTFS tidak cocok (${uefiBytes.size} != ${uefiMeta.sizeBytes})."
        }

        val reservedTail = if (request.scheme == PartitionScheme.GPT) 33L else 0L
        val uefiStartRaw = device.blockCount - reservedTail - uefiMeta.sectors
        val uefiStart = (uefiStartRaw / 8L) * 8L // 4 KiB align
        val part1Sectors = uefiStart - PART1_START_LBA
        val minNeededSectors = (source.sizeBytes / SECTOR_SIZE) + 16_384L // ISO + ~8 MiB NTFS metadata margin
        require(part1Sectors >= 16_384L) { "Kapasitas drive terlalu kecil untuk layout NTFS + UEFI:NTFS." }
        if (part1Sectors < minNeededSectors) {
            logger("WINISO WARN: Sisa ruang untuk metadata NTFS sangat tipis. Pastikan kapasitas drive mencukupi.")
        }

        val p1Layout = PartitionLayout(PART1_START_LBA, part1Sectors)
        val p2Layout = PartitionLayout(uefiStart, uefiMeta.sectors)
        val label = NtfsFormatter.sanitizeLabel(request.volumeLabel).ifEmpty { "WIN_INSTALL" }

        logger(
            "WINISO: Layout ${request.scheme.name} — P1 NTFS (${p1Layout.startLba}, ${p1Layout.sectorCount} sek), " +
                "P2 UEFI:NTFS (${p2Layout.startLba}, ${p2Layout.sectorCount} sek), label='$label'"
        )

        onProgress(WindowsIsoProgress(WindowsIsoPhase.PARTITIONING, 0.02f, message = "Menghapus tabel partisi lama..."))
        PartitionTableWriter.wipePartitionTables(device, logger)

        onProgress(WindowsIsoProgress(WindowsIsoPhase.PARTITIONING, 0.05f, message = "Menulis tabel partisi ${request.scheme.name}..."))
        when (request.scheme) {
            PartitionScheme.GPT -> {
                PartitionTableWriter.writeGptMulti(
                    device = device,
                    partitions = listOf(
                        GptPartitionSpec(p1Layout, PartitionTableWriter.GPT_TYPE_BASIC_DATA, 0L, "Main Data Partition"),
                        GptPartitionSpec(p2Layout, PartitionTableWriter.GPT_TYPE_ESP, 0L, "UEFI_NTFS")
                    ),
                    logger = logger
                )
            }
            PartitionScheme.MBR -> {
                PartitionTableWriter.writeMbrMulti(
                    device = device,
                    partitions = listOf(
                        MbrPartitionSpec(p1Layout, PartitionTableWriter.MBR_TYPE_NTFS_EXFAT, 0x80.toByte()),
                        MbrPartitionSpec(p2Layout, PartitionTableWriter.MBR_TYPE_EFI_SYSTEM, 0x00)
                    ),
                    logger = logger
                )
            }
        }

        onProgress(WindowsIsoProgress(WindowsIsoPhase.WRITING_UEFI, 0.08f, message = "Menulis bootloader UEFI:NTFS..."))
        writeBytesInChunks(device, p2Layout.startLba, uefiBytes)
        logger("WINISO: UEFI:NTFS (${uefiBytes.size} byte) ditulis ke LBA ${p2Layout.startLba}.")

        onProgress(WindowsIsoProgress(WindowsIsoPhase.FORMATTING_NTFS, 0.10f, message = "Memformat partisi utama (NTFS)..."))
        NtfsFormatter.format(
            device = device,
            layout = p1Layout,
            volumeLabel = label,
            requestedClusterBytes = request.clusterSizeBytes,
            logger = logger
        ) { frac, msg ->
            onProgress(WindowsIsoProgress(WindowsIsoPhase.FORMATTING_NTFS, 0.10f + frac * 0.10f, message = msg))
        }

        val unattendXml = WindowsUnattendGenerator.generateOrNull(request)
        val unattendBytes = unattendXml?.toByteArray(Charsets.UTF_8)

        val job = coroutineContext[Job]
        val blkCallback = NativeBlockCallback(
            device = device,
            isCancelledFn = { job?.isActive == false },
            onLogFn = logger,
            onProgressFn = { _, _ -> }
        )
        val isoCallback = NativeIsoSource(source) { bytesDone, totalBytes, filesDone, totalFiles, currentPath ->
            val extFrac = if (totalBytes > 0L) (bytesDone.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
            val shortName = currentPath.substringAfterLast('/')
            val msg = if (shortName.isNotEmpty()) {
                "Mengekstrak ($filesDone/$totalFiles): $shortName"
            } else {
                "Mengekstrak file ISO Windows..."
            }
            onProgress(
                WindowsIsoProgress(
                    phase = WindowsIsoPhase.EXTRACTING,
                    fraction = 0.20f + extFrac * 0.77f,
                    bytesDone = bytesDone,
                    totalBytes = totalBytes,
                    message = msg
                )
            )
        }

        onProgress(WindowsIsoProgress(WindowsIsoPhase.EXTRACTING, 0.20f, message = "Memindai struktur ISO Windows..."))
        val rc = NativeBridge.nativeExtractIsoToNtfs(
            blockSize = device.blockSize,
            partStartLba = p1Layout.startLba,
            partSectorCount = p1Layout.sectorCount,
            isoSizeBytes = source.sizeBytes,
            isoSource = isoCallback,
            unattendXmlBytes = unattendBytes,
            callback = blkCallback
        )

        if (rc == -99 || job?.isActive == false) {
            throw CancellationException("Pembuatan USB Windows dibatalkan oleh pengguna.")
        }
        if (rc != 0) {
            val cause = isoCallback.lastError ?: blkCallback.lastError
            val detail = cause?.message?.let { " ($it)" } ?: ""
            throw IOException("Gagal mengekstrak ISO Windows ke NTFS (kode=$rc)$detail", cause)
        }

        coroutineContext.ensureActive()
        onProgress(WindowsIsoProgress(WindowsIsoPhase.SYNCING, 0.98f, message = "Menyinkronkan cache USB..."))
        device.syncCache()
        onProgress(WindowsIsoProgress(WindowsIsoPhase.SYNCING, 1.0f, message = "Selesai!"))
        logger("WINISO: USB Windows siap digunakan.")
    }

    private suspend fun writeBytesInChunks(device: RawBlockDevice, startLba: Long, data: ByteArray) {
        val chunkBytes = 64 * 1024
        val buf = ByteArray(chunkBytes)
        var off = 0
        var lba = startLba
        while (off < data.size) {
            coroutineContext.ensureActive()
            val n = minOf(chunkBytes, data.size - off)
            data.copyInto(buf, 0, off, off + n)
            device.writeSectors(lba, n / SECTOR_SIZE, buf, 0)
            off += n
            lba += (n / SECTOR_SIZE).toLong()
        }
    }
}
