package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.coroutineContext

enum class VentoyPersistencePreset(
    val displayName: String,
    val volumeLabel: String,
    val createPersistenceConf: Boolean,
    val defaultFileName: String
) {
    UBUNTU("Ubuntu / Mint / Pop!_OS (20.04+)", "writable", false, "ubuntu.dat"),
    UBUNTU_LEGACY("Ubuntu / Mint (19.10 & lama)", "casper-rw", false, "ubuntu-legacy.dat"),
    DEBIAN_KALI("Debian / Kali / Parrot", "persistence", true, "debian.dat"),
    MX_LINUX("MX Linux / antiX", "MX-Persist", false, "mxlinux.dat"),
    CUSTOM("Kustom", "persistence", false, "persistence.dat")
}

data class VentoyPersistenceRequest(
    val fileName: String,
    val sizeBytes: Long,
    val volumeLabel: String,
    val createPersistenceConf: Boolean,
    val imagePath: String?,
    val overwriteExisting: Boolean = false,
    val autoSelect: Boolean = true
)

data class VentoyDatFile(
    val name: String,
    val path: String,
    val sizeBytes: Long
)

data class VentoyPersistenceLink(
    val imagePath: String,
    val backendPath: String,
    val autosel: Int? = null
)

data class VentoyPersistenceScanResult(
    val partition: UsbPartitionInfo,
    val totalBytes: Long,
    val freeBytes: Long,
    val isoPaths: List<String>,
    val datFiles: List<VentoyDatFile>,
    val links: List<VentoyPersistenceLink>,
    val hasExistingJson: Boolean
)

/**
 * Compact 4 KB page-mapped virtual disk image backed by a temporary file.
 * Zero-filled pages are omitted completely so formatting large ext4 `.dat`
 * images (e.g. 4–32 GB) only consumes a few megabytes of phone cache space
 * regardless of whether the host filesystem supports sparse files.
 */
class CompactSparseImage(
    val totalBytes: Long,
    cacheDir: File
) : Closeable {
    companion object {
        const val SECTOR_SIZE = 512
        const val PAGE_SIZE = 4096
        private const val SECTORS_PER_PAGE = PAGE_SIZE / SECTOR_SIZE

        private fun isAllZero(buf: ByteArray, offset: Int, length: Int): Boolean {
            val end = offset + length
            var i = offset
            while (i < end) {
                if (buf[i].toInt() != 0) return false
                i++
            }
            return true
        }
    }

    init {
        require(totalBytes > 0L && totalBytes % SECTOR_SIZE == 0L) {
            "Ukuran image harus kelipatan $SECTOR_SIZE byte (diterima $totalBytes)."
        }
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }
    }

    val tempFile: File = File.createTempFile("ventoy-persist-", ".sparse", cacheDir)
    private val raf = RandomAccessFile(tempFile, "rw")
    private val pageToSlot = HashMap<Long, Int>()
    private val scratchPage = ByteArray(PAGE_SIZE)
    private var nextSlot = 0
    private var closed = false

    val allocatedPageCount: Int
        get() = pageToSlot.size

    val backingFileBytes: Long
        get() = runCatching { raf.length() }.getOrDefault(0L)

    fun readSectors(lba: Long, count: Int, buf: ByteArray) {
        if (count <= 0) return
        val len = count * SECTOR_SIZE
        val offset = lba * SECTOR_SIZE.toLong()
        readBytes(offset, buf, 0, len)
    }

    fun writeSectors(lba: Long, count: Int, buf: ByteArray) {
        if (count <= 0) return
        val len = count * SECTOR_SIZE
        val offset = lba * SECTOR_SIZE.toLong()
        writeBytes(offset, buf, 0, len)
    }

    fun readBytes(offset: Long, dst: ByteArray, dstOffset: Int, length: Int) {
        if (closed) throw IOException("Sparse image sudah ditutup.")
        if (offset < 0L || length < 0 || offset + length.toLong() > totalBytes) {
            throw IOException("Baca di luar batas image (offset=$offset, len=$length, total=$totalBytes).")
        }
        var pos = offset
        var outPos = dstOffset
        var rem = length
        while (rem > 0) {
            val pageIdx = pos / PAGE_SIZE.toLong()
            val inPage = (pos % PAGE_SIZE.toLong()).toInt()
            val take = minOf(rem, PAGE_SIZE - inPage)
            val slot = pageToSlot[pageIdx]
            if (slot == null) {
                dst.fill(0, outPos, outPos + take)
            } else {
                raf.seek(slot.toLong() * PAGE_SIZE.toLong() + inPage.toLong())
                raf.readFully(dst, outPos, take)
            }
            pos += take.toLong()
            outPos += take
            rem -= take
        }
    }

    fun writeBytes(offset: Long, src: ByteArray, srcOffset: Int, length: Int) {
        if (closed) throw IOException("Sparse image sudah ditutup.")
        if (offset < 0L || length < 0 || offset + length.toLong() > totalBytes) {
            throw IOException("Tulis di luar batas image (offset=$offset, len=$length, total=$totalBytes).")
        }
        var pos = offset
        var inPos = srcOffset
        var rem = length
        while (rem > 0) {
            val pageIdx = pos / PAGE_SIZE.toLong()
            val inPage = (pos % PAGE_SIZE.toLong()).toInt()
            val take = minOf(rem, PAGE_SIZE - inPage)
            if (inPage == 0 && take == PAGE_SIZE) {
                if (isAllZero(src, inPos, PAGE_SIZE)) {
                    pageToSlot.remove(pageIdx)
                } else {
                    val slot = pageToSlot.getOrPut(pageIdx) { nextSlot++ }
                    raf.seek(slot.toLong() * PAGE_SIZE.toLong())
                    raf.write(src, inPos, PAGE_SIZE)
                }
            } else {
                val existingSlot = pageToSlot[pageIdx]
                if (existingSlot == null) {
                    scratchPage.fill(0)
                } else {
                    raf.seek(existingSlot.toLong() * PAGE_SIZE.toLong())
                    raf.readFully(scratchPage, 0, PAGE_SIZE)
                }
                src.copyInto(scratchPage, inPage, inPos, inPos + take)
                if (isAllZero(scratchPage, 0, PAGE_SIZE)) {
                    pageToSlot.remove(pageIdx)
                } else {
                    val slot = existingSlot ?: (nextSlot++).also { pageToSlot[pageIdx] = it }
                    raf.seek(slot.toLong() * PAGE_SIZE.toLong())
                    raf.write(scratchPage, 0, PAGE_SIZE)
                }
            }
            pos += take.toLong()
            inPos += take
            rem -= take
        }
    }

    fun sync() {
        if (!closed) {
            runCatching { raf.fd.sync() }
        }
    }

    fun openSequentialReader(): (ByteArray, Int) -> Int {
        var cursor = 0L
        return { buf, maxLen ->
            if (cursor >= totalBytes || maxLen <= 0) {
                0
            } else {
                val want = minOf(maxLen.toLong(), totalBytes - cursor, buf.size.toLong()).toInt()
                readBytes(cursor, buf, 0, want)
                cursor += want.toLong()
                want
            }
        }
    }

    override fun close() {
        if (!closed) {
            closed = true
            runCatching { raf.close() }
            runCatching { tempFile.delete() }
            pageToSlot.clear()
        }
    }
}

/**
 * Pure-Kotlin RFC 8259 JSON parser and pretty-printer for non-destructive
 * editing of `/ventoy/ventoy.json` without extra Gradle dependencies.
 * Unrelated top-level sections (`control`, `theme`, `menu_alias`, etc.) and
 * extra object fields (e.g. `timeout`) are preserved intact.
 */
object VentoyPersistenceJson {

    sealed class JVal {
        class JObj(val entries: LinkedHashMap<String, JVal> = LinkedHashMap()) : JVal()
        class JArr(val items: MutableList<JVal> = mutableListOf()) : JVal()
        class JStr(val value: String) : JVal()
        class JNum(val raw: String) : JVal() {
            fun toIntOrNull(): Int? = raw.toIntOrNull()
        }
        class JBool(val value: Boolean) : JVal()
        object JNull : JVal()
    }

    private class Parser(private val src: String) {
        private var pos = 0

        fun parseDocument(): JVal {
            if (src.isNotEmpty() && src[0] == '\uFEFF') pos = 1
            skipWs()
            val v = parseValue()
            skipWs()
            if (pos != src.length) {
                throw IOException("Karakter tak terduga di ventoy.json pada posisi $pos.")
            }
            return v
        }

        private fun skipWs() {
            while (pos < src.length && src[pos] in " \t\r\n") pos++
        }

        private fun parseValue(): JVal {
            if (pos >= src.length) throw IOException("JSON tidak lengkap (EOF) pada posisi $pos.")
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> JVal.JStr(parseString())
                't' -> { expectLiteral("true"); JVal.JBool(true) }
                'f' -> { expectLiteral("false"); JVal.JBool(false) }
                'n' -> { expectLiteral("null"); JVal.JNull }
                '-', in '0'..'9' -> parseNumber()
                else -> throw IOException("Token JSON tidak valid '${src[pos]}' pada posisi $pos.")
            }
        }

        private fun parseObject(): JVal.JObj {
            pos++ // '{'
            val map = LinkedHashMap<String, JVal>()
            skipWs()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return JVal.JObj(map)
            }
            while (true) {
                skipWs()
                if (pos >= src.length || src[pos] != '"') {
                    throw IOException("Diharapkan kunci string di objek JSON pada posisi $pos.")
                }
                val key = parseString()
                skipWs()
                if (pos >= src.length || src[pos] != ':') {
                    throw IOException("Diharapkan ':' setelah kunci '$key' pada posisi $pos.")
                }
                pos++
                skipWs()
                map[key] = parseValue()
                skipWs()
                if (pos >= src.length) throw IOException("Objek JSON tidak ditutup dengan '}'.")
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return JVal.JObj(map) }
                    else -> throw IOException("Diharapkan ',' atau '}' pada posisi $pos.")
                }
            }
        }

        private fun parseArray(): JVal.JArr {
            pos++ // '['
            val list = mutableListOf<JVal>()
            skipWs()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return JVal.JArr(list)
            }
            while (true) {
                skipWs()
                list.add(parseValue())
                skipWs()
                if (pos >= src.length) throw IOException("Array JSON tidak ditutup dengan ']'.")
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return JVal.JArr(list) }
                    else -> throw IOException("Diharapkan ',' atau ']' pada posisi $pos.")
                }
            }
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when {
                    ch == '"' -> return sb.toString()
                    ch == '\\' -> {
                        if (pos >= src.length) throw IOException("Escape string JSON tidak lengkap.")
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IOException("Escape \\u JSON tidak lengkap.")
                                val hex = src.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16)
                                    ?: throw IOException("Escape \\u$hex tidak valid.")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> throw IOException("Escape JSON tidak dikenal '\\$esc'.")
                        }
                    }
                    ch.code < 0x20 -> throw IOException("Karakter kontrol ilegal dalam string JSON.")
                    else -> sb.append(ch)
                }
            }
            throw IOException("String JSON tidak ditutup dengan tanda kutip.")
        }

        private fun parseNumber(): JVal.JNum {
            val start = pos
            if (src[pos] == '-') pos++
            if (pos >= src.length || src[pos] !in '0'..'9') {
                throw IOException("Angka JSON tidak valid pada posisi $start.")
            }
            if (src[pos] == '0') {
                pos++
            } else {
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && src[pos] == '.') {
                pos++
                if (pos >= src.length || src[pos] !in '0'..'9') {
                    throw IOException("Bagian desimal JSON tidak valid pada posisi $start.")
                }
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                if (pos >= src.length || src[pos] !in '0'..'9') {
                    throw IOException("Eksponen JSON tidak valid pada posisi $start.")
                }
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            return JVal.JNum(src.substring(start, pos))
        }

        private fun expectLiteral(lit: String) {
            if (!src.startsWith(lit, pos)) {
                throw IOException("Diharapkan '$lit' pada posisi $pos.")
            }
            pos += lit.length
        }
    }

    private fun escapeString(s: String): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format(Locale.US, "\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    fun format(value: JVal): String {
        val sb = StringBuilder()
        writeIndented(sb, value, 0)
        sb.append('\n')
        return sb.toString()
    }

    private fun writeIndented(sb: StringBuilder, value: JVal, depth: Int) {
        val indent = "    ".repeat(depth)
        val childIndent = "    ".repeat(depth + 1)
        when (value) {
            is JVal.JObj -> {
                if (value.entries.isEmpty()) {
                    sb.append("{}")
                    return
                }
                sb.append("{\n")
                val iter = value.entries.entries.iterator()
                while (iter.hasNext()) {
                    val (k, v) = iter.next()
                    sb.append(childIndent).append(escapeString(k)).append(": ")
                    writeIndented(sb, v, depth + 1)
                    if (iter.hasNext()) sb.append(',')
                    sb.append('\n')
                }
                sb.append(indent).append('}')
            }
            is JVal.JArr -> {
                if (value.items.isEmpty()) {
                    sb.append("[]")
                    return
                }
                sb.append("[\n")
                value.items.forEachIndexed { idx, item ->
                    sb.append(childIndent)
                    writeIndented(sb, item, depth + 1)
                    if (idx + 1 < value.items.size) sb.append(',')
                    sb.append('\n')
                }
                sb.append(indent).append(']')
            }
            is JVal.JStr -> sb.append(escapeString(value.value))
            is JVal.JNum -> sb.append(value.raw)
            is JVal.JBool -> sb.append(if (value.value) "true" else "false")
            JVal.JNull -> sb.append("null")
        }
    }

    fun parseRootObject(raw: String?): JVal.JObj {
        if (raw.isNullOrBlank()) return JVal.JObj()
        val parsed = Parser(raw).parseDocument()
        return parsed as? JVal.JObj
            ?: throw IOException("Akar ventoy.json harus berupa objek JSON ({...}).")
    }

    fun extractLinks(raw: String?): List<VentoyPersistenceLink> {
        if (raw.isNullOrBlank()) return emptyList()
        val root = runCatching { parseRootObject(raw) }.getOrNull() ?: return emptyList()
        val arr = root.entries["persistence"] as? JVal.JArr ?: return emptyList()
        val out = mutableListOf<VentoyPersistenceLink>()
        for (item in arr.items) {
            val obj = item as? JVal.JObj ?: continue
            val img = (obj.entries["image"] as? JVal.JStr)?.value?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val autosel = (obj.entries["autosel"] as? JVal.JNum)?.toIntOrNull()
            when (val backend = obj.entries["backend"]) {
                is JVal.JStr -> {
                    val bp = backend.value.trim()
                    if (bp.isNotEmpty()) out.add(VentoyPersistenceLink(img, bp, autosel))
                }
                is JVal.JArr -> {
                    for (b in backend.items) {
                        val bp = (b as? JVal.JStr)?.value?.trim()
                        if (!bp.isNullOrEmpty()) out.add(VentoyPersistenceLink(img, bp, autosel))
                    }
                }
                else -> {}
            }
        }
        return out
    }

    fun upsertLink(
        existingJson: String?,
        imagePath: String,
        backendPath: String,
        autoSelect: Boolean
    ): String {
        val normImage = UsbFileManager.normalizePath(imagePath)
        val normBackend = UsbFileManager.normalizePath(backendPath)
        val root = parseRootObject(existingJson)
        val arr = (root.entries["persistence"] as? JVal.JArr)
            ?: JVal.JArr().also { root.entries["persistence"] = it }

        val existingObj = arr.items.firstOrNull { item ->
            val obj = item as? JVal.JObj
            val img = (obj?.entries?.get("image") as? JVal.JStr)?.value
            img != null && UsbFileManager.normalizePath(img).equals(normImage, ignoreCase = true)
        } as? JVal.JObj

        if (existingObj != null) {
            existingObj.entries["image"] = JVal.JStr(normImage)
            when (val curBackend = existingObj.entries["backend"]) {
                is JVal.JArr -> {
                    val idx = curBackend.items.indexOfFirst {
                        it is JVal.JStr && UsbFileManager.normalizePath(it.value).equals(normBackend, ignoreCase = true)
                    }
                    val oneBased = if (idx >= 0) {
                        idx + 1
                    } else {
                        curBackend.items.add(JVal.JStr(normBackend))
                        curBackend.items.size
                    }
                    if (autoSelect) {
                        existingObj.entries["autosel"] = JVal.JNum(oneBased.toString())
                    }
                }
                else -> {
                    existingObj.entries["backend"] = JVal.JStr(normBackend)
                    if (autoSelect) {
                        existingObj.entries["autosel"] = JVal.JNum("1")
                    } else {
                        existingObj.entries.remove("autosel")
                    }
                }
            }
        } else {
            val newObj = JVal.JObj()
            newObj.entries["image"] = JVal.JStr(normImage)
            newObj.entries["backend"] = JVal.JStr(normBackend)
            if (autoSelect) {
                newObj.entries["autosel"] = JVal.JNum("1")
            }
            arr.items.add(newObj)
        }

        return format(root)
    }

    fun relinkBackend(
        existingJson: String?,
        oldImagePath: String?,
        newImagePath: String,
        backendPath: String,
        autoSelect: Boolean
    ): String {
        val cleaned = if (oldImagePath != null &&
            !UsbFileManager.normalizePath(oldImagePath).equals(UsbFileManager.normalizePath(newImagePath), ignoreCase = true)
        ) {
            removeLink(existingJson, oldImagePath, backendPath)
        } else {
            existingJson
        }
        return upsertLink(cleaned, newImagePath, backendPath, autoSelect)
    }

    fun removeLink(
        existingJson: String?,
        imagePath: String?,
        backendPath: String
    ): String {
        val normBackend = UsbFileManager.normalizePath(backendPath)
        val normImage = imagePath?.let { UsbFileManager.normalizePath(it) }
        val root = parseRootObject(existingJson)
        val arr = root.entries["persistence"] as? JVal.JArr ?: return format(root)

        val kept = mutableListOf<JVal>()
        for (item in arr.items) {
            val obj = item as? JVal.JObj
            if (obj == null) {
                kept.add(item)
                continue
            }
            val img = (obj.entries["image"] as? JVal.JStr)?.value
            val imageMatches = normImage == null ||
                (img != null && UsbFileManager.normalizePath(img).equals(normImage, ignoreCase = true))
            if (!imageMatches) {
                kept.add(obj)
                continue
            }
            when (val backend = obj.entries["backend"]) {
                is JVal.JStr -> {
                    if (!UsbFileManager.normalizePath(backend.value).equals(normBackend, ignoreCase = true)) {
                        kept.add(obj)
                    }
                }
                is JVal.JArr -> {
                    val remaining = backend.items.filterNot {
                        it is JVal.JStr && UsbFileManager.normalizePath(it.value).equals(normBackend, ignoreCase = true)
                    }
                    when (remaining.size) {
                        0 -> { /* drop entire entry */ }
                        1 -> {
                            obj.entries["backend"] = remaining.first()
                            val autosel = (obj.entries["autosel"] as? JVal.JNum)?.toIntOrNull()
                            if (autosel != null && autosel > 1) {
                                obj.entries["autosel"] = JVal.JNum("1")
                            }
                            kept.add(obj)
                        }
                        else -> {
                            obj.entries["backend"] = JVal.JArr(remaining.toMutableList())
                            val autosel = (obj.entries["autosel"] as? JVal.JNum)?.toIntOrNull()
                            if (autosel != null && autosel > remaining.size) {
                                obj.entries["autosel"] = JVal.JNum("1")
                            }
                            kept.add(obj)
                        }
                    }
                }
                else -> kept.add(obj)
            }
        }

        if (kept.isEmpty()) {
            root.entries.remove("persistence")
        } else {
            root.entries["persistence"] = JVal.JArr(kept)
        }
        return format(root)
    }

    /**
     * Merges the `control` array from [controlJson] into [existingJson] while
     * preserving `persistence`, `theme`, and all other Ventoy plugin keys.
     */
    fun mergeControl(existingJson: String?, controlJson: String): String {
        val controlRoot = parseRootObject(controlJson)
        val controlVal = controlRoot.entries["control"]
        if (existingJson.isNullOrBlank()) {
            return format(controlRoot)
        }
        val root = runCatching { parseRootObject(existingJson) }.getOrElse {
            return format(controlRoot)
        }
        if (controlVal != null) {
            root.entries["control"] = controlVal
        }
        return format(root)
    }
}

enum class VentoyPersistPhase {
    FORMATTING_EXT4,
    WRITING_TO_USB,
    UPDATING_JSON
}

object VentoyPersistenceEngine {
    const val PERSISTENCE_DIR = "/persistence"
    const val VENTOY_DIR = "/ventoy"
    const val VENTOY_JSON_PATH = "/ventoy/ventoy.json"
    const val PERSISTENCE_CONF_NAME = "persistence.conf"
    const val PERSISTENCE_CONF_CONTENT = "/ union\n"

    const val MIN_SIZE_BYTES = 16L * 1024L * 1024L // 16 MiB
    const val MAX_SIZE_BYTES = 64L * 1024L * 1024L * 1024L // 64 GiB
    const val FAT32_MAX_FILE_BYTES = (1L shl 32) - 1L // 4 GiB - 1 byte
    const val FAT32_SAFE_MAX_MB = 4095L

    private const val MAX_SCAN_DEPTH = 6
    private const val MAX_ISO_RESULTS = 200
    private val SKIP_DIRS = setOf("ventoy", "persistence", "system volume information", "\$recycle.bin", "lost+found")

    fun buildFallbackPartition(info: VentoyDiskInfo): UsbPartitionInfo {
        val fsLabel = info.part1Fs ?: "exFAT"
        val fsType = when {
            fsLabel.equals("NTFS", true) -> UsbFsType.NTFS
            fsLabel.equals("ext4", true) -> UsbFsType.EXT4
            else -> UsbFsType.FAT_EXFAT
        }
        return UsbPartitionInfo(
            index = 1,
            startLba = info.part1StartLba,
            sectorCount = info.part1SectorCount,
            fsType = fsType,
            fsLabel = fsLabel,
            volumeLabel = "Ventoy",
            scheme = info.scheme.name
        )
    }

    fun resolvePartition(device: RawBlockDevice, info: VentoyDiskInfo): UsbPartitionInfo {
        val parts = PartitionScanner.scan(device)
        return parts.firstOrNull { it.startLba == info.part1StartLba && it.isSupported }
            ?: throw IOException("Partisi utama Ventoy tidak ditemukan atau filesystem tidak didukung.")
    }

    fun isFat32(partition: UsbPartitionInfo): Boolean =
        partition.fsLabel.equals("FAT32", ignoreCase = true)

    fun sanitizeDatFileName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        val replaced = base.replace(Regex("[^A-Za-z0-9._ -]"), "_")
            .replace(Regex("\\s+"), "_")
            .replace(Regex("_+"), "_")
            .trim('.', '_', ' ')
        if (replaced.isEmpty()) return "persistence.dat"
        return if (replaced.lowercase(Locale.US).endsWith(".dat")) {
            replaced
        } else {
            "$replaced.dat"
        }
    }

    fun suggestDatFileName(imagePath: String?, preset: VentoyPersistencePreset): String {
        if (imagePath.isNullOrBlank()) return preset.defaultFileName
        val base = imagePath.substringAfterLast('/').trim()
        val lower = base.lowercase(Locale.US)
        val stem = when {
            lower.endsWith(".iso") -> base.dropLast(4)
            lower.endsWith(".img") -> base.dropLast(4)
            else -> base
        }
        return sanitizeDatFileName("$stem.dat")
    }

    fun validateRequest(
        request: VentoyPersistenceRequest,
        partition: UsbPartitionInfo,
        freeBytes: Long? = null
    ): String? {
        val name = sanitizeDatFileName(request.fileName)
        if (name.length <= 4 || name == ".dat") {
            return "Nama file .dat tidak valid."
        }
        if (request.sizeBytes < MIN_SIZE_BYTES) {
            return "Ukuran minimal adalah ${Formatters.formatBytes(MIN_SIZE_BYTES)}."
        }
        if (request.sizeBytes > MAX_SIZE_BYTES) {
            return "Ukuran maksimal adalah ${Formatters.formatBytes(MAX_SIZE_BYTES)}."
        }
        if (isFat32(partition) && request.sizeBytes > FAT32_MAX_FILE_BYTES) {
            return "Partisi FAT32 hanya mendukung file maksimal 4095 MB (kurang dari 4 GB). Gunakan exFAT/NTFS/ext4 untuk ukuran lebih besar."
        }
        val label = request.volumeLabel.trim()
        if (label.isEmpty()) {
            return "Label volume ext4 tidak boleh kosong."
        }
        if (label.toByteArray(Charsets.UTF_8).size > 16) {
            return "Label volume ext4 maksimal 16 karakter."
        }
        if (freeBytes != null && freeBytes > 0L && request.sizeBytes > freeBytes) {
            return "Ruang kosong di USB tidak cukup (butuh ${Formatters.formatBytes(request.sizeBytes)}, tersedia ${Formatters.formatBytes(freeBytes)})."
        }
        return null
    }

    suspend fun readVentoyJson(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        logger: (String) -> Unit = {}
    ): String? {
        coroutineContext.ensureActive()
        return runCatching {
            val baos = ByteArrayOutputStream()
            UsbFileManager.exportFile(device, partition, VENTOY_JSON_PATH, baos, logger)
            baos.toString(Charsets.UTF_8.name())
        }.getOrNull()
    }

    suspend fun writeVentoyJson(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        jsonContent: String,
        logger: (String) -> Unit = {}
    ) {
        coroutineContext.ensureActive()
        runCatching { UsbFileManager.createDirectory(device, partition, VENTOY_DIR, logger) }
        val bytes = jsonContent.toByteArray(Charsets.UTF_8)
        val memSrc = object : ImageSource {
            override val displayName: String = "ventoy.json"
            override val sizeBytes: Long = bytes.size.toLong()
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                if (position >= sizeBytes) return -1
                val n = minOf(length, bytes.size - position.toInt())
                bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
                return n
            }
            override fun close() {}
        }
        UsbFileManager.importFile(device, partition, VENTOY_JSON_PATH, memSrc, logger)
    }

    suspend fun scan(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        logger: (String) -> Unit = {}
    ): VentoyPersistenceScanResult {
        coroutineContext.ensureActive()
        val rootListing = UsbFileManager.listDirectory(device, partition, "/", logger)
        val isoPaths = mutableListOf<String>()

        suspend fun walk(dirPath: String, entries: List<UsbFsEntry>, depth: Int) {
            if (isoPaths.size >= MAX_ISO_RESULTS) return
            for (entry in entries) {
                coroutineContext.ensureActive()
                if (entry.isDirectory) {
                    val lower = entry.name.lowercase(Locale.US)
                    if (depth < MAX_SCAN_DEPTH && lower !in SKIP_DIRS && !entry.name.startsWith(".")) {
                        val subPath = UsbFileManager.joinPath(dirPath, entry.name)
                        val sub = runCatching { UsbFileManager.listDirectory(device, partition, subPath, logger) }.getOrNull()
                        if (sub != null) {
                            walk(subPath, sub.entries, depth + 1)
                        }
                    }
                } else {
                    val lower = entry.name.lowercase(Locale.US)
                    if (lower.endsWith(".iso") || lower.endsWith(".img")) {
                        isoPaths.add(UsbFileManager.joinPath(dirPath, entry.name))
                        if (isoPaths.size >= MAX_ISO_RESULTS) return
                    }
                }
            }
        }
        walk("/", rootListing.entries, 0)
        isoPaths.sortWith(String.CASE_INSENSITIVE_ORDER)

        val datFiles = runCatching {
            UsbFileManager.listDirectory(device, partition, PERSISTENCE_DIR, logger).entries
                .filter { !it.isDirectory && it.name.lowercase(Locale.US).endsWith(".dat") }
                .map { VentoyDatFile(it.name, UsbFileManager.joinPath(PERSISTENCE_DIR, it.name), it.sizeBytes) }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        }.getOrDefault(emptyList())

        val existingJson = readVentoyJson(device, partition, logger)
        val links = VentoyPersistenceJson.extractLinks(existingJson)

        return VentoyPersistenceScanResult(
            partition = partition,
            totalBytes = rootListing.totalBytes,
            freeBytes = rootListing.freeBytes,
            isoPaths = isoPaths,
            datFiles = datFiles,
            links = links,
            hasExistingJson = existingJson != null
        )
    }

    private fun randomUuidBytes(): ByteArray {
        val uuid = UUID.randomUUID()
        val bb = ByteBuffer.allocate(16)
        bb.putLong(uuid.mostSignificantBits)
        bb.putLong(uuid.leastSignificantBits)
        return bb.array()
    }

    /**
     * Formats an ext4 persistence image inside a compact sparse temp file in
     * [cacheDir], streams it to `/persistence/<fileName>` on [partition], and
     * optionally updates `/ventoy/ventoy.json` preserving all existing entries.
     */
    suspend fun createPersistence(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        request: VentoyPersistenceRequest,
        cacheDir: File,
        logger: (String) -> Unit = {},
        onPhase: (VentoyPersistPhase, String) -> Unit = { _, _ -> },
        onWriteProgress: (Long) -> Unit = {}
    ): String {
        coroutineContext.ensureActive()
        if (!NativeBridge.isLoaded) {
            throw IOException("Engine filesystem native tidak tersedia: ${NativeBridge.loadError ?: "library tidak dimuat"}")
        }

        val rootListing = UsbFileManager.listDirectory(device, partition, "/", logger)
        val fileName = sanitizeDatFileName(request.fileName)
        val destPath = UsbFileManager.joinPath(PERSISTENCE_DIR, fileName)
        val cleanLabel = request.volumeLabel.trim()

        val existingDat = runCatching {
            UsbFileManager.listDirectory(device, partition, PERSISTENCE_DIR, logger).entries
                .firstOrNull { !it.isDirectory && it.name.equals(fileName, ignoreCase = true) }
        }.getOrNull()

        if (existingDat != null && !request.overwriteExisting) {
            throw IOException("File '$destPath' sudah ada. Centang \"Timpa jika sudah ada\" atau gunakan nama lain.")
        }

        val effectiveFree = if (existingDat != null && rootListing.totalBytes > 0L) {
            rootListing.freeBytes + existingDat.sizeBytes
        } else {
            rootListing.freeBytes
        }
        val err = validateRequest(
            request = request.copy(fileName = fileName, volumeLabel = cleanLabel),
            partition = partition,
            freeBytes = if (rootListing.totalBytes > 0L) effectiveFree else null
        )
        if (err != null) throw IOException(err)

        val sectorCount = request.sizeBytes / CompactSparseImage.SECTOR_SIZE.toLong()
        val alignedSize = sectorCount * CompactSparseImage.SECTOR_SIZE.toLong()
        val job = coroutineContext[Job]

        logger("PERSIST: Memformat image ext4 virtual '$fileName' (${Formatters.formatBytes(alignedSize)}, label='$cleanLabel', conf=${request.createPersistenceConf})...")
        onPhase(VentoyPersistPhase.FORMATTING_EXT4, "Memformat ext4 ($cleanLabel)...")

        CompactSparseImage(alignedSize, cacheDir).use { sparse ->
            val cb = NativeBlockCallback.forVirtualIo(
                readFn = { lba, count, buf -> sparse.readSectors(lba, count, buf) },
                writeFn = { lba, count, buf -> sparse.writeSectors(lba, count, buf) },
                syncFn = { sparse.sync() },
                isCancelledFn = { job?.isActive == false },
                onLogFn = logger
            )
            val initName = if (request.createPersistenceConf) PERSISTENCE_CONF_NAME else null
            val initBytes = if (request.createPersistenceConf) PERSISTENCE_CONF_CONTENT.toByteArray(Charsets.US_ASCII) else null

            val rc = NativeBridge.nativeFormatExt4(
                blockSize = CompactSparseImage.SECTOR_SIZE,
                partStartLba = 0L,
                partSectorCount = sectorCount,
                fsBlockSize = 4096,
                volumeLabel = cleanLabel,
                uuidBytes = randomUuidBytes(),
                initialFileName = initName,
                initialFileContent = initBytes,
                callback = cb
            )
            if (rc == -99 || job?.isActive == false) {
                throw CancellationException("Pembuatan file persistensi dibatalkan.")
            }
            if (rc != 0) {
                val detail = cb.lastError?.message?.let { " ($it)" } ?: ""
                throw IOException("Gagal memformat ext4 untuk '$fileName' (kode=$rc)$detail", cb.lastError)
            }
            sparse.sync()
            logger("PERSIST: Format ext4 selesai (cache sementara: ${Formatters.formatBytes(sparse.backingFileBytes)}, ${sparse.allocatedPageCount} halaman aktif).")

            coroutineContext.ensureActive()
            runCatching { UsbFileManager.createDirectory(device, partition, PERSISTENCE_DIR, logger) }

            onPhase(VentoyPersistPhase.WRITING_TO_USB, "Menulis $destPath ke USB...")
            logger("PERSIST: Menulis streaming '$destPath' (${Formatters.formatBytes(alignedSize)}) ke partisi ${partition.fsLabel}...")
            val reader = sparse.openSequentialReader()
            val written = UsbFileManager.importStream(
                device = device,
                partition = partition,
                destPath = destPath,
                readChunk = reader,
                logger = logger,
                onProgress = onWriteProgress
            )
            if (written != alignedSize) {
                throw IOException("Ukuran tertulis tidak cocok ($written / $alignedSize byte).")
            }
        }

        val targetIso = request.imagePath?.trim()?.takeIf { it.isNotEmpty() }
        if (targetIso != null) {
            onPhase(VentoyPersistPhase.UPDATING_JSON, "Memperbarui /ventoy/ventoy.json...")
            val existingJson = readVentoyJson(device, partition, logger)
            val updated = VentoyPersistenceJson.upsertLink(existingJson, targetIso, destPath, request.autoSelect)
            writeVentoyJson(device, partition, updated, logger)
            logger("PERSIST: Menautkan '$targetIso' -> '$destPath' di $VENTOY_JSON_PATH (autosel=${request.autoSelect}).")
        }

        return destPath
    }

    suspend fun relinkDat(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        backendPath: String,
        oldImagePath: String?,
        newImagePath: String,
        autoSelect: Boolean,
        logger: (String) -> Unit = {}
    ) {
        coroutineContext.ensureActive()
        val existingJson = readVentoyJson(device, partition, logger)
        val updated = VentoyPersistenceJson.relinkBackend(existingJson, oldImagePath, newImagePath, backendPath, autoSelect)
        writeVentoyJson(device, partition, updated, logger)
        logger("PERSIST: Menautkan ulang '$backendPath' -> '$newImagePath'.")
    }

    suspend fun unlinkDat(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        backendPath: String,
        imagePath: String?,
        logger: (String) -> Unit = {}
    ) {
        coroutineContext.ensureActive()
        val existingJson = readVentoyJson(device, partition, logger) ?: return
        val updated = VentoyPersistenceJson.removeLink(existingJson, imagePath, backendPath)
        writeVentoyJson(device, partition, updated, logger)
        logger("PERSIST: Melepas tautan '$backendPath' dari ${imagePath ?: "semua ISO"}.")
    }

    suspend fun deleteDatFile(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        backendPath: String,
        logger: (String) -> Unit = {}
    ) {
        coroutineContext.ensureActive()
        UsbFileManager.deletePath(device, partition, backendPath, logger)
        val existingJson = readVentoyJson(device, partition, logger)
        if (existingJson != null) {
            val updated = VentoyPersistenceJson.removeLink(existingJson, null, backendPath)
            writeVentoyJson(device, partition, updated, logger)
        }
        logger("PERSIST: Menghapus '$backendPath' dan membersihkan tautan di $VENTOY_JSON_PATH.")
    }
}
