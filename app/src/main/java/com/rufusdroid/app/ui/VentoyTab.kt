package com.rufusdroid.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rufusdroid.app.engine.PartitionScheme
import com.rufusdroid.app.engine.NativeBridge
import com.rufusdroid.app.engine.TargetFilesystem
import com.rufusdroid.app.engine.VentoyAssetMeta
import com.rufusdroid.app.engine.VentoyConfig
import com.rufusdroid.app.engine.VentoyDiskInfo
import com.rufusdroid.app.engine.VentoyOperation
import com.rufusdroid.app.engine.VentoyRequest

private val VENTOY_CLUSTER_OPTIONS = listOf(
    0 to "Otomatis (Default)",
    4 * 1024 to "4 KB",
    8 * 1024 to "8 KB",
    16 * 1024 to "16 KB",
    32 * 1024 to "32 KB",
    64 * 1024 to "64 KB",
    128 * 1024 to "128 KB"
)

private val TIMEOUT_OPTIONS = listOf(
    0 to "Mati",
    5 to "5 detik",
    10 to "10 detik",
    30 to "30 detik"
)

private val DISPLAY_MODE_OPTIONS = listOf(
    "GUI" to "GUI (Default)",
    "CLI" to "CLI (Teks)"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VentoyTab(
    packageMeta: VentoyAssetMeta?,
    diskInfo: VentoyDiskInfo?,
    request: VentoyRequest,
    config: VentoyConfig,
    isBusy: Boolean,
    canRun: Boolean,
    onRequestChange: (VentoyRequest) -> Unit,
    onConfigChange: (VentoyConfig) -> Unit,
    onAction: (VentoyOperation) -> Unit,
    onSaveConfigJson: (String) -> Unit,
    onSaveConfigToUsb: ((String) -> Unit)? = null,
    onOpenVentoyFolder: ((String) -> Unit)? = null,
    onCancelOperation: () -> Unit
) {
    var schemeExpanded by remember { mutableStateOf(false) }
    var fsExpanded by remember { mutableStateOf(false) }
    var clusterExpanded by remember { mutableStateOf(false) }
    var showConfigDialog by remember { mutableStateOf(false) }

    val hasAssets = packageMeta != null
    val needsUpdate = packageMeta != null && diskInfo != null && diskInfo.version != packageMeta.version

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Ventoy Multiboot", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Ventoy Dalam Paket", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = packageMeta?.version ?: "Tidak tersedia",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasAssets) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Ventoy Dalam Perangkat", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val deviceLabel = when {
                        diskInfo == null -> "Belum terinstal"
                        needsUpdate -> "${diskInfo.version} (ada update)"
                        else -> diskInfo.version
                    }
                    Text(
                        text = deviceLabel,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            diskInfo == null -> MaterialTheme.colorScheme.onSurfaceVariant
                            needsUpdate -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        }
                    )
                }

                if (diskInfo != null) {
                    val sbText = when (diskInfo.secureBoot) {
                        true -> "Aktif"
                        false -> "Nonaktif"
                        null -> "Tidak diketahui"
                    }
                    Text(
                        text = "Detail: ${diskInfo.scheme.name} · ${diskInfo.part1Fs ?: "?"} · Secure Boot: $sbText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (!hasAssets) {
                    Text(
                        "Aset resmi Ventoy belum dibundel (wajar jika APK di-compile lokal tanpa GitHub Actions).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ExposedDropdownMenuBox(
                    expanded = schemeExpanded,
                    onExpandedChange = { if (!isBusy) schemeExpanded = it }
                ) {
                    OutlinedTextField(
                        value = request.scheme.label,
                        onValueChange = {},
                        readOnly = true,
                        enabled = !isBusy,
                        label = { Text("*Tabel Partisi") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = schemeExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                        singleLine = true
                    )
                    ExposedDropdownMenu(
                        expanded = schemeExpanded,
                        onDismissRequest = { schemeExpanded = false }
                    ) {
                        PartitionScheme.entries.forEach { scheme ->
                            DropdownMenuItem(
                                text = { Text(scheme.label) },
                                onClick = {
                                    onRequestChange(request.copy(scheme = scheme))
                                    schemeExpanded = false
                                }
                            )
                        }
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = fsExpanded,
                    onExpandedChange = { if (!isBusy) fsExpanded = it }
                ) {
                    OutlinedTextField(
                        value = request.filesystem.label,
                        onValueChange = {},
                        readOnly = true,
                        enabled = !isBusy,
                        label = { Text("*Sistem File") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fsExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                        singleLine = true
                    )
                    ExposedDropdownMenu(
                        expanded = fsExpanded,
                        onDismissRequest = { fsExpanded = false }
                    ) {
                        val ntfsAvailable = NativeBridge.isLoaded
                        TargetFilesystem.entries.filter { it != TargetFilesystem.EXT4 }.forEach { fs ->
                            val enabled = fs != TargetFilesystem.NTFS || ntfsAvailable
                            val label = if (!enabled) "NTFS (engine native tidak tersedia)" else fs.label
                            DropdownMenuItem(
                                text = { Text(label) },
                                enabled = enabled,
                                onClick = {
                                    val cap64k = fs == TargetFilesystem.FAT32 || fs == TargetFilesystem.NTFS
                                    val nextCluster = if (cap64k && request.clusterSizeBytes > 64 * 1024) 0 else request.clusterSizeBytes
                                    onRequestChange(request.copy(filesystem = fs, clusterSizeBytes = nextCluster))
                                    fsExpanded = false
                                }
                            )
                        }
                    }
                }

                val visibleClusters = if (request.filesystem == TargetFilesystem.FAT32 || request.filesystem == TargetFilesystem.NTFS) {
                    VENTOY_CLUSTER_OPTIONS.filter { it.first <= 64 * 1024 }
                } else {
                    VENTOY_CLUSTER_OPTIONS
                }
                val clusterLabel = visibleClusters.firstOrNull { it.first == request.clusterSizeBytes }?.second
                    ?: "Otomatis (Default)"

                ExposedDropdownMenuBox(
                    expanded = clusterExpanded,
                    onExpandedChange = { if (!isBusy) clusterExpanded = it }
                ) {
                    OutlinedTextField(
                        value = clusterLabel,
                        onValueChange = {},
                        readOnly = true,
                        enabled = !isBusy,
                        label = { Text("*Ukuran Cluster") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = clusterExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                        singleLine = true
                    )
                    ExposedDropdownMenu(
                        expanded = clusterExpanded,
                        onDismissRequest = { clusterExpanded = false }
                    ) {
                        visibleClusters.forEach { (bytes, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    onRequestChange(request.copy(clusterSizeBytes = bytes))
                                    clusterExpanded = false
                                }
                            )
                        }
                    }
                }

                val sbToggleEnabled = !isBusy && (packageMeta?.nosbSupported != false)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = request.secureBoot || packageMeta?.nosbSupported == false,
                        onCheckedChange = { onRequestChange(request.copy(secureBoot = it)) },
                        enabled = sbToggleEnabled
                    )
                    Text("Dukungan Secure Boot", style = MaterialTheme.typography.bodyMedium)
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = request.align4k,
                        onCheckedChange = { onRequestChange(request.copy(align4k = it)) },
                        enabled = !isBusy
                    )
                    Text("*Sejajarkan partisi dengan 4K", style = MaterialTheme.typography.bodyMedium)
                }

                if (request.filesystem == TargetFilesystem.NTFS) {
                    Text(
                        "Catatan: Jika file manager HP tidak dapat membuka NTFS, gunakan exFAT atau tunggu pengelola file USB in-app di Tahap 4.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(
                    "Opsi bertanda bintang (*) hanya berlaku untuk proses Instal baru. Perbarui menjaga semua file ISO tetap aman.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )

                if (isBusy) {
                    Button(
                        onClick = onCancelOperation,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Batalkan Proses")
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onAction(VentoyOperation.INSTALL) },
                            enabled = canRun && hasAssets,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Build, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Instal")
                        }
                        FilledTonalButton(
                            onClick = { onAction(VentoyOperation.UPDATE) },
                            enabled = canRun && hasAssets && diskInfo != null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Perbarui")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onAction(VentoyOperation.CLEAN) },
                            enabled = canRun,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Bersihkan")
                        }
                        OutlinedButton(
                            onClick = { showConfigDialog = true },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Konfigurasi")
                        }
                    }
                    if (diskInfo != null && NativeBridge.isLoaded && onOpenVentoyFolder != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onOpenVentoyFolder("/ventoy") },
                                enabled = canRun,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Kelola /ventoy")
                            }
                            OutlinedButton(
                                onClick = { onOpenVentoyFolder("/") },
                                enabled = canRun,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Buka Partisi ISO")
                            }
                        }
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Cara pakai setelah Instal:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "Langsung buka tab File (atau klik Buka Partisi ISO) untuk menyalin file ISO, tema, dan ventoy.json ke partisi \"Ventoy\" tanpa cabut-colok — mendukung exFAT, FAT32, maupun NTFS.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "Aset bootloader resmi dari proyek Ventoy (GPLv3). Engine NTFS dari ntfs-3g (GPLv2+) & ext4 dari e2fsprogs (LGPLv2.1), UEFI:NTFS dari Rufus (GPLv3), FatFs (BSD-style).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showConfigDialog) {
        val usbSaver = if (diskInfo != null && canRun && NativeBridge.isLoaded) onSaveConfigToUsb else null
        VentoyConfigDialog(
            config = config,
            onConfigChange = onConfigChange,
            onSave = { json -> onSaveConfigJson(json) },
            onSaveToUsb = usbSaver,
            onDismiss = { showConfigDialog = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
@Composable
private fun VentoyConfigDialog(
    config: VentoyConfig,
    onConfigChange: (VentoyConfig) -> Unit,
    onSave: (String) -> Unit,
    onSaveToUsb: ((String) -> Unit)?,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var timeoutExpanded by remember { mutableStateOf(false) }
    var displayExpanded by remember { mutableStateOf(false) }
    val jsonPreview = remember(config) { config.toJson() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pusat Konfigurasi (ventoy.json)") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Simpan file ini ke folder /ventoy/ventoy.json di dalam partisi \"Ventoy\" (buat folder ventoy huruf kecil jika belum ada).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                ConfigSwitchRow(
                    title = "Bypass cek Windows 11",
                    subtitle = "Lewati cek TPM, Secure Boot, RAM, & CPU (VTOY_WIN11_BYPASS_CHECK).",
                    checked = config.win11BypassCheck,
                    onCheckedChange = { onConfigChange(config.copy(win11BypassCheck = it)) }
                )
                ConfigSwitchRow(
                    title = "Bypass akun Microsoft (NRO)",
                    subtitle = "Aktifkan akun lokal saat setup Win11 (VTOY_WIN11_BYPASS_NRO).",
                    checked = config.win11BypassNro,
                    onCheckedChange = { onConfigChange(config.copy(win11BypassNro = it)) }
                )

                val timeoutLabel = TIMEOUT_OPTIONS.firstOrNull { it.first == config.menuTimeoutSeconds }?.second ?: "Mati"
                ExposedDropdownMenuBox(expanded = timeoutExpanded, onExpandedChange = { timeoutExpanded = it }) {
                    OutlinedTextField(
                        value = timeoutLabel,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Timeout Menu Boot") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = timeoutExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                        singleLine = true
                    )
                    ExposedDropdownMenu(expanded = timeoutExpanded, onDismissRequest = { timeoutExpanded = false }) {
                        TIMEOUT_OPTIONS.forEach { (sec, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    onConfigChange(config.copy(menuTimeoutSeconds = sec))
                                    timeoutExpanded = false
                                }
                            )
                        }
                    }
                }

                val displayLabel = DISPLAY_MODE_OPTIONS.firstOrNull { it.first == config.displayMode }?.second ?: "GUI (Default)"
                ExposedDropdownMenuBox(expanded = displayExpanded, onExpandedChange = { displayExpanded = it }) {
                    OutlinedTextField(
                        value = displayLabel,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Mode Tampilan") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = displayExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                        singleLine = true
                    )
                    ExposedDropdownMenu(expanded = displayExpanded, onDismissRequest = { displayExpanded = false }) {
                        DISPLAY_MODE_OPTIONS.forEach { (mode, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    onConfigChange(config.copy(displayMode = mode))
                                    displayExpanded = false
                                }
                            )
                        }
                    }
                }

                ConfigSwitchRow(
                    title = "Mode TreeView",
                    subtitle = "Tampilkan ISO per folder (VTOY_TREE_VIEW_MENU_STYLE).",
                    checked = config.treeViewMode,
                    onCheckedChange = { onConfigChange(config.copy(treeViewMode = it)) }
                )
                ConfigSwitchRow(
                    title = "Sortir sensitif huruf",
                    subtitle = "Bedakan huruf besar/kecil saat mengurutkan ISO.",
                    checked = config.sortCaseSensitive,
                    onCheckedChange = { onConfigChange(config.copy(sortCaseSensitive = it)) }
                )

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Preview JSON", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    TextButton(
                        onClick = { clipboard.setText(AnnotatedString(jsonPreview)) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text("Copy", fontSize = 11.sp)
                    }
                }

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectionContainer {
                        Text(
                            text = jsonPreview.trimEnd(),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            lineHeight = 13.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (onSaveToUsb != null) {
                Button(
                    onClick = {
                        onSaveToUsb(jsonPreview)
                        onDismiss()
                    }
                ) {
                    Text("Simpan ke USB")
                }
            } else {
                Button(onClick = { onSave(jsonPreview) }) {
                    Text("Simpan ke HP")
                }
            }
        },
        dismissButton = {
            Row {
                if (onSaveToUsb != null) {
                    TextButton(onClick = { onSave(jsonPreview) }) {
                        Text("Simpan ke HP")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Tutup")
                }
            }
        }
    )
}

@Composable
private fun ConfigSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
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
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
