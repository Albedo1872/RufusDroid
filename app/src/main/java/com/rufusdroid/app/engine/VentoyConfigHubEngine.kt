package com.rufusdroid.app.engine

import com.rufusdroid.app.usb.RawBlockDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

data class VentoyControlConfig(
    val win11BypassCheck: Boolean = true,
    val win11BypassNro: Boolean = true,
    val linuxRemount: Boolean = false,
    val secondaryBootMenu: Boolean = true,
    val menuTimeoutSeconds: Int = 0,
    val defaultImage: String = "",
    val defaultSearchRoot: String = "",
    val maxSearchLevel: String = "max",
    val keyboardLayout: String = "",
    val treeViewMode: Boolean = false,
    val sortCaseSensitive: Boolean = false,
    val filterDotUnderscore: Boolean = true
)

data class VentoyThemeConfig(
    val file: String = "",
    val gfxmode: String = "1920x1080",
    val displayMode: String = "GUI",
    val ventoyLeft: String = "",
    val ventoyTop: String = "",
    val ventoyColor: String = "",
    val fonts: List<String> = emptyList()
)

data class VentoyMenuAlias(
    val image: String,
    val alias: String
)

data class VentoyMenuTip(
    val image: String,
    val tip: String
)

data class VentoyHubConfig(
    val control: VentoyControlConfig = VentoyControlConfig(),
    val theme: VentoyThemeConfig = VentoyThemeConfig(),
    val aliases: List<VentoyMenuAlias> = emptyList(),
    val tips: List<VentoyMenuTip> = emptyList(),
    val blacklist: List<String> = emptyList(),
    val autoMemdisk: List<String> = emptyList()
)

data class VentoyInstalledTheme(
    val name: String,
    val dirPath: String,
    val themeTxtPath: String,
    val fontPaths: List<String>,
    val fileCount: Int,
    val totalBytes: Long
)

enum class VentoyThemePreset(
    val slug: String,
    val displayName: String,
    val description: String,
    val bgHex: String,
    val fgHex: String,
    val accentHex: String,
    val mutedHex: String
) {
    SEKTOR_DARK(
        slug = "sektor-dark",
        displayName = "Sektor Dark",
        description = "Gelap minimalis dengan aksen biru-sian.",
        bgHex = "#0B1020",
        fgHex = "#CBD5E1",
        accentHex = "#38BDF8",
        mutedHex = "#64748B"
    ),
    NORDIC_SLATE(
        slug = "nordic-slate",
        displayName = "Nordic Slate",
        description = "Nuansa abu-biru lembut ala Nord.",
        bgHex = "#2E3440",
        fgHex = "#D8DEE9",
        accentHex = "#88C0D0",
        mutedHex = "#81A1C1"
    ),
    TERMINAL_CLASSIC(
        slug = "terminal-classic",
        displayName = "Terminal Classic",
        description = "Hitam pekat dengan sorotan hijau fosfor.",
        bgHex = "#060806",
        fgHex = "#A3E635",
        accentHex = "#22C55E",
        mutedHex = "#4D7C0F"
    );

    fun generateThemeTxt(): String {
        return """
            # GRUB2 Theme for Ventoy - $displayName
            title-text: "Ventoy Boot Menu"
            title-color: "$accentHex"
            desktop-color: "$bgHex"
            terminal-box: "terminal_box_*.png"
            terminal-left: "0"
            terminal-top: "0"
            terminal-width: "100%"
            terminal-height: "100%"
            terminal-border: "0"

            + boot_menu {
                left = 14%
                top = 20%
                width = 72%
                height = 60%
                item_color = "$fgHex"
                selected_item_color = "$accentHex"
                icon_width = 24
                icon_height = 24
                item_icon_space = 12
                item_height = 36
                item_padding = 8
                item_spacing = 6
            }

            + progress_bar {
                id = "__timeout__"
                left = 14%
                top = 84%
                width = 72%
                height = 16
                show_text = true
                text = "Boot otomatis dalam %d detik..."
                text_color = "$fgHex"
                fg_color = "$accentHex"
                bg_color = "$mutedHex"
                border_color = "$accentHex"
            }

            + label {
                left = 0
                top = 92%
                width = 100%
                align = "center"
                text = "Enter: Boot  |  F1: Bantuan  |  F2: Jelajah  |  F3: TreeView  |  F5: Alat  |  F7: Teks"
                color = "$mutedHex"
            }
        """.trimIndent() + "\n"
    }
}

data class VentoyConfigScanResult(
    val partition: UsbPartitionInfo,
    val rawJson: String,
    val hasExistingJson: Boolean,
    val jsonParseError: String?,
    val config: VentoyHubConfig,
    val isoPaths: List<String>,
    val installedThemes: List<VentoyInstalledTheme>
)

/**
 * Non-destructive parser/serializer for Ventoy's `ventoy.json` built on top of
 * [VentoyPersistenceJson]. Unrelated sections (`persistence`, `injection`,
 * `auto_install`, `conf_replace`, `menu_class`, `password`, etc.) and unknown
 * `VTOY_*` control entries are preserved intact.
 */
object VentoyConfigHubJson {
    private val MANAGED_CONTROL_KEYS = setOf(
        "VTOY_WIN11_BYPASS_CHECK",
        "VTOY_WIN11_BYPASS_NRO",
        "VTOY_LINUX_REMOUNT",
        "VTOY_SECONDARY_BOOT_MENU",
        "VTOY_MENU_TIMEOUT",
        "VTOY_DEFAULT_IMAGE",
        "VTOY_DEFAULT_SEARCH_ROOT",
        "VTOY_MAX_SEARCH_LEVEL",
        "VTOY_DEFAULT_KBD_LAYOUT",
        "VTOY_TREE_VIEW_MENU_STYLE",
        "VTOY_SORT_CASE_SENSITIVE",
        "VTOY_FILT_DOT_UNDERSCORE_FILE"
    )

    private fun jStr(v: VentoyPersistenceJson.JVal?): String? =
        (v as? VentoyPersistenceJson.JVal.JStr)?.value

    private fun jBoolFlag(map: Map<String, String>, key: String, default: Boolean): Boolean {
        val raw = map[key]?.trim() ?: return default
        return when (raw.lowercase(Locale.US)) {
            "1", "true", "yes" -> true
            "0", "false", "no" -> false
            else -> default
        }
    }

    fun parseConfig(raw: String?): VentoyHubConfig {
        if (raw.isNullOrBlank()) return VentoyHubConfig()
        val root = VentoyPersistenceJson.parseRootObject(raw)

        // 1. control
        val ctrlMap = LinkedHashMap<String, String>()
        val ctrlArr = root.entries["control"] as? VentoyPersistenceJson.JVal.JArr
        if (ctrlArr != null) {
            for (item in ctrlArr.items) {
                val obj = item as? VentoyPersistenceJson.JVal.JObj ?: continue
                for ((k, v) in obj.entries) {
                    val sv = when (v) {
                        is VentoyPersistenceJson.JVal.JStr -> v.value
                        is VentoyPersistenceJson.JVal.JNum -> v.raw
                        is VentoyPersistenceJson.JVal.JBool -> if (v.value) "1" else "0"
                        else -> null
                    }
                    if (sv != null) ctrlMap[k] = sv
                }
            }
        }
        val control = VentoyControlConfig(
            win11BypassCheck = jBoolFlag(ctrlMap, "VTOY_WIN11_BYPASS_CHECK", true),
            win11BypassNro = jBoolFlag(ctrlMap, "VTOY_WIN11_BYPASS_NRO", true),
            linuxRemount = jBoolFlag(ctrlMap, "VTOY_LINUX_REMOUNT", false),
            secondaryBootMenu = jBoolFlag(ctrlMap, "VTOY_SECONDARY_BOOT_MENU", true),
            menuTimeoutSeconds = ctrlMap["VTOY_MENU_TIMEOUT"]?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
            defaultImage = ctrlMap["VTOY_DEFAULT_IMAGE"]?.trim().orEmpty(),
            defaultSearchRoot = ctrlMap["VTOY_DEFAULT_SEARCH_ROOT"]?.trim().orEmpty(),
            maxSearchLevel = ctrlMap["VTOY_MAX_SEARCH_LEVEL"]?.trim()?.ifEmpty { "max" } ?: "max",
            keyboardLayout = ctrlMap["VTOY_DEFAULT_KBD_LAYOUT"]?.trim().orEmpty(),
            treeViewMode = jBoolFlag(ctrlMap, "VTOY_TREE_VIEW_MENU_STYLE", false),
            sortCaseSensitive = jBoolFlag(ctrlMap, "VTOY_SORT_CASE_SENSITIVE", false),
            filterDotUnderscore = jBoolFlag(ctrlMap, "VTOY_FILT_DOT_UNDERSCORE_FILE", true)
        )

        // 2. theme
        val themeObj = root.entries["theme"] as? VentoyPersistenceJson.JVal.JObj
        val themeFile = when (val fv = themeObj?.entries?.get("file")) {
            is VentoyPersistenceJson.JVal.JStr -> fv.value.trim()
            is VentoyPersistenceJson.JVal.JArr -> fv.items.firstNotNullOfOrNull { jStr(it)?.trim()?.takeIf { s -> s.isNotEmpty() } }.orEmpty()
            else -> ""
        }
        val fonts = (themeObj?.entries?.get("fonts") as? VentoyPersistenceJson.JVal.JArr)
            ?.items
            ?.mapNotNull { jStr(it)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .orEmpty()
        val theme = VentoyThemeConfig(
            file = themeFile,
            gfxmode = jStr(themeObj?.entries?.get("gfxmode"))?.trim()?.ifEmpty { "1920x1080" } ?: "1920x1080",
            displayMode = jStr(themeObj?.entries?.get("display_mode"))?.trim()?.ifEmpty { "GUI" }
                ?: ctrlMap["VTOY_DISPLAY_MODE"]?.trim()?.ifEmpty { "GUI" }
                ?: "GUI",
            ventoyLeft = jStr(themeObj?.entries?.get("ventoy_left"))?.trim().orEmpty(),
            ventoyTop = jStr(themeObj?.entries?.get("ventoy_top"))?.trim().orEmpty(),
            ventoyColor = jStr(themeObj?.entries?.get("ventoy_color"))?.trim().orEmpty(),
            fonts = fonts
        )

        // 3. menu_alias
        val aliases = mutableListOf<VentoyMenuAlias>()
        (root.entries["menu_alias"] as? VentoyPersistenceJson.JVal.JArr)?.items?.forEach { item ->
            val obj = item as? VentoyPersistenceJson.JVal.JObj ?: return@forEach
            val img = jStr(obj.entries["image"])?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
            val alias = jStr(obj.entries["alias"])?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
            aliases.add(VentoyMenuAlias(img, alias))
        }

        // 4. menu_tip
        val tips = mutableListOf<VentoyMenuTip>()
        val tipObj = root.entries["menu_tip"] as? VentoyPersistenceJson.JVal.JObj
        (tipObj?.entries?.get("tips") as? VentoyPersistenceJson.JVal.JArr)?.items?.forEach { item ->
            val obj = item as? VentoyPersistenceJson.JVal.JObj ?: return@forEach
            val img = jStr(obj.entries["image"])?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
            val tip = jStr(obj.entries["tip"])?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
            tips.add(VentoyMenuTip(img, tip))
        }

        // 5. image_blacklist
        val blacklist = (root.entries["image_blacklist"] as? VentoyPersistenceJson.JVal.JArr)
            ?.items
            ?.mapNotNull { jStr(it)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .orEmpty()

        // 6. auto_memdisk
        val autoMemdisk = (root.entries["auto_memdisk"] as? VentoyPersistenceJson.JVal.JArr)
            ?.items
            ?.mapNotNull { jStr(it)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .orEmpty()

        return VentoyHubConfig(
            control = control,
            theme = theme,
            aliases = aliases,
            tips = tips,
            blacklist = blacklist,
            autoMemdisk = autoMemdisk
        )
    }

    fun applyConfig(existingJson: String?, config: VentoyHubConfig): String {
        val root = VentoyPersistenceJson.parseRootObject(existingJson)

        // 1. control — preserve unknown VTOY_* entries
        val preservedCtrl = mutableListOf<VentoyPersistenceJson.JVal>()
        (root.entries["control"] as? VentoyPersistenceJson.JVal.JArr)?.items?.forEach { item ->
            val obj = item as? VentoyPersistenceJson.JVal.JObj
            if (obj == null) {
                preservedCtrl.add(item)
            } else {
                val keptEntries = LinkedHashMap<String, VentoyPersistenceJson.JVal>()
                for ((k, v) in obj.entries) {
                    if (k !in MANAGED_CONTROL_KEYS && k != "VTOY_DISPLAY_MODE") {
                        keptEntries[k] = v
                    }
                }
                if (keptEntries.isNotEmpty()) {
                    preservedCtrl.add(VentoyPersistenceJson.JVal.JObj(keptEntries))
                }
            }
        }

        val c = config.control
        val newCtrl = mutableListOf<VentoyPersistenceJson.JVal>()
        fun addCtrl(k: String, v: String) {
            val o = VentoyPersistenceJson.JVal.JObj()
            o.entries[k] = VentoyPersistenceJson.JVal.JStr(v)
            newCtrl.add(o)
        }
        addCtrl("VTOY_WIN11_BYPASS_CHECK", if (c.win11BypassCheck) "1" else "0")
        addCtrl("VTOY_WIN11_BYPASS_NRO", if (c.win11BypassNro) "1" else "0")
        if (c.linuxRemount) addCtrl("VTOY_LINUX_REMOUNT", "1")
        if (!c.secondaryBootMenu) addCtrl("VTOY_SECONDARY_BOOT_MENU", "0")
        if (c.menuTimeoutSeconds > 0) addCtrl("VTOY_MENU_TIMEOUT", c.menuTimeoutSeconds.toString())
        if (c.defaultImage.isNotBlank()) addCtrl("VTOY_DEFAULT_IMAGE", UsbFileManager.normalizePath(c.defaultImage))
        if (c.defaultSearchRoot.isNotBlank() && c.defaultSearchRoot.trim() != "/") {
            addCtrl("VTOY_DEFAULT_SEARCH_ROOT", UsbFileManager.normalizePath(c.defaultSearchRoot))
        }
        val maxLvl = c.maxSearchLevel.trim()
        if (maxLvl.isNotEmpty() && !maxLvl.equals("max", ignoreCase = true)) {
            addCtrl("VTOY_MAX_SEARCH_LEVEL", maxLvl)
        }
        if (c.keyboardLayout.isNotBlank()) addCtrl("VTOY_DEFAULT_KBD_LAYOUT", c.keyboardLayout.trim().uppercase(Locale.US))
        if (c.treeViewMode) addCtrl("VTOY_TREE_VIEW_MENU_STYLE", "1")
        if (c.sortCaseSensitive) addCtrl("VTOY_SORT_CASE_SENSITIVE", "1")
        if (!c.filterDotUnderscore) addCtrl("VTOY_FILT_DOT_UNDERSCORE_FILE", "0")

        newCtrl.addAll(preservedCtrl)
        if (newCtrl.isEmpty()) {
            root.entries.remove("control")
        } else {
            root.entries["control"] = VentoyPersistenceJson.JVal.JArr(newCtrl)
        }

        // 2. theme — preserve unknown keys inside theme (e.g. serial_param)
        val t = config.theme
        val themeObj = (root.entries["theme"] as? VentoyPersistenceJson.JVal.JObj) ?: VentoyPersistenceJson.JVal.JObj()
        val hasCustomTheme = t.file.isNotBlank()
        val isNonDefaultDisplay = t.displayMode.isNotBlank() && !t.displayMode.equals("GUI", ignoreCase = true)
        val isNonDefaultGfx = t.gfxmode.isNotBlank() && !t.gfxmode.equals("1920x1080", ignoreCase = true)

        if (hasCustomTheme) {
            themeObj.entries["file"] = VentoyPersistenceJson.JVal.JStr(UsbFileManager.normalizePath(t.file))
        } else {
            themeObj.entries.remove("file")
        }
        if (hasCustomTheme || isNonDefaultGfx) {
            themeObj.entries["gfxmode"] = VentoyPersistenceJson.JVal.JStr(t.gfxmode.trim().ifEmpty { "1920x1080" })
        } else {
            themeObj.entries.remove("gfxmode")
        }
        if (isNonDefaultDisplay) {
            themeObj.entries["display_mode"] = VentoyPersistenceJson.JVal.JStr(t.displayMode.trim())
        } else {
            themeObj.entries.remove("display_mode")
        }
        fun setOptStr(key: String, value: String) {
            val trimmed = value.trim()
            if (trimmed.isNotEmpty()) {
                themeObj.entries[key] = VentoyPersistenceJson.JVal.JStr(trimmed)
            } else {
                themeObj.entries.remove(key)
            }
        }
        setOptStr("ventoy_left", t.ventoyLeft)
        setOptStr("ventoy_top", t.ventoyTop)
        setOptStr("ventoy_color", t.ventoyColor)
        val cleanFonts = t.fonts.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (hasCustomTheme && cleanFonts.isNotEmpty()) {
            val fontItems = cleanFonts.mapTo(mutableListOf<VentoyPersistenceJson.JVal>()) {
                VentoyPersistenceJson.JVal.JStr(UsbFileManager.normalizePath(it))
            }
            themeObj.entries["fonts"] = VentoyPersistenceJson.JVal.JArr(fontItems)
        } else {
            themeObj.entries.remove("fonts")
        }
        if (themeObj.entries.isEmpty()) {
            root.entries.remove("theme")
        } else {
            root.entries["theme"] = themeObj
        }

        // 3. menu_alias
        val cleanAliases = config.aliases.filter { it.image.isNotBlank() && it.alias.isNotBlank() }
        if (cleanAliases.isEmpty()) {
            root.entries.remove("menu_alias")
        } else {
            val arr = cleanAliases.mapTo(mutableListOf<VentoyPersistenceJson.JVal>()) { a ->
                VentoyPersistenceJson.JVal.JObj().apply {
                    entries["image"] = VentoyPersistenceJson.JVal.JStr(UsbFileManager.normalizePath(a.image))
                    entries["alias"] = VentoyPersistenceJson.JVal.JStr(a.alias.trim())
                }
            }
            root.entries["menu_alias"] = VentoyPersistenceJson.JVal.JArr(arr)
        }

        // 4. menu_tip — preserve left/top/color if present
        val cleanTips = config.tips.filter { it.image.isNotBlank() && it.tip.isNotBlank() }
        if (cleanTips.isEmpty()) {
            root.entries.remove("menu_tip")
        } else {
            val tipObj = (root.entries["menu_tip"] as? VentoyPersistenceJson.JVal.JObj) ?: VentoyPersistenceJson.JVal.JObj()
            if ("left" !in tipObj.entries) tipObj.entries["left"] = VentoyPersistenceJson.JVal.JStr("5%")
            if ("top" !in tipObj.entries) tipObj.entries["top"] = VentoyPersistenceJson.JVal.JStr("90%")
            if ("color" !in tipObj.entries) tipObj.entries["color"] = VentoyPersistenceJson.JVal.JStr("#ffffff")
            val tipItems = cleanTips.mapTo(mutableListOf<VentoyPersistenceJson.JVal>()) { tip ->
                VentoyPersistenceJson.JVal.JObj().apply {
                    entries["image"] = VentoyPersistenceJson.JVal.JStr(UsbFileManager.normalizePath(tip.image))
                    entries["tip"] = VentoyPersistenceJson.JVal.JStr(tip.tip.trim())
                }
            }
            tipObj.entries["tips"] = VentoyPersistenceJson.JVal.JArr(tipItems)
            root.entries["menu_tip"] = tipObj
        }

        // 5. image_blacklist
        val cleanBlacklist = config.blacklist.map { it.trim() }.filter { it.isNotEmpty() }.map { UsbFileManager.normalizePath(it) }.distinct()
        if (cleanBlacklist.isEmpty()) {
            root.entries.remove("image_blacklist")
        } else {
            val blItems = cleanBlacklist.mapTo(mutableListOf<VentoyPersistenceJson.JVal>()) {
                VentoyPersistenceJson.JVal.JStr(it)
            }
            root.entries["image_blacklist"] = VentoyPersistenceJson.JVal.JArr(blItems)
        }

        // 6. auto_memdisk
        val cleanMemdisk = config.autoMemdisk.map { it.trim() }.filter { it.isNotEmpty() }.map { UsbFileManager.normalizePath(it) }.distinct()
        if (cleanMemdisk.isEmpty()) {
            root.entries.remove("auto_memdisk")
        } else {
            val mdItems = cleanMemdisk.mapTo(mutableListOf<VentoyPersistenceJson.JVal>()) {
                VentoyPersistenceJson.JVal.JStr(it)
            }
            root.entries["auto_memdisk"] = VentoyPersistenceJson.JVal.JArr(mdItems)
        }

        return VentoyPersistenceJson.format(root)
    }

    fun validateAndFormat(raw: String): String {
        val root = VentoyPersistenceJson.parseRootObject(raw)
        return VentoyPersistenceJson.format(root)
    }
}

/**
 * Pure-Kotlin/JDK extractor for GRUB2 theme archives (`.zip`, `.tar.gz`, `.tgz`, `.tar`)
 * with Zip-Slip path traversal protection and no extra Gradle dependencies.
 */
object VentoyThemeArchive {
    const val MAX_FILES = 1500
    const val MAX_UNCOMPRESSED_BYTES = 128L * 1024L * 1024L

    fun sanitizeThemeSlug(raw: String): String {
        var s = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        val lower = s.lowercase(Locale.US)
        for (ext in listOf(".tar.gz", ".tgz", ".tar", ".zip")) {
            if (lower.endsWith(ext)) {
                s = s.dropLast(ext.length)
                break
            }
        }
        val clean = s.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9._-]"), "-")
            .replace(Regex("-+"), "-")
            .trim('.', '-', '_')
        return clean.ifEmpty { "custom-theme" }.take(48)
    }

    fun isSafeRelativePath(entryName: String): String? {
        val norm = entryName.replace('\\', '/').trimStart('/')
        if (norm.isEmpty()) return null
        val parts = norm.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty()) return null
        if (parts.any { it == ".." || it.contains(':') || it.contains('\u0000') }) return null
        if (parts.any { it == "__MACOSX" || it == ".DS_Store" || it.startsWith("._") }) return null
        return parts.joinToString("/")
    }

    fun extractToTempDir(
        archiveName: String,
        input: InputStream,
        destRoot: File,
        isCancelled: () -> Boolean = { false }
    ): Int {
        if (!destRoot.exists() && !destRoot.mkdirs()) {
            throw IOException("Gagal membuat folder ekstraksi sementara.")
        }
        val canonicalRoot = destRoot.canonicalPath
        val buffered = BufferedInputStream(input, 64 * 1024)
        buffered.mark(8)
        val header = ByteArray(4)
        val read = buffered.read(header)
        buffered.reset()

        val isZipMagic = read >= 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
        val isGzipMagic = read >= 2 && header[0] == 0x1F.toByte() && header[1] == 0x8B.toByte()
        val lowerName = archiveName.lowercase(Locale.US)

        return when {
            isZipMagic || lowerName.endsWith(".zip") ->
                extractZip(buffered, destRoot, canonicalRoot, isCancelled)
            isGzipMagic || lowerName.endsWith(".tar.gz") || lowerName.endsWith(".tgz") ->
                GZIPInputStream(buffered, 64 * 1024).use { gz ->
                    extractTar(gz, destRoot, canonicalRoot, isCancelled)
                }
            lowerName.endsWith(".tar") ->
                extractTar(buffered, destRoot, canonicalRoot, isCancelled)
            else -> throw IOException(
                "Format arsip '$archiveName' tidak didukung. Gunakan file .zip, .tar.gz, .tgz, atau .tar."
            )
        }
    }

    private fun extractZip(
        input: InputStream,
        destRoot: File,
        canonicalRoot: String,
        isCancelled: () -> Boolean
    ): Int {
        var fileCount = 0
        var totalBytes = 0L
        val buf = ByteArray(32 * 1024)
        ZipInputStream(input).use { zis ->
            while (true) {
                if (isCancelled()) throw CancellationException("Ekstraksi tema dibatalkan.")
                val entry = zis.nextEntry ?: break
                val safeRel = isSafeRelativePath(entry.name)
                if (safeRel != null) {
                    val outFile = File(destRoot, safeRel)
                    val canonicalOut = outFile.canonicalPath
                    if (!canonicalOut.startsWith(canonicalRoot + File.separator) && canonicalOut != canonicalRoot) {
                        zis.closeEntry()
                        continue
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        fileCount++
                        if (fileCount > MAX_FILES) {
                            throw IOException("Arsip tema terlalu banyak file (>$MAX_FILES).")
                        }
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            while (true) {
                                if (isCancelled()) throw CancellationException("Ekstraksi tema dibatalkan.")
                                val n = zis.read(buf)
                                if (n <= 0) break
                                totalBytes += n.toLong()
                                if (totalBytes > MAX_UNCOMPRESSED_BYTES) {
                                    throw IOException("Ukuran tema melebihi batas (${Formatters.formatBytes(MAX_UNCOMPRESSED_BYTES)}).")
                                }
                                fos.write(buf, 0, n)
                            }
                        }
                    }
                }
                zis.closeEntry()
            }
        }
        return fileCount
    }

    private fun readFullyOrEof(input: InputStream, buf: ByteArray, offset: Int, len: Int): Int {
        var total = 0
        while (total < len) {
            val n = input.read(buf, offset + total, len - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun readCString(buf: ByteArray, offset: Int, maxLen: Int): String {
        var end = offset
        val limit = offset + maxLen
        while (end < limit && buf[end].toInt() != 0) end++
        return String(buf, offset, end - offset, Charsets.UTF_8)
    }

    private fun parseTarOctal(buf: ByteArray, offset: Int, len: Int): Long {
        // Support GNU base-256 extension (high bit set on first byte)
        if ((buf[offset].toInt() and 0x80) != 0) {
            var v = 0L
            for (i in 1 until len) {
                v = (v shl 8) or (buf[offset + i].toInt() and 0xFF).toLong()
            }
            return v
        }
        val s = readCString(buf, offset, len).trim()
        if (s.isEmpty()) return 0L
        return s.toLongOrNull(8) ?: 0L
    }

    private fun extractTar(
        input: InputStream,
        destRoot: File,
        canonicalRoot: String,
        isCancelled: () -> Boolean
    ): Int {
        val hdr = ByteArray(512)
        val buf = ByteArray(32 * 1024)
        var fileCount = 0
        var totalBytes = 0L
        var pendingLongName: String? = null

        while (true) {
            if (isCancelled()) throw CancellationException("Ekstraksi tema dibatalkan.")
            val got = readFullyOrEof(input, hdr, 0, 512)
            if (got < 512) break
            if (hdr.all { it.toInt() == 0 }) break

            val rawName = readCString(hdr, 0, 100)
            val prefix = readCString(hdr, 345, 155)
            val size = parseTarOctal(hdr, 124, 12).coerceAtLeast(0L)
            val typeFlag = hdr[156].toInt().toChar()
            val fullName = pendingLongName ?: if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
            pendingLongName = null

            val pad = ((512L - (size % 512L)) % 512L).toInt()

            if (typeFlag == 'L') {
                // GNU LongLink filename
                val nameBytes = ByteArray(size.coerceAtMost(8192L).toInt())
                val nr = readFullyOrEof(input, nameBytes, 0, nameBytes.size)
                var skipRem = (size - nr.toLong()) + pad.toLong()
                while (skipRem > 0L) {
                    val skipped = readFullyOrEof(input, buf, 0, minOf(skipRem, buf.size.toLong()).toInt())
                    if (skipped <= 0) break
                    skipRem -= skipped.toLong()
                }
                pendingLongName = String(nameBytes, 0, nr, Charsets.UTF_8).trimEnd('\u0000')
                continue
            }

            val safeRel = isSafeRelativePath(fullName)
            val isDir = typeFlag == '5' || fullName.endsWith("/")
            val isReg = typeFlag == '0' || typeFlag == '\u0000'

            if (safeRel != null && isDir) {
                val outFile = File(destRoot, safeRel)
                val canonicalOut = outFile.canonicalPath
                if (canonicalOut.startsWith(canonicalRoot + File.separator) || canonicalOut == canonicalRoot) {
                    outFile.mkdirs()
                }
                var skipRem = size + pad.toLong()
                while (skipRem > 0L) {
                    val skipped = readFullyOrEof(input, buf, 0, minOf(skipRem, buf.size.toLong()).toInt())
                    if (skipped <= 0) break
                    skipRem -= skipped.toLong()
                }
            } else if (safeRel != null && isReg) {
                fileCount++
                if (fileCount > MAX_FILES) {
                    throw IOException("Arsip tema terlalu banyak file (>$MAX_FILES).")
                }
                val outFile = File(destRoot, safeRel)
                val canonicalOut = outFile.canonicalPath
                val allowed = canonicalOut.startsWith(canonicalRoot + File.separator) || canonicalOut == canonicalRoot
                if (allowed) {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        var rem = size
                        while (rem > 0L) {
                            if (isCancelled()) throw CancellationException("Ekstraksi tema dibatalkan.")
                            val want = minOf(rem, buf.size.toLong()).toInt()
                            val n = readFullyOrEof(input, buf, 0, want)
                            if (n <= 0) break
                            totalBytes += n.toLong()
                            if (totalBytes > MAX_UNCOMPRESSED_BYTES) {
                                throw IOException("Ukuran tema melebihi batas (${Formatters.formatBytes(MAX_UNCOMPRESSED_BYTES)}).")
                            }
                            fos.write(buf, 0, n)
                            rem -= n.toLong()
                        }
                    }
                } else {
                    var rem = size
                    while (rem > 0L) {
                        val n = readFullyOrEof(input, buf, 0, minOf(rem, buf.size.toLong()).toInt())
                        if (n <= 0) break
                        rem -= n.toLong()
                    }
                }
                if (pad > 0) {
                    readFullyOrEof(input, buf, 0, pad)
                }
            } else {
                var skipRem = size + pad.toLong()
                while (skipRem > 0L) {
                    val skipped = readFullyOrEof(input, buf, 0, minOf(skipRem, buf.size.toLong()).toInt())
                    if (skipped <= 0) break
                    skipRem -= skipped.toLong()
                }
            }
        }
        return fileCount
    }

    /**
     * Returns the shallowest directory inside [extractedDir] containing a `theme.txt` file.
     */
    fun locateThemeRoot(extractedDir: File): File? {
        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(extractedDir to 0)
        while (queue.isNotEmpty()) {
            val (dir, depth) = queue.removeFirst()
            val children = dir.listFiles() ?: continue
            if (children.any { it.isFile && it.name.equals("theme.txt", ignoreCase = true) }) {
                return dir
            }
            if (depth < 6) {
                children.filter { it.isDirectory && !it.name.startsWith(".") }
                    .sortedBy { it.name.lowercase(Locale.US) }
                    .forEach { queue.add(it to depth + 1) }
            }
        }
        return null
    }
}

object VentoyConfigHubEngine {
    const val THEMES_DIR = "/ventoy/themes"
    const val LEGACY_THEME_DIR = "/ventoy/theme"

    fun patchDesktopImage(themeTxt: String, imageFileName: String): String {
        val lineReplacement = "desktop-image: \"$imageFileName\""
        val regex = Regex("(?im)^\\s*desktop-image\\s*:.*$")
        return if (regex.containsMatchIn(themeTxt)) {
            regex.replaceFirst(themeTxt, Regex.escapeReplacement(lineReplacement))
        } else {
            val trimmed = themeTxt.trimEnd()
            if (trimmed.isEmpty()) "$lineReplacement\n" else "$trimmed\n$lineReplacement\n"
        }
    }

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

    private suspend fun inspectThemeDir(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        name: String,
        dirPath: String,
        logger: (String) -> Unit
    ): VentoyInstalledTheme? {
        val listing = runCatching { UsbFileManager.listDirectory(device, partition, dirPath, logger) }.getOrNull()
            ?: return null
        val themeTxtEntry = listing.entries.firstOrNull { !it.isDirectory && it.name.equals("theme.txt", ignoreCase = true) }
            ?: return null
        val fonts = mutableListOf<String>()
        var fileCount = 0
        var totalBytes = 0L

        suspend fun walk(cur: String, entries: List<UsbFsEntry>, depth: Int) {
            for (e in entries) {
                coroutineContext.ensureActive()
                if (e.isDirectory) {
                    if (depth < 4) {
                        val subPath = UsbFileManager.joinPath(cur, e.name)
                        val sub = runCatching { UsbFileManager.listDirectory(device, partition, subPath, logger) }.getOrNull()
                        if (sub != null) walk(subPath, sub.entries, depth + 1)
                    }
                } else {
                    fileCount++
                    totalBytes += e.sizeBytes
                    if (e.name.lowercase(Locale.US).endsWith(".pf2")) {
                        fonts.add(UsbFileManager.joinPath(cur, e.name))
                    }
                }
            }
        }
        walk(dirPath, listing.entries, 0)
        fonts.sortWith(String.CASE_INSENSITIVE_ORDER)
        return VentoyInstalledTheme(
            name = name,
            dirPath = dirPath,
            themeTxtPath = UsbFileManager.joinPath(dirPath, themeTxtEntry.name),
            fontPaths = fonts,
            fileCount = fileCount,
            totalBytes = totalBytes
        )
    }

    suspend fun scan(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        logger: (String) -> Unit = {}
    ): VentoyConfigScanResult {
        coroutineContext.ensureActive()
        val persistScan = VentoyPersistenceEngine.scan(device, partition, logger)
        val raw = VentoyPersistenceEngine.readVentoyJson(device, partition, logger)
        var parseErr: String? = null
        val parsedConfig = if (raw.isNullOrBlank()) {
            VentoyHubConfig()
        } else {
            runCatching { VentoyConfigHubJson.parseConfig(raw) }.getOrElse {
                parseErr = it.message ?: "ventoy.json tidak valid."
                VentoyHubConfig()
            }
        }
        val formattedRaw = if (raw.isNullOrBlank()) {
            VentoyConfigHubJson.applyConfig(null, VentoyHubConfig())
        } else if (parseErr == null) {
            runCatching { VentoyConfigHubJson.validateAndFormat(raw) }.getOrDefault(raw)
        } else {
            raw
        }

        val themes = mutableListOf<VentoyInstalledTheme>()
        // Scan /ventoy/themes/*
        val themesListing = runCatching { UsbFileManager.listDirectory(device, partition, THEMES_DIR, logger) }.getOrNull()
        themesListing?.entries
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            ?.forEach { entry ->
                val dirPath = UsbFileManager.joinPath(THEMES_DIR, entry.name)
                inspectThemeDir(device, partition, entry.name, dirPath, logger)?.let { themes.add(it) }
            }
        // Also inspect legacy single /ventoy/theme/theme.txt if present
        inspectThemeDir(device, partition, "theme (default)", LEGACY_THEME_DIR, logger)?.let { themes.add(it) }

        return VentoyConfigScanResult(
            partition = partition,
            rawJson = formattedRaw,
            hasExistingJson = raw != null,
            jsonParseError = parseErr,
            config = parsedConfig,
            isoPaths = persistScan.isoPaths,
            installedThemes = themes
        )
    }

    suspend fun saveStructuredConfig(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        config: VentoyHubConfig,
        logger: (String) -> Unit = {}
    ): String {
        coroutineContext.ensureActive()
        val existing = VentoyPersistenceEngine.readVentoyJson(device, partition, logger)
        val safeExisting = if (!existing.isNullOrBlank()) {
            runCatching { VentoyPersistenceJson.parseRootObject(existing); existing }.getOrNull()
        } else null
        val merged = VentoyConfigHubJson.applyConfig(safeExisting, config)
        VentoyPersistenceEngine.writeVentoyJson(device, partition, merged, logger)
        return merged
    }

    suspend fun saveRawJson(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        rawJson: String,
        logger: (String) -> Unit = {}
    ): String {
        coroutineContext.ensureActive()
        val formatted = VentoyConfigHubJson.validateAndFormat(rawJson)
        VentoyPersistenceEngine.writeVentoyJson(device, partition, formatted, logger)
        return formatted
    }

    suspend fun installPresetTheme(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        preset: VentoyThemePreset,
        activate: Boolean = true,
        logger: (String) -> Unit = {}
    ): VentoyInstalledTheme {
        coroutineContext.ensureActive()
        runCatching { UsbFileManager.createDirectory(device, partition, VentoyPersistenceEngine.VENTOY_DIR, logger) }
        runCatching { UsbFileManager.createDirectory(device, partition, THEMES_DIR, logger) }
        val dirPath = UsbFileManager.joinPath(THEMES_DIR, preset.slug)
        runCatching { UsbFileManager.createDirectory(device, partition, dirPath, logger) }
        val txtPath = UsbFileManager.joinPath(dirPath, "theme.txt")
        val bytes = preset.generateThemeTxt().toByteArray(Charsets.UTF_8)
        UsbFileManager.importFile(device, partition, txtPath, bytesSource("theme.txt", bytes), logger)

        if (activate) {
            activateThemeInJson(device, partition, txtPath, emptyList(), logger)
        }
        logger("THEME: Preset '${preset.displayName}' terpasang di $dirPath (aktif=$activate).")
        return VentoyInstalledTheme(
            name = preset.slug,
            dirPath = dirPath,
            themeTxtPath = txtPath,
            fontPaths = emptyList(),
            fileCount = 1,
            totalBytes = bytes.size.toLong()
        )
    }

    suspend fun activateThemeInJson(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        themeTxtPath: String,
        fontPaths: List<String>,
        logger: (String) -> Unit = {}
    ) {
        val existing = VentoyPersistenceEngine.readVentoyJson(device, partition, logger)
        val cur = runCatching { VentoyConfigHubJson.parseConfig(existing) }.getOrDefault(VentoyHubConfig())
        val updated = cur.copy(
            theme = cur.theme.copy(
                file = themeTxtPath,
                fonts = fontPaths
            )
        )
        val merged = VentoyConfigHubJson.applyConfig(
            if (runCatching { VentoyPersistenceJson.parseRootObject(existing) }.isSuccess) existing else null,
            updated
        )
        VentoyPersistenceEngine.writeVentoyJson(device, partition, merged, logger)
    }

    suspend fun setThemeWallpaper(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        themeDirPath: String,
        themeTxtPath: String,
        imageFileName: String,
        imageSource: ImageSource,
        logger: (String) -> Unit = {}
    ) {
        coroutineContext.ensureActive()
        val ext = imageFileName.substringAfterLast('.', "png").lowercase(Locale.US).let {
            if (it in setOf("png", "jpg", "jpeg")) it else "png"
        }
        val targetName = "background.$ext"
        val targetPath = UsbFileManager.joinPath(themeDirPath, targetName)
        UsbFileManager.importFile(device, partition, targetPath, imageSource, logger)

        val baos = ByteArrayOutputStream()
        UsbFileManager.exportFile(device, partition, themeTxtPath, baos, logger)
        val oldTxt = baos.toString(Charsets.UTF_8.name())
        val newTxt = patchDesktopImage(oldTxt, targetName)
        UsbFileManager.importFile(device, partition, themeTxtPath, bytesSource("theme.txt", newTxt.toByteArray(Charsets.UTF_8)), logger)
        logger("THEME: Wallpaper '$targetName' diterapkan ke $themeDirPath.")
    }

    suspend fun installThemeArchive(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        archiveName: String,
        inputStream: InputStream,
        customSlug: String? = null,
        activate: Boolean = true,
        cacheDir: File,
        logger: (String) -> Unit = {},
        onStatus: (String) -> Unit = {},
        onProgress: (doneBytes: Long, totalBytes: Long, filesDone: Int, totalFiles: Int, currentName: String) -> Unit = { _, _, _, _, _ -> }
    ): VentoyInstalledTheme {
        coroutineContext.ensureActive()
        val tempDir = File(cacheDir, "ventoy-theme-${System.currentTimeMillis()}")
        if (!tempDir.mkdirs()) throw IOException("Gagal membuat folder sementara.")

        try {
            val job = coroutineContext[Job]
            onStatus("Mengekstrak arsip $archiveName...")
            logger("THEME: Mengekstrak '$archiveName'...")
            VentoyThemeArchive.extractToTempDir(archiveName, inputStream, tempDir) { job?.isActive == false }
            coroutineContext.ensureActive()

            val themeRoot = VentoyThemeArchive.locateThemeRoot(tempDir)
                ?: throw IOException("File theme.txt tidak ditemukan di dalam arsip '$archiveName'.")

            val slug = VentoyThemeArchive.sanitizeThemeSlug(
                customSlug?.takeIf { it.isNotBlank() } ?: archiveName
            )
            val destThemeDir = UsbFileManager.joinPath(THEMES_DIR, slug)

            val dirsToCreate = mutableListOf<String>()
            val filesToWrite = mutableListOf<Pair<File, String>>()
            val fontPaths = mutableListOf<String>()
            var totalBytes = 0L

            fun collect(curDir: File, relPrefix: String) {
                val children = curDir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase(Locale.US) }))
                    ?: return
                for (child in children) {
                    if (child.name == ".DS_Store" || child.name == "__MACOSX" || child.name.startsWith("._")) continue
                    val rel = if (relPrefix.isEmpty()) child.name else "$relPrefix/${child.name}"
                    val usbPath = "$destThemeDir/$rel"
                    if (child.isDirectory) {
                        dirsToCreate.add(usbPath)
                        collect(child, rel)
                    } else if (child.isFile) {
                        filesToWrite.add(child to usbPath)
                        totalBytes += child.length()
                        if (child.name.lowercase(Locale.US).endsWith(".pf2")) {
                            fontPaths.add(usbPath)
                        }
                    }
                }
            }
            collect(themeRoot, "")

            if (filesToWrite.isEmpty()) {
                throw IOException("Folder tema di dalam arsip kosong.")
            }

            onStatus("Menyiapkan folder $destThemeDir...")
            runCatching { UsbFileManager.createDirectory(device, partition, VentoyPersistenceEngine.VENTOY_DIR, logger) }
            runCatching { UsbFileManager.createDirectory(device, partition, THEMES_DIR, logger) }
            runCatching { UsbFileManager.deletePath(device, partition, destThemeDir, logger) }
            UsbFileManager.createDirectory(device, partition, destThemeDir, logger)
            for (d in dirsToCreate) {
                coroutineContext.ensureActive()
                UsbFileManager.createDirectory(device, partition, d, logger)
            }

            logger("THEME: Menyalin ${filesToWrite.size} file (${Formatters.formatBytes(totalBytes)}) ke $destThemeDir...")
            var doneBytes = 0L
            val totalFiles = filesToWrite.size
            filesToWrite.forEachIndexed { idx, (localFile, usbPath) ->
                coroutineContext.ensureActive()
                FileInputStream(localFile).use { fis ->
                    UsbFileManager.importStream(
                        device = device,
                        partition = partition,
                        destPath = usbPath,
                        readChunk = { buf, maxLen ->
                            val n = fis.read(buf, 0, minOf(buf.size, maxLen))
                            if (n < 0) 0 else n
                        },
                        logger = logger,
                        onProgress = { fileDone ->
                            onProgress(
                                (doneBytes + fileDone).coerceAtMost(totalBytes),
                                totalBytes,
                                idx + 1,
                                totalFiles,
                                localFile.name
                            )
                        }
                    )
                }
                doneBytes += localFile.length()
                onProgress(doneBytes, totalBytes, idx + 1, totalFiles, localFile.name)
            }

            val themeTxtName = filesToWrite.first { it.first.name.equals("theme.txt", ignoreCase = true) }.first.name
            val themeTxtPath = "$destThemeDir/$themeTxtName"
            fontPaths.sortWith(String.CASE_INSENSITIVE_ORDER)

            if (activate) {
                onStatus("Mengaktifkan tema di /ventoy/ventoy.json...")
                activateThemeInJson(device, partition, themeTxtPath, fontPaths, logger)
            }

            logger("THEME: Tema '$slug' selesai dipasang (${filesToWrite.size} file, ${fontPaths.size} font .pf2, aktif=$activate).")
            return VentoyInstalledTheme(
                name = slug,
                dirPath = destThemeDir,
                themeTxtPath = themeTxtPath,
                fontPaths = fontPaths,
                fileCount = filesToWrite.size,
                totalBytes = totalBytes
            )
        } finally {
            runCatching { tempDir.deleteRecursively() }
        }
    }

    suspend fun deleteTheme(
        device: RawBlockDevice,
        partition: UsbPartitionInfo,
        themeDirPath: String,
        themeTxtPath: String,
        logger: (String) -> Unit = {}
    ) {
        coroutineContext.ensureActive()
        UsbFileManager.deletePath(device, partition, themeDirPath, logger)
        val existing = VentoyPersistenceEngine.readVentoyJson(device, partition, logger)
        if (!existing.isNullOrBlank()) {
            val cur = runCatching { VentoyConfigHubJson.parseConfig(existing) }.getOrNull()
            if (cur != null && cur.theme.file.isNotBlank() &&
                (UsbFileManager.normalizePath(cur.theme.file).equals(UsbFileManager.normalizePath(themeTxtPath), ignoreCase = true) ||
                    UsbFileManager.isSameOrSubPath(themeDirPath, cur.theme.file))
            ) {
                activateThemeInJson(device, partition, "", emptyList(), logger)
            }
        }
        logger("THEME: Tema '$themeDirPath' dihapus.")
    }
}
