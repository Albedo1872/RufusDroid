package com.rufusdroid.app.engine

import android.content.res.AssetManager
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.Properties

data class VentoyAssetMeta(
    val version: String,
    val part2Sectors: Long,
    val coreMbrSectors: Int,
    val coreGptSectors: Int,
    val coreMbrStartLba: Long,
    val coreGptStartLba: Long,
    val mbrGuidOffset: Int,
    val mbrGuidLen: Int,
    val gptGuidOffset: Int,
    val gptGuidLen: Int,
    val mbrPart1BootFlag: Byte,
    val mbrPart2BootFlag: Byte,
    val mbrPart2Type: Byte,
    val gptPmbrBootFlag: Byte,
    val gptPart1TypeGuid: ByteArray,
    val gptPart1Attrs: Long,
    val gptPart2TypeGuid: ByteArray,
    val gptPart2Attrs: Long,
    val nosbSupported: Boolean,
    val nosbPatchSectors: Int,
    val sbBootx64Crc32: Long,
    val nosbBootx64Crc32: Long
) {
    companion object {
        fun parse(stream: InputStream): VentoyAssetMeta {
            val props = Properties()
            stream.use { props.load(it) }
            fun str(k: String, def: String = ""): String = props.getProperty(k, def).trim()
            fun int(k: String, def: Int = 0): Int = str(k).toIntOrNull() ?: def
            fun long(k: String, def: Long = 0L): Long = str(k).toLongOrNull() ?: def
            fun ulong(k: String, def: Long = 0L): Long {
                val s = str(k)
                if (s.isEmpty()) return def
                return runCatching { java.lang.Long.parseUnsignedLong(s) }.getOrDefault(def)
            }
            fun hexGuid(k: String, fallback: ByteArray): ByteArray {
                val s = str(k)
                if (s.length != 32) return fallback
                return ByteArray(16) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
            }

            return VentoyAssetMeta(
                version = str("version", "unknown"),
                part2Sectors = long("part2_sectors", 65536L),
                coreMbrSectors = int("core_mbr_sectors", int("core_sectors", 2047)),
                coreGptSectors = int("core_gpt_sectors", minOf(int("core_sectors", 2014), 2014)),
                coreMbrStartLba = long("core_mbr_start_lba", 1L),
                coreGptStartLba = long("core_gpt_start_lba", 34L),
                mbrGuidOffset = int("mbr_guid_offset", 0),
                mbrGuidLen = int("mbr_guid_len", 0),
                gptGuidOffset = int("gpt_guid_offset", 0),
                gptGuidLen = int("gpt_guid_len", 0),
                mbrPart1BootFlag = int("mbr_part1_bootflag", 0x80).toByte(),
                mbrPart2BootFlag = int("mbr_part2_bootflag", 0x00).toByte(),
                mbrPart2Type = int("mbr_part2_type", 0xEF).toByte(),
                gptPmbrBootFlag = int("gpt_pmbr_bootflag", 0x00).toByte(),
                gptPart1TypeGuid = hexGuid("gpt_part1_type_guid", PartitionTableWriter.GPT_TYPE_BASIC_DATA),
                gptPart1Attrs = ulong("gpt_part1_attrs", 0L),
                gptPart2TypeGuid = hexGuid("gpt_part2_type_guid", PartitionTableWriter.GPT_TYPE_BASIC_DATA),
                gptPart2Attrs = ulong("gpt_part2_attrs", 0L),
                nosbSupported = str("nosb_supported") == "true",
                nosbPatchSectors = int("nosb_patch_sectors", 0),
                sbBootx64Crc32 = ulong("sb_bootx64_crc32", 0L),
                nosbBootx64Crc32 = ulong("nosb_bootx64_crc32", 0L)
            )
        }
    }
}

interface VentoyAssetProvider {
    fun loadMeta(): VentoyAssetMeta?
    fun open(name: String): InputStream
    fun exists(name: String): Boolean
}

class AndroidVentoyAssetProvider(private val assets: AssetManager) : VentoyAssetProvider {
    private val prefix = "ventoy/"

    override fun loadMeta(): VentoyAssetMeta? {
        return runCatching { VentoyAssetMeta.parse(assets.open("${prefix}meta.properties")) }.getOrNull()
    }

    override fun open(name: String): InputStream = assets.open(prefix + name)

    override fun exists(name: String): Boolean {
        return runCatching { assets.open(prefix + name).use { true } }.getOrDefault(false)
    }
}

class FileVentoyAssetProvider(private val dir: File) : VentoyAssetProvider {
    override fun loadMeta(): VentoyAssetMeta? {
        val f = File(dir, "meta.properties")
        if (!f.exists()) return null
        return runCatching { VentoyAssetMeta.parse(FileInputStream(f)) }.getOrNull()
    }

    override fun open(name: String): InputStream = FileInputStream(File(dir, name))

    override fun exists(name: String): Boolean = File(dir, name).exists()
}

data class VentoyDiskInfo(
    val version: String,
    val scheme: PartitionScheme,
    val secureBoot: Boolean?,
    val part1StartLba: Long,
    val part1SectorCount: Long,
    val part1Fs: String?,
    val part2StartLba: Long,
    val part2SectorCount: Long
) {
    val summaryBadge: String
        get() {
            val sb = when (secureBoot) {
                true -> "SB ON"
                false -> "SB OFF"
                null -> "SB ?"
            }
            val fs = part1Fs ?: "?"
            return "Ventoy v$version · ${scheme.name} · $fs · $sb"
        }
}

enum class VentoyOperation(val label: String) {
    INSTALL("Instal"),
    UPDATE("Perbarui"),
    CLEAN("Bersihkan")
}

data class VentoyRequest(
    val operation: VentoyOperation = VentoyOperation.INSTALL,
    val scheme: PartitionScheme = PartitionScheme.MBR,
    val filesystem: TargetFilesystem = TargetFilesystem.EXFAT,
    val clusterSizeBytes: Int = 0, // 0 = auto
    val secureBoot: Boolean = true,
    val align4k: Boolean = true
)

data class VentoyConfig(
    val win11BypassCheck: Boolean = true,
    val win11BypassNro: Boolean = true,
    val menuTimeoutSeconds: Int = 0, // 0 = disabled
    val displayMode: String = "GUI", // "GUI" or "CLI"
    val treeViewMode: Boolean = false,
    val sortCaseSensitive: Boolean = false
) {
    fun toJson(): String {
        val entries = mutableListOf<Pair<String, String>>()
        entries += "VTOY_WIN11_BYPASS_CHECK" to if (win11BypassCheck) "1" else "0"
        entries += "VTOY_WIN11_BYPASS_NRO" to if (win11BypassNro) "1" else "0"
        if (menuTimeoutSeconds > 0) {
            entries += "VTOY_MENU_TIMEOUT" to menuTimeoutSeconds.toString()
        }
        if (displayMode != "GUI") {
            entries += "VTOY_DISPLAY_MODE" to displayMode
        }
        if (treeViewMode) {
            entries += "VTOY_TREE_VIEW_MENU_STYLE" to "1"
        }
        if (sortCaseSensitive) {
            entries += "VTOY_SORT_CASE_SENSITIVE" to "1"
        }

        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("    \"control\": [\n")
        entries.forEachIndexed { idx, (k, v) ->
            val comma = if (idx + 1 < entries.size) "," else ""
            sb.append("        { \"$k\": \"$v\" }$comma\n")
        }
        sb.append("    ]\n")
        sb.append("}\n")
        return sb.toString()
    }
}
