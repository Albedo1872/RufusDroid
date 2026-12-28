package com.awan.sektor.ipc

import android.os.Bundle
import com.awan.sektor.engine.PartitionScheme
import com.awan.sektor.engine.UsbDirListing
import com.awan.sektor.engine.UsbFsEntry
import com.awan.sektor.engine.UsbFsType
import com.awan.sektor.engine.UsbPartitionInfo
import com.awan.sektor.engine.VentoyConfigScanResult
import com.awan.sektor.engine.VentoyControlConfig
import com.awan.sektor.engine.VentoyDatFile
import com.awan.sektor.engine.VentoyDiskInfo
import com.awan.sektor.engine.VentoyHubConfig
import com.awan.sektor.engine.VentoyInstalledTheme
import com.awan.sektor.engine.VentoyMenuAlias
import com.awan.sektor.engine.VentoyMenuTip
import com.awan.sektor.engine.VentoyPersistenceLink
import com.awan.sektor.engine.VentoyPersistenceScanResult
import com.awan.sektor.engine.VentoyThemeConfig
import com.awan.sektor.service.FlashStatus
import com.awan.sektor.service.FlashUiState
import com.awan.sektor.usb.UsbProbeState
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal object UsbIpc {
    const val MSG_SUBSCRIBE = 1
    const val MSG_UNSUBSCRIBE = 2
    const val MSG_REQUEST = 3
    const val MSG_CLEAR_LOGS = 4
    const val MSG_REVOKE_PROVIDER_DEVICE = 5

    const val MSG_RESPONSE = 100
    const val MSG_NATIVE_INFO = 101
    const val MSG_FLASH_STATE = 102
    const val MSG_LOG_APPEND = 103
    const val MSG_PROBE_STATE = 104
    const val MSG_FS_REFRESH = 105
    const val MSG_LOGS_CLEARED = 106

    const val KEY_OP = "op"
    const val KEY_JSON = "json"
    const val KEY_JSON_FILE = "json_file"
    const val KEY_ERROR = "error"
    const val KEY_PFD = "pfd"
    const val KEY_LINES = "lines"
    const val KEY_LOG_SEQ = "log_seq"
    const val KEY_LAST_SEQ = "last_seq"
    const val KEY_BOOT_ID = "boot_id"

    const val OP_FS_SCAN = "fs_scan"
    const val OP_FS_LIST = "fs_list"
    const val OP_FS_MKDIR = "fs_mkdir"
    const val OP_FS_RENAME = "fs_rename"
    const val OP_FS_DELETE_MULTI = "fs_delete_multi"
    const val OP_FS_MOVE_MULTI = "fs_move_multi"
    const val OP_REGISTER_OPEN_FILE = "register_open_file"
    const val OP_VP_SCAN = "vp_scan"
    const val OP_VP_RELINK = "vp_relink"
    const val OP_VP_UNLINK = "vp_unlink"
    const val OP_VP_DELETE = "vp_delete"
    const val OP_VC_SCAN = "vc_scan"
    const val OP_VC_SAVE_STRUCTURED = "vc_save_structured"
    const val OP_VC_SAVE_RAW = "vc_save_raw"
    const val OP_VC_INSTALL_PRESET = "vc_install_preset"
    const val OP_VC_SET_WALLPAPER = "vc_set_wallpaper"
    const val OP_VC_DELETE_THEME = "vc_delete_theme"
}

internal object UsbIpcCodec {
    private const val SPILL_THRESHOLD_BYTES = 200_000
    private const val SPILL_DIR_NAME = "ipc_spill"

    fun writePayload(bundle: Bundle, cacheDir: File, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        if (bytes.size > SPILL_THRESHOLD_BYTES) {
            val dir = File(cacheDir, SPILL_DIR_NAME).apply { mkdirs() }
            val file = File(dir, "msg-${UUID.randomUUID()}.json")
            file.writeBytes(bytes)
            bundle.putString(UsbIpc.KEY_JSON_FILE, file.absolutePath)
        } else {
            bundle.putString(UsbIpc.KEY_JSON, json)
        }
    }

    fun readPayload(bundle: Bundle): String {
        val path = bundle.getString(UsbIpc.KEY_JSON_FILE)
        if (!path.isNullOrEmpty()) {
            val file = File(path)
            return try {
                if (file.exists()) file.readText(Charsets.UTF_8) else "{}"
            } finally {
                runCatching { file.delete() }
            }
        }
        return bundle.getString(UsbIpc.KEY_JSON) ?: "{}"
    }

    fun cleanupOldSpillFiles(cacheDir: File) {
        runCatching {
            val dir = File(cacheDir, SPILL_DIR_NAME)
            if (!dir.isDirectory) return
            val cutoff = System.currentTimeMillis() - 5L * 60L * 1000L
            dir.listFiles()?.forEach { f ->
                if (f.lastModified() < cutoff) f.delete()
            }
        }
    }

    private fun JSONObject.strOrNull(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key)

    private fun JSONObject.intOrNull(key: String): Int? =
        if (!has(key) || isNull(key)) null else optInt(key)

    private fun JSONObject.boolOrNull(key: String): Boolean? =
        if (!has(key) || isNull(key)) null else optBoolean(key)

    private fun JSONObject.floatOrNull(key: String): Float? =
        if (!has(key) || isNull(key)) null else optDouble(key).toFloat()

    private fun JSONObject.putNullable(key: String, value: Any?): JSONObject {
        put(key, value ?: JSONObject.NULL)
        return this
    }

    fun encodeFlashState(s: FlashUiState): String = JSONObject().apply {
        put("status", s.status.name)
        put("bytesProcessed", s.bytesProcessed)
        put("totalBytes", s.totalBytes)
        put("isoTotalBytes", s.isoTotalBytes)
        putNullable("customFraction", s.customFraction?.toDouble())
        put("speedMBps", s.speedMBps)
        put("averageSpeedMBps", s.averageSpeedMBps)
        put("etaSeconds", s.etaSeconds)
        put("elapsedSeconds", s.elapsedSeconds)
        putNullable("doneSummary", s.doneSummary)
        put("message", s.message)
        putNullable("errorMessage", s.errorMessage)
    }.toString()

    fun decodeFlashState(raw: String): FlashUiState {
        val o = JSONObject(raw)
        val status = runCatching { FlashStatus.valueOf(o.optString("status", "IDLE")) }
            .getOrDefault(FlashStatus.IDLE)
        return FlashUiState(
            status = status,
            bytesProcessed = o.optLong("bytesProcessed", 0L),
            totalBytes = o.optLong("totalBytes", 0L),
            isoTotalBytes = o.optLong("isoTotalBytes", 0L),
            customFraction = o.floatOrNull("customFraction"),
            speedMBps = o.optDouble("speedMBps", 0.0),
            averageSpeedMBps = o.optDouble("averageSpeedMBps", 0.0),
            etaSeconds = o.optLong("etaSeconds", 0L),
            elapsedSeconds = o.optLong("elapsedSeconds", 0L),
            doneSummary = o.strOrNull("doneSummary"),
            message = o.optString("message", ""),
            errorMessage = o.strOrNull("errorMessage")
        )
    }

    fun encodeVentoyDiskInfo(v: VentoyDiskInfo): JSONObject = JSONObject().apply {
        put("version", v.version)
        put("scheme", v.scheme.name)
        putNullable("secureBoot", v.secureBoot)
        put("part1StartLba", v.part1StartLba)
        put("part1SectorCount", v.part1SectorCount)
        putNullable("part1Fs", v.part1Fs)
        put("part2StartLba", v.part2StartLba)
        put("part2SectorCount", v.part2SectorCount)
    }

    fun decodeVentoyDiskInfo(o: JSONObject): VentoyDiskInfo = VentoyDiskInfo(
        version = o.optString("version", ""),
        scheme = runCatching { PartitionScheme.valueOf(o.optString("scheme", "MBR")) }
            .getOrDefault(PartitionScheme.MBR),
        secureBoot = o.boolOrNull("secureBoot"),
        part1StartLba = o.optLong("part1StartLba", 0L),
        part1SectorCount = o.optLong("part1SectorCount", 0L),
        part1Fs = o.strOrNull("part1Fs"),
        part2StartLba = o.optLong("part2StartLba", 0L),
        part2SectorCount = o.optLong("part2SectorCount", 0L)
    )

    fun encodeProbeState(p: UsbProbeState): String = JSONObject().apply {
        when (p) {
            UsbProbeState.Idle -> put("type", "IDLE")
            UsbProbeState.Probing -> put("type", "PROBING")
            UsbProbeState.Ejecting -> put("type", "EJECTING")
            UsbProbeState.Ejected -> put("type", "EJECTED")
            is UsbProbeState.Ready -> {
                put("type", "READY")
                put("vendor", p.vendor)
                put("product", p.product)
                put("blockSize", p.blockSize)
                put("blockCount", p.blockCount)
                put("capacityBytes", p.capacityBytes)
                putNullable("ventoyInfo", p.ventoyInfo?.let { encodeVentoyDiskInfo(it) })
            }
            is UsbProbeState.Error -> {
                put("type", "ERROR")
                put("reason", p.reason)
            }
        }
    }.toString()

    fun decodeProbeState(raw: String): UsbProbeState {
        val o = JSONObject(raw)
        return when (o.optString("type")) {
            "PROBING" -> UsbProbeState.Probing
            "EJECTING" -> UsbProbeState.Ejecting
            "EJECTED" -> UsbProbeState.Ejected
            "READY" -> UsbProbeState.Ready(
                vendor = o.optString("vendor", ""),
                product = o.optString("product", ""),
                blockSize = o.optInt("blockSize", 512),
                blockCount = o.optLong("blockCount", 0L),
                capacityBytes = o.optLong("capacityBytes", 0L),
                ventoyInfo = o.optJSONObject("ventoyInfo")?.let { decodeVentoyDiskInfo(it) }
            )
            "ERROR" -> UsbProbeState.Error(o.optString("reason", ""))
            else -> UsbProbeState.Idle
        }
    }

    fun encodePartition(p: UsbPartitionInfo): JSONObject = JSONObject().apply {
        put("index", p.index)
        put("startLba", p.startLba)
        put("sectorCount", p.sectorCount)
        put("fsType", p.fsType.code)
        put("fsLabel", p.fsLabel)
        put("volumeLabel", p.volumeLabel)
        put("scheme", p.scheme)
    }

    fun decodePartition(o: JSONObject): UsbPartitionInfo = UsbPartitionInfo(
        index = o.optInt("index", 0),
        startLba = o.optLong("startLba", 0L),
        sectorCount = o.optLong("sectorCount", 0L),
        fsType = UsbFsType.fromCode(o.optInt("fsType", 0)),
        fsLabel = o.optString("fsLabel", ""),
        volumeLabel = o.optString("volumeLabel", ""),
        scheme = o.optString("scheme", "")
    )

    fun encodeEntry(e: UsbFsEntry): JSONObject = JSONObject().apply {
        put("name", e.name)
        put("isDirectory", e.isDirectory)
        put("sizeBytes", e.sizeBytes)
    }

    fun decodeEntry(o: JSONObject): UsbFsEntry = UsbFsEntry(
        name = o.optString("name", ""),
        isDirectory = o.optBoolean("isDirectory", false),
        sizeBytes = o.optLong("sizeBytes", 0L)
    )

    fun encodeListing(l: UsbDirListing): JSONObject = JSONObject().apply {
        put("entries", JSONArray().apply { l.entries.forEach { put(encodeEntry(it)) } })
        put("totalBytes", l.totalBytes)
        put("freeBytes", l.freeBytes)
        put("volumeLabel", l.volumeLabel)
    }

    fun decodeListing(o: JSONObject): UsbDirListing {
        val arr = o.optJSONArray("entries") ?: JSONArray()
        val entries = ArrayList<UsbFsEntry>(arr.length())
        for (i in 0 until arr.length()) {
            entries.add(decodeEntry(arr.getJSONObject(i)))
        }
        return UsbDirListing(
            entries = entries,
            totalBytes = o.optLong("totalBytes", 0L),
            freeBytes = o.optLong("freeBytes", 0L),
            volumeLabel = o.optString("volumeLabel", "")
        )
    }

    fun encodeStringList(list: List<String>): JSONArray = JSONArray().apply {
        list.forEach { put(it) }
    }

    fun decodeStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) out.add(arr.optString(i, ""))
        return out
    }

    fun encodePersistenceScan(r: VentoyPersistenceScanResult): JSONObject = JSONObject().apply {
        put("partition", encodePartition(r.partition))
        put("totalBytes", r.totalBytes)
        put("freeBytes", r.freeBytes)
        put("isoPaths", encodeStringList(r.isoPaths))
        put("datFiles", JSONArray().apply {
            r.datFiles.forEach { d ->
                put(JSONObject().apply {
                    put("name", d.name)
                    put("path", d.path)
                    put("sizeBytes", d.sizeBytes)
                })
            }
        })
        put("links", JSONArray().apply {
            r.links.forEach { l ->
                put(JSONObject().apply {
                    put("imagePath", l.imagePath)
                    put("backendPath", l.backendPath)
                    putNullable("autosel", l.autosel)
                })
            }
        })
        put("hasExistingJson", r.hasExistingJson)
    }

    fun decodePersistenceScan(o: JSONObject): VentoyPersistenceScanResult {
        val datArr = o.optJSONArray("datFiles") ?: JSONArray()
        val dats = ArrayList<VentoyDatFile>(datArr.length())
        for (i in 0 until datArr.length()) {
            val d = datArr.getJSONObject(i)
            dats.add(VentoyDatFile(d.optString("name"), d.optString("path"), d.optLong("sizeBytes")))
        }
        val linkArr = o.optJSONArray("links") ?: JSONArray()
        val links = ArrayList<VentoyPersistenceLink>(linkArr.length())
        for (i in 0 until linkArr.length()) {
            val l = linkArr.getJSONObject(i)
            links.add(VentoyPersistenceLink(l.optString("imagePath"), l.optString("backendPath"), l.intOrNull("autosel")))
        }
        return VentoyPersistenceScanResult(
            partition = decodePartition(o.getJSONObject("partition")),
            totalBytes = o.optLong("totalBytes", 0L),
            freeBytes = o.optLong("freeBytes", 0L),
            isoPaths = decodeStringList(o.optJSONArray("isoPaths")),
            datFiles = dats,
            links = links,
            hasExistingJson = o.optBoolean("hasExistingJson", false)
        )
    }

    fun encodeHubConfig(c: VentoyHubConfig): JSONObject = JSONObject().apply {
        put("control", JSONObject().apply {
            put("win11BypassCheck", c.control.win11BypassCheck)
            put("win11BypassNro", c.control.win11BypassNro)
            put("linuxRemount", c.control.linuxRemount)
            put("secondaryBootMenu", c.control.secondaryBootMenu)
            put("menuTimeoutSeconds", c.control.menuTimeoutSeconds)
            put("defaultImage", c.control.defaultImage)
            put("defaultSearchRoot", c.control.defaultSearchRoot)
            put("maxSearchLevel", c.control.maxSearchLevel)
            put("keyboardLayout", c.control.keyboardLayout)
            put("treeViewMode", c.control.treeViewMode)
            put("sortCaseSensitive", c.control.sortCaseSensitive)
            put("filterDotUnderscore", c.control.filterDotUnderscore)
        })
        put("theme", JSONObject().apply {
            put("file", c.theme.file)
            put("gfxmode", c.theme.gfxmode)
            put("displayMode", c.theme.displayMode)
            put("ventoyLeft", c.theme.ventoyLeft)
            put("ventoyTop", c.theme.ventoyTop)
            put("ventoyColor", c.theme.ventoyColor)
            put("fonts", encodeStringList(c.theme.fonts))
        })
        put("aliases", JSONArray().apply {
            c.aliases.forEach { a ->
                put(JSONObject().apply { put("image", a.image); put("alias", a.alias) })
            }
        })
        put("tips", JSONArray().apply {
            c.tips.forEach { t ->
                put(JSONObject().apply { put("image", t.image); put("tip", t.tip) })
            }
        })
        put("blacklist", encodeStringList(c.blacklist))
        put("autoMemdisk", encodeStringList(c.autoMemdisk))
    }

    fun decodeHubConfig(o: JSONObject): VentoyHubConfig {
        val co = o.optJSONObject("control") ?: JSONObject()
        val to = o.optJSONObject("theme") ?: JSONObject()
        val aArr = o.optJSONArray("aliases") ?: JSONArray()
        val aliases = ArrayList<VentoyMenuAlias>(aArr.length())
        for (i in 0 until aArr.length()) {
            val a = aArr.getJSONObject(i)
            aliases.add(VentoyMenuAlias(a.optString("image"), a.optString("alias")))
        }
        val tArr = o.optJSONArray("tips") ?: JSONArray()
        val tips = ArrayList<VentoyMenuTip>(tArr.length())
        for (i in 0 until tArr.length()) {
            val t = tArr.getJSONObject(i)
            tips.add(VentoyMenuTip(t.optString("image"), t.optString("tip")))
        }
        return VentoyHubConfig(
            control = VentoyControlConfig(
                win11BypassCheck = co.optBoolean("win11BypassCheck", true),
                win11BypassNro = co.optBoolean("win11BypassNro", true),
                linuxRemount = co.optBoolean("linuxRemount", false),
                secondaryBootMenu = co.optBoolean("secondaryBootMenu", true),
                menuTimeoutSeconds = co.optInt("menuTimeoutSeconds", 0),
                defaultImage = co.optString("defaultImage", ""),
                defaultSearchRoot = co.optString("defaultSearchRoot", ""),
                maxSearchLevel = co.optString("maxSearchLevel", "max"),
                keyboardLayout = co.optString("keyboardLayout", ""),
                treeViewMode = co.optBoolean("treeViewMode", false),
                sortCaseSensitive = co.optBoolean("sortCaseSensitive", false),
                filterDotUnderscore = co.optBoolean("filterDotUnderscore", true)
            ),
            theme = VentoyThemeConfig(
                file = to.optString("file", ""),
                gfxmode = to.optString("gfxmode", "1920x1080"),
                displayMode = to.optString("displayMode", "GUI"),
                ventoyLeft = to.optString("ventoyLeft", ""),
                ventoyTop = to.optString("ventoyTop", ""),
                ventoyColor = to.optString("ventoyColor", ""),
                fonts = decodeStringList(to.optJSONArray("fonts"))
            ),
            aliases = aliases,
            tips = tips,
            blacklist = decodeStringList(o.optJSONArray("blacklist")),
            autoMemdisk = decodeStringList(o.optJSONArray("autoMemdisk"))
        )
    }

    fun encodeConfigScan(r: VentoyConfigScanResult): JSONObject = JSONObject().apply {
        put("partition", encodePartition(r.partition))
        put("rawJson", r.rawJson)
        put("hasExistingJson", r.hasExistingJson)
        putNullable("jsonParseError", r.jsonParseError)
        put("config", encodeHubConfig(r.config))
        put("isoPaths", encodeStringList(r.isoPaths))
        put("installedThemes", JSONArray().apply {
            r.installedThemes.forEach { th ->
                put(JSONObject().apply {
                    put("name", th.name)
                    put("dirPath", th.dirPath)
                    put("themeTxtPath", th.themeTxtPath)
                    put("fontPaths", encodeStringList(th.fontPaths))
                    put("fileCount", th.fileCount)
                    put("totalBytes", th.totalBytes)
                })
            }
        })
    }

    fun decodeConfigScan(o: JSONObject): VentoyConfigScanResult {
        val arr = o.optJSONArray("installedThemes") ?: JSONArray()
        val themes = ArrayList<VentoyInstalledTheme>(arr.length())
        for (i in 0 until arr.length()) {
            val th = arr.getJSONObject(i)
            themes.add(
                VentoyInstalledTheme(
                    name = th.optString("name"),
                    dirPath = th.optString("dirPath"),
                    themeTxtPath = th.optString("themeTxtPath"),
                    fontPaths = decodeStringList(th.optJSONArray("fontPaths")),
                    fileCount = th.optInt("fileCount", 0),
                    totalBytes = th.optLong("totalBytes", 0L)
                )
            )
        }
        return VentoyConfigScanResult(
            partition = decodePartition(o.getJSONObject("partition")),
            rawJson = o.optString("rawJson", ""),
            hasExistingJson = o.optBoolean("hasExistingJson", false),
            jsonParseError = o.strOrNull("jsonParseError"),
            config = decodeHubConfig(o.getJSONObject("config")),
            isoPaths = decodeStringList(o.optJSONArray("isoPaths")),
            installedThemes = themes
        )
    }
}
