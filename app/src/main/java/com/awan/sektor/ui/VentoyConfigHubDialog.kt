package com.awan.sektor.ui

import androidx.compose.runtime.Immutable
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.awan.sektor.engine.Formatters
import com.awan.sektor.engine.UsbFileManager
import com.awan.sektor.engine.VentoyConfigHubJson
import com.awan.sektor.engine.VentoyConfigScanResult
import com.awan.sektor.engine.VentoyHubConfig
import com.awan.sektor.engine.VentoyInstalledTheme
import com.awan.sektor.engine.VentoyMenuAlias
import com.awan.sektor.engine.VentoyMenuTip
import com.awan.sektor.engine.VentoyThemePreset

@Immutable
data class VentoyConfigHubUiState(
    val isLoading: Boolean = false,
    val scan: VentoyConfigScanResult? = null,
    val error: String? = null
)

private val HUB_TIMEOUT_OPTIONS = listOf(
    0 to "Mati",
    5 to "5 detik",
    10 to "10 detik",
    15 to "15 detik",
    30 to "30 detik"
)

private val HUB_SEARCH_LEVEL_OPTIONS = listOf(
    "max" to "Tak terbatas (Default)",
    "0" to "0 (Hanya root /)",
    "1" to "1 subfolder",
    "2" to "2 subfolder",
    "3" to "3 subfolder",
    "4" to "4 subfolder"
)

private val HUB_KBD_OPTIONS = listOf(
    "" to "Bawaan (US)",
    "QWERTY" to "QWERTY",
    "AZERTY" to "AZERTY",
    "QWERTZ" to "QWERTZ",
    "DVORAK" to "DVORAK",
    "COLEMAK" to "COLEMAK"
)

private val HUB_GFXMODE_OPTIONS = listOf(
    "1920x1080",
    "auto",
    "max",
    "1600x900",
    "1366x768",
    "1280x1024",
    "1280x720",
    "1024x768",
    "800x600"
)

private val HUB_DISPLAY_MODE_OPTIONS = listOf(
    "GUI" to "GUI (Default)",
    "CLI" to "CLI (Teks)"
)

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
@Composable
fun VentoyConfigHubDialog(
    initialTab: Int,
    canSaveToUsb: Boolean,
    state: VentoyConfigHubUiState,
    isBusy: Boolean,
    onRefresh: () -> Unit,
    onSaveToPhone: (String) -> Unit,
    onSaveConfigToUsb: (VentoyHubConfig) -> Unit,
    onSaveRawJsonToUsb: (String) -> Unit,
    onInstallThemePreset: (VentoyThemePreset) -> Unit,
    onPickThemeArchive: () -> Unit,
    onPickThemeWallpaper: (VentoyInstalledTheme) -> Unit,
    onDeleteTheme: (VentoyInstalledTheme) -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val scan = state.scan
    val busy = state.isLoading || isBusy
    val usbReady = canSaveToUsb && !busy

    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    var hubConfig by remember { mutableStateOf(VentoyHubConfig()) }
    var rawJsonText by remember { mutableStateOf(VentoyConfigHubJson.applyConfig(null, VentoyHubConfig())) }
    var rawJsonDirty by remember { mutableStateOf(false) }
    var rawJsonError by remember { mutableStateOf<String?>(null) }

    var menuSubTab by remember { mutableIntStateOf(0) } // 0=Alias, 1=Tip, 2=Sembunyikan, 3=Memdisk
    var pendingDeleteTheme by remember { mutableStateOf<VentoyInstalledTheme?>(null) }

    LaunchedEffect(scan) {
        if (scan != null && canSaveToUsb) {
            hubConfig = scan.config
            rawJsonText = scan.rawJson
            rawJsonDirty = false
            rawJsonError = scan.jsonParseError
        }
    }

    fun updateStructured(next: VentoyHubConfig) {
        hubConfig = next
        if (!rawJsonDirty) {
            val base = if (canSaveToUsb && scan?.jsonParseError == null) scan?.rawJson else null
            rawJsonText = runCatching { VentoyConfigHubJson.applyConfig(base, next) }
                .getOrElse { VentoyConfigHubJson.applyConfig(null, next) }
            rawJsonError = null
        }
    }

    fun currentExportJson(): String? {
        if (rawJsonDirty) {
            return runCatching { VentoyConfigHubJson.validateAndFormat(rawJsonText) }.getOrElse {
                rawJsonError = it.message ?: "JSON tidak valid."
                null
            }
        }
        val base = if (canSaveToUsb && scan?.jsonParseError == null) scan?.rawJson else null
        return runCatching { VentoyConfigHubJson.applyConfig(base, hubConfig) }
            .getOrElse { VentoyConfigHubJson.applyConfig(null, hubConfig) }
    }

    SektorAnimatedDialog(
        onDismissRequest = onDismiss,
        canDismiss = !isBusy
    ) { dismiss ->
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 720.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Config Hub & Tema Ventoy",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = when {
                            !canSaveToUsb -> "Mode offline (simpan ke HP)"
                            scan == null -> "Memindai /ventoy/..."
                            scan.hasExistingJson -> "${scan.partition.fsLabel} · ${scan.isoPaths.size} ISO · ${scan.installedThemes.size} tema"
                            else -> "${scan.partition.fsLabel} · ventoy.json baru · ${scan.isoPaths.size} ISO"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (canSaveToUsb) {
                        IconButton(onClick = onRefresh, enabled = !busy, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.Refresh, contentDescription = "Muat ulang", modifier = Modifier.size(19.dp))
                        }
                    }
                    IconButton(onClick = dismiss, enabled = !isBusy, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Tutup", modifier = Modifier.size(19.dp))
                    }
                }

                if (state.isLoading) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (state.error != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(state.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }

                Spacer(modifier = Modifier.height(10.dp))

                // 4 top tabs
                GlassSegmentedTabs(
                    titles = listOf("Kontrol", "Tema", "Menu", "JSON"),
                    selectedIndex = activeTab,
                    enabled = true,
                    onSelect = { activeTab = it },
                    height = 40.dp
                )

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider()

                AnimatedContent(
                    targetState = activeTab,
                    transitionSpec = { SektorMotion.subTabTransition(targetState > initialState) },
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth(),
                    label = "configHubTab"
                ) { tab ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (tab) {
                        0 -> ControlTabContent(
                            config = hubConfig,
                            isoPaths = scan?.isoPaths.orEmpty(),
                            enabled = !busy,
                            onChange = ::updateStructured
                        )
                        1 -> ThemeTabContent(
                            config = hubConfig,
                            canSaveToUsb = canSaveToUsb,
                            installedThemes = scan?.installedThemes.orEmpty(),
                            enabled = !busy,
                            onChange = ::updateStructured,
                            onInstallPreset = onInstallThemePreset,
                            onPickArchive = onPickThemeArchive,
                            onPickWallpaper = onPickThemeWallpaper,
                            onDeleteTheme = { pendingDeleteTheme = it }
                        )
                        2 -> MenuTabContent(
                            subTab = menuSubTab,
                            onSubTabChange = { menuSubTab = it },
                            config = hubConfig,
                            isoPaths = scan?.isoPaths.orEmpty(),
                            enabled = !busy,
                            onChange = ::updateStructured
                        )
                        3 -> RawJsonTabContent(
                            rawJson = rawJsonText,
                            isDirty = rawJsonDirty,
                            error = rawJsonError,
                            enabled = !busy,
                            onTextChange = {
                                rawJsonText = it
                                rawJsonDirty = true
                                rawJsonError = null
                            },
                            onFormatAndApply = {
                                runCatching {
                                    val formatted = VentoyConfigHubJson.validateAndFormat(rawJsonText)
                                    val parsed = VentoyConfigHubJson.parseConfig(formatted)
                                    rawJsonText = formatted
                                    hubConfig = parsed
                                    rawJsonDirty = false
                                    rawJsonError = null
                                }.onFailure {
                                    rawJsonError = it.message ?: "JSON tidak valid."
                                }
                            },
                            onCopy = { clipboard.setText(AnnotatedString(rawJsonText)) },
                            onResetFromForm = {
                                val base = if (canSaveToUsb && scan?.jsonParseError == null) scan?.rawJson else null
                                rawJsonText = runCatching { VentoyConfigHubJson.applyConfig(base, hubConfig) }
                                    .getOrElse { VentoyConfigHubJson.applyConfig(null, hubConfig) }
                                rawJsonDirty = false
                                rawJsonError = null
                            }
                        )
                    }
                }
                }

                HorizontalDivider()
                Spacer(modifier = Modifier.height(8.dp))

                if (rawJsonError != null && activeTab != 3) {
                    Text(
                        text = "Error JSON: $rawJsonError",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            currentExportJson()?.let(onSaveToPhone)
                        },
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.weight(1f).height(38.dp)
                    ) {
                        Text("Simpan ke HP", fontSize = 12.sp, maxLines = 1)
                    }
                    if (canSaveToUsb) {
                        Button(
                            onClick = {
                                if (rawJsonDirty) {
                                    val formatted = currentExportJson() ?: return@Button
                                    onSaveRawJsonToUsb(formatted)
                                    rawJsonDirty = false
                                } else {
                                    onSaveConfigToUsb(hubConfig)
                                }
                            },
                            enabled = usbReady,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(38.dp)
                        ) {
                            Text("Simpan ke USB", fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }

    pendingDeleteTheme?.let { theme ->
        AlertDialog(
            onDismissRequest = { pendingDeleteTheme = null },
            title = { Text("Hapus Tema?") },
            text = {
                Text("Folder '${theme.dirPath}' (${theme.fileCount} file, ${Formatters.formatBytes(theme.totalBytes)}) akan dihapus permanen. Jika tema sedang aktif, pengaturan tema di ventoy.json akan dikosongkan.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteTheme = null
                        onDeleteTheme(theme)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Hapus") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTheme = null }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun HubTabPill(
    label: String,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    if (selected) {
        FilledTonalButton(
            onClick = onClick,
            modifier = modifier.height(34.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
        ) { Text(label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier.height(34.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
        ) { Text(label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun HubSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> HubDropdown(
    label: String,
    selectedLabel: String,
    options: List<Pair<T, String>>,
    enabled: Boolean,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { if (enabled) expanded = it }) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    }
                )
            }
        }
    }
}

@Composable
private fun ControlTabContent(
    config: VentoyHubConfig,
    isoPaths: List<String>,
    enabled: Boolean,
    onChange: (VentoyHubConfig) -> Unit
) {
    val c = config.control
    HubSwitchRow(
        title = "Bypass cek Windows 11",
        subtitle = "Lewati TPM, Secure Boot, RAM & CPU (VTOY_WIN11_BYPASS_CHECK).",
        checked = c.win11BypassCheck,
        enabled = enabled,
        onCheckedChange = { onChange(config.copy(control = c.copy(win11BypassCheck = it))) }
    )
    HubSwitchRow(
        title = "Bypass akun Microsoft (NRO)",
        subtitle = "Izinkan akun lokal saat setup Win11 (VTOY_WIN11_BYPASS_NRO).",
        checked = c.win11BypassNro,
        enabled = enabled,
        onCheckedChange = { onChange(config.copy(control = c.copy(win11BypassNro = it))) }
    )
    HubSwitchRow(
        title = "Remount partisi ISO di Linux",
        subtitle = "Buka akses baca/tulis partisi Ventoy saat sesi Live Linux (VTOY_LINUX_REMOUNT).",
        checked = c.linuxRemount,
        enabled = enabled,
        onCheckedChange = { onChange(config.copy(control = c.copy(linuxRemount = it))) }
    )
    HubSwitchRow(
        title = "Menu boot sekunder",
        subtitle = "Tampilkan pilihan normal/grub2/wimboot (VTOY_SECONDARY_BOOT_MENU).",
        checked = c.secondaryBootMenu,
        enabled = enabled,
        onCheckedChange = { onChange(config.copy(control = c.copy(secondaryBootMenu = it))) }
    )
    HubSwitchRow(
        title = "Mode TreeView",
        subtitle = "Kelompokkan ISO berdasarkan folder (VTOY_TREE_VIEW_MENU_STYLE).",
        checked = c.treeViewMode,
        enabled = enabled,
        onCheckedChange = { onChange(config.copy(control = c.copy(treeViewMode = it))) }
    )
    HubSwitchRow(
        title = "Sortir sensitif huruf",
        subtitle = "Bedakan huruf besar/kecil (VTOY_SORT_CASE_SENSITIVE).",
        checked = c.sortCaseSensitive,
        enabled = enabled,
        onCheckedChange = { onChange(config.copy(control = c.copy(sortCaseSensitive = it))) }
    )
    HubSwitchRow(
        title = "Sembunyikan file ._*",
        subtitle = "Filter file metadata macOS (VTOY_FILT_DOT_UNDERSCORE_FILE).",
        checked = c.filterDotUnderscore,
        enabled = enabled,
        onCheckedChange = { onChange(config.copy(control = c.copy(filterDotUnderscore = it))) }
    )

    HubDropdown(
        label = "Timeout Menu Boot",
        selectedLabel = HUB_TIMEOUT_OPTIONS.firstOrNull { it.first == c.menuTimeoutSeconds }?.second ?: "${c.menuTimeoutSeconds} detik",
        options = HUB_TIMEOUT_OPTIONS,
        enabled = enabled,
        onSelect = { onChange(config.copy(control = c.copy(menuTimeoutSeconds = it))) }
    )

    val defaultIsoOptions = listOf("" to "— Tidak ada (Default) —") + isoPaths.map { it to it }
    HubDropdown(
        label = "ISO Default (VTOY_DEFAULT_IMAGE)",
        selectedLabel = c.defaultImage.ifEmpty { "— Tidak ada (Default) —" },
        options = defaultIsoOptions,
        enabled = enabled,
        onSelect = { onChange(config.copy(control = c.copy(defaultImage = it))) }
    )

    OutlinedTextField(
        value = c.defaultSearchRoot,
        onValueChange = { onChange(config.copy(control = c.copy(defaultSearchRoot = it))) },
        enabled = enabled,
        singleLine = true,
        label = { Text("Folder Pencarian ISO (opsional)") },
        placeholder = { Text("Contoh: /ISO (kosong = seluruh drive)") },
        modifier = Modifier.fillMaxWidth()
    )

    HubDropdown(
        label = "Kedalaman Pencarian Maksimal",
        selectedLabel = HUB_SEARCH_LEVEL_OPTIONS.firstOrNull { it.first == c.maxSearchLevel }?.second ?: c.maxSearchLevel,
        options = HUB_SEARCH_LEVEL_OPTIONS,
        enabled = enabled,
        onSelect = { onChange(config.copy(control = c.copy(maxSearchLevel = it))) }
    )

    HubDropdown(
        label = "Layout Keyboard Boot",
        selectedLabel = HUB_KBD_OPTIONS.firstOrNull { it.first.equals(c.keyboardLayout, ignoreCase = true) }?.second
            ?: c.keyboardLayout.ifEmpty { "Bawaan (US)" },
        options = HUB_KBD_OPTIONS,
        enabled = enabled,
        onSelect = { onChange(config.copy(control = c.copy(keyboardLayout = it))) }
    )
}

private fun parseColorOrNull(hex: String): Color? {
    val clean = hex.trim().removePrefix("#")
    if (clean.length != 6) return null
    val rgb = clean.toIntOrNull(16) ?: return null
    return Color(0xFF000000.toInt() or rgb)
}

@Composable
private fun ThemeTabContent(
    config: VentoyHubConfig,
    canSaveToUsb: Boolean,
    installedThemes: List<VentoyInstalledTheme>,
    enabled: Boolean,
    onChange: (VentoyHubConfig) -> Unit,
    onInstallPreset: (VentoyThemePreset) -> Unit,
    onPickArchive: () -> Unit,
    onPickWallpaper: (VentoyInstalledTheme) -> Unit,
    onDeleteTheme: (VentoyInstalledTheme) -> Unit
) {
    val t = config.theme

    if (!canSaveToUsb) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
        ) {
            Text(
                text = "Colokkan drive USB Ventoy untuk memindai, memasang preset, mengimpor arsip tema (.zip/.tar.gz), atau mengganti wallpaper. Anda tetap bisa mengatur gfxmode & mode tampilan secara offline.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(10.dp)
            )
        }
    }

    // Active theme status
    val activeLabel = t.file.ifEmpty { "Tema Bawaan Ventoy" }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Tema Aktif", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(activeLabel, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (t.fonts.isNotEmpty()) {
                    Text("${t.fonts.size} font .pf2 terdaftar", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (t.file.isNotEmpty()) {
                TextButton(
                    onClick = { onChange(config.copy(theme = t.copy(file = "", fonts = emptyList()))) },
                    enabled = enabled
                ) { Text("Reset", fontSize = 12.sp) }
            }
        }
    }

    HubDropdown(
        label = "Resolusi Layar (gfxmode)",
        selectedLabel = t.gfxmode.ifEmpty { "1920x1080" },
        options = HUB_GFXMODE_OPTIONS.map { it to it },
        enabled = enabled,
        onSelect = { onChange(config.copy(theme = t.copy(gfxmode = it))) }
    )

    HubDropdown(
        label = "Mode Tampilan",
        selectedLabel = HUB_DISPLAY_MODE_OPTIONS.firstOrNull { it.first.equals(t.displayMode, ignoreCase = true) }?.second ?: t.displayMode,
        options = HUB_DISPLAY_MODE_OPTIONS,
        enabled = enabled,
        onSelect = { onChange(config.copy(theme = t.copy(displayMode = it))) }
    )

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = t.ventoyLeft,
            onValueChange = { onChange(config.copy(theme = t.copy(ventoyLeft = it))) },
            enabled = enabled,
            singleLine = true,
            label = { Text("Kiri", fontSize = 11.sp) },
            placeholder = { Text("5%") },
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = t.ventoyTop,
            onValueChange = { onChange(config.copy(theme = t.copy(ventoyTop = it))) },
            enabled = enabled,
            singleLine = true,
            label = { Text("Atas", fontSize = 11.sp) },
            placeholder = { Text("95%") },
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = t.ventoyColor,
            onValueChange = { onChange(config.copy(theme = t.copy(ventoyColor = it))) },
            enabled = enabled,
            singleLine = true,
            label = { Text("Warna", fontSize = 11.sp) },
            placeholder = { Text("#ffffff") },
            modifier = Modifier.weight(1.2f)
        )
    }

    if (canSaveToUsb) {
        HorizontalDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Tema Terpasang (${installedThemes.size})", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Button(
                onClick = onPickArchive,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Text("Impor .zip / .tar.gz", fontSize = 11.sp)
            }
        }

        if (installedThemes.isEmpty()) {
            Text(
                text = "Belum ada tema di /ventoy/themes/. Pasang preset di bawah atau impor arsip tema GRUB2.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            installedThemes.forEach { theme ->
                val isActive = t.file.isNotBlank() &&
                    UsbFileManager.normalizePath(t.file).equals(UsbFileManager.normalizePath(theme.themeTxtPath), ignoreCase = true)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isActive) 0.7f else 0.4f),
                    border = BorderStroke(
                        width = if (isActive) 1.5.dp else 1.dp,
                        color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    )
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = theme.name + if (isActive) " (Aktif)" else "",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${theme.fileCount} file · ${Formatters.formatBytes(theme.totalBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (theme.fontPaths.isNotEmpty()) {
                            Text("${theme.fontPaths.size} font .pf2", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            if (!isActive) {
                                TextButton(
                                    onClick = {
                                        onChange(config.copy(theme = t.copy(file = theme.themeTxtPath, fonts = theme.fontPaths)))
                                    },
                                    enabled = enabled,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(30.dp)
                                ) { Text("Aktifkan", fontSize = 12.sp) }
                            }
                            TextButton(
                                onClick = { onPickWallpaper(theme) },
                                enabled = enabled,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(30.dp)
                            ) { Text("Wallpaper", fontSize = 12.sp) }
                            TextButton(
                                onClick = { onDeleteTheme(theme) },
                                enabled = enabled,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(30.dp)
                            ) { Text("Hapus", fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }

        HorizontalDivider()
        Text("Preset Bawaan (Ringan)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        VentoyThemePreset.entries.forEach { preset ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(parseColorOrNull(preset.bgHex) ?: Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(parseColorOrNull(preset.accentHex) ?: Color.Cyan)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(preset.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(preset.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilledTonalButton(
                        onClick = { onInstallPreset(preset) },
                        enabled = enabled,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(30.dp)
                    ) { Text("Pasang", fontSize = 11.sp) }
                }
            }
        }
    }
}

@Composable
private fun MenuTabContent(
    subTab: Int,
    onSubTabChange: (Int) -> Unit,
    config: VentoyHubConfig,
    isoPaths: List<String>,
    enabled: Boolean,
    onChange: (VentoyHubConfig) -> Unit
) {
    val subLabels = listOf(
        "Alias (${config.aliases.size})",
        "Tip (${config.tips.size})",
        "Sembunyi (${config.blacklist.size})",
        "Memdisk (${config.autoMemdisk.size})"
    )
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        subLabels.forEachIndexed { idx, label ->
            HubTabPill(label = label, selected = subTab == idx, modifier = Modifier.weight(1f)) {
                onSubTabChange(idx)
            }
        }
    }

    var pickedIso by remember { mutableStateOf(isoPaths.firstOrNull().orEmpty()) }
    var valueText by remember { mutableStateOf("") }

    if (isoPaths.isNotEmpty()) {
        HubDropdown(
            label = "Pilih ISO",
            selectedLabel = pickedIso.ifEmpty { "— Pilih ISO —" },
            options = isoPaths.map { it to it },
            enabled = enabled,
            onSelect = { pickedIso = it }
        )
    }
    OutlinedTextField(
        value = pickedIso,
        onValueChange = { pickedIso = it },
        enabled = enabled,
        singleLine = true,
        label = { Text("Path File ISO (contoh: /ubuntu.iso)") },
        modifier = Modifier.fillMaxWidth()
    )

    if (subTab == 0 || subTab == 1) {
        OutlinedTextField(
            value = valueText,
            onValueChange = { valueText = it },
            enabled = enabled,
            singleLine = subTab == 0,
            label = { Text(if (subTab == 0) "Nama Tampilan (Alias)" else "Teks Petunjuk (Tip)") },
            modifier = Modifier.fillMaxWidth()
        )
    }

    Button(
        onClick = {
            val path = pickedIso.trim()
            if (path.isEmpty()) return@Button
            when (subTab) {
                0 -> {
                    val alias = valueText.trim()
                    if (alias.isNotEmpty()) {
                        val next = config.aliases.filterNot {
                            UsbFileManager.normalizePath(it.image).equals(UsbFileManager.normalizePath(path), ignoreCase = true)
                        } + VentoyMenuAlias(path, alias)
                        onChange(config.copy(aliases = next))
                        valueText = ""
                    }
                }
                1 -> {
                    val tip = valueText.trim()
                    if (tip.isNotEmpty()) {
                        val next = config.tips.filterNot {
                            UsbFileManager.normalizePath(it.image).equals(UsbFileManager.normalizePath(path), ignoreCase = true)
                        } + VentoyMenuTip(path, tip)
                        onChange(config.copy(tips = next))
                        valueText = ""
                    }
                }
                2 -> {
                    val norm = UsbFileManager.normalizePath(path)
                    if (config.blacklist.none { UsbFileManager.normalizePath(it).equals(norm, ignoreCase = true) }) {
                        onChange(config.copy(blacklist = config.blacklist + norm))
                    }
                }
                3 -> {
                    val norm = UsbFileManager.normalizePath(path)
                    if (config.autoMemdisk.none { UsbFileManager.normalizePath(it).equals(norm, ignoreCase = true) }) {
                        onChange(config.copy(autoMemdisk = config.autoMemdisk + norm))
                    }
                }
            }
        },
        enabled = enabled && pickedIso.isNotBlank() && (subTab >= 2 || valueText.isNotBlank()),
        modifier = Modifier.fillMaxWidth().height(36.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
    ) {
        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("Tambah", fontSize = 12.sp)
    }

    HorizontalDivider()

    when (subTab) {
        0 -> {
            if (config.aliases.isEmpty()) {
                Text("Belum ada alias menu.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            config.aliases.forEachIndexed { idx, item ->
                MenuEntryRow(
                    title = item.alias,
                    subtitle = item.image,
                    enabled = enabled,
                    onDelete = { onChange(config.copy(aliases = config.aliases.filterIndexed { i, _ -> i != idx })) }
                )
            }
        }
        1 -> {
            if (config.tips.isEmpty()) {
                Text("Belum ada tip menu.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            config.tips.forEachIndexed { idx, item ->
                MenuEntryRow(
                    title = item.tip,
                    subtitle = item.image,
                    enabled = enabled,
                    onDelete = { onChange(config.copy(tips = config.tips.filterIndexed { i, _ -> i != idx })) }
                )
            }
        }
        2 -> {
            if (config.blacklist.isEmpty()) {
                Text("Belum ada file yang disembunyikan.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            config.blacklist.forEachIndexed { idx, path ->
                MenuEntryRow(
                    title = path,
                    subtitle = "Disembunyikan dari daftar boot",
                    enabled = enabled,
                    onDelete = { onChange(config.copy(blacklist = config.blacklist.filterIndexed { i, _ -> i != idx })) }
                )
            }
        }
        3 -> {
            if (config.autoMemdisk.isEmpty()) {
                Text("Belum ada file auto-memdisk.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            config.autoMemdisk.forEachIndexed { idx, path ->
                MenuEntryRow(
                    title = path,
                    subtitle = "Boot otomatis dalam mode memdisk",
                    enabled = enabled,
                    onDelete = { onChange(config.copy(autoMemdisk = config.autoMemdisk.filterIndexed { i, _ -> i != idx })) }
                )
            }
        }
    }
}

@Composable
private fun MenuEntryRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onDelete, enabled = enabled, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Default.Delete, contentDescription = "Hapus", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun RawJsonTabContent(
    rawJson: String,
    isDirty: Boolean,
    error: String?,
    enabled: Boolean,
    onTextChange: (String) -> Unit,
    onFormatAndApply: () -> Unit,
    onCopy: () -> Unit,
    onResetFromForm: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (isDirty) "Diedit manual" else "Sinkron dengan form",
            style = MaterialTheme.typography.labelSmall,
            color = if (isDirty) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onFormatAndApply, enabled = enabled, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(28.dp)) {
            Text("Format", fontSize = 11.sp)
        }
        TextButton(onClick = onCopy, enabled = enabled, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(28.dp)) {
            Text("Salin", fontSize = 11.sp)
        }
        if (isDirty) {
            TextButton(onClick = onResetFromForm, enabled = enabled, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(28.dp)) {
                Text("Reset", fontSize = 11.sp)
            }
        }
    }

    if (error != null) {
        Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }

    OutlinedTextField(
        value = rawJson,
        onValueChange = onTextChange,
        enabled = enabled,
        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp),
        isError = error != null,
        minLines = 12,
        maxLines = 22,
        modifier = Modifier.fillMaxWidth()
    )
}
