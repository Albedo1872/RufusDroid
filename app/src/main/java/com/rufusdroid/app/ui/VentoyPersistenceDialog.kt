package com.rufusdroid.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rufusdroid.app.engine.Formatters
import com.rufusdroid.app.engine.UsbFileManager
import com.rufusdroid.app.engine.VentoyDatFile
import com.rufusdroid.app.engine.VentoyPersistenceEngine
import com.rufusdroid.app.engine.VentoyPersistenceLink
import com.rufusdroid.app.engine.VentoyPersistencePreset
import com.rufusdroid.app.engine.VentoyPersistenceRequest
import com.rufusdroid.app.engine.VentoyPersistenceScanResult

data class VentoyPersistenceUiState(
    val isLoading: Boolean = false,
    val scan: VentoyPersistenceScanResult? = null,
    val error: String? = null
)

private val QUICK_SIZES_ROW1 = listOf(
    256L to "256 MB",
    512L to "512 MB",
    1024L to "1 GB",
    2048L to "2 GB"
)

private val QUICK_SIZES_ROW2 = listOf(
    4096L to "4 GB",
    8192L to "8 GB",
    16384L to "16 GB"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VentoyPersistenceDialog(
    state: VentoyPersistenceUiState,
    isBusy: Boolean,
    onRefresh: () -> Unit,
    onCreate: (VentoyPersistenceRequest) -> Unit,
    onRelink: (backendPath: String, oldImagePath: String?, newImagePath: String, autoSelect: Boolean) -> Unit,
    onUnlink: (backendPath: String, imagePath: String?) -> Unit,
    onDelete: (backendPath: String) -> Unit,
    onDismiss: () -> Unit
) {
    val scan = state.scan
    val busy = state.isLoading || isBusy
    val isFat32 = scan?.let { VentoyPersistenceEngine.isFat32(it.partition) } == true

    var activeTab by remember { mutableIntStateOf(0) }
    var preset by remember { mutableStateOf(VentoyPersistencePreset.UBUNTU) }
    var presetExpanded by remember { mutableStateOf(false) }
    var customLabel by remember { mutableStateOf("persistence") }
    var customConf by remember { mutableStateOf(false) }
    var sizeMbText by remember { mutableStateOf("1024") }
    var selectedIso by remember { mutableStateOf<String?>(null) }
    var isoExpanded by remember { mutableStateOf(false) }
    var fileNameText by remember { mutableStateOf(preset.defaultFileName) }
    var fileNameManuallyEdited by remember { mutableStateOf(false) }
    var overwriteExisting by remember { mutableStateOf(false) }
    var autoSelect by remember { mutableStateOf(true) }

    var pendingRelink by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var pendingDelete by remember { mutableStateOf<VentoyDatFile?>(null) }

    val effectiveLabel = if (preset == VentoyPersistencePreset.CUSTOM) customLabel.trim() else preset.volumeLabel
    val effectiveConf = if (preset == VentoyPersistencePreset.CUSTOM) customConf else preset.createPersistenceConf
    val parsedSizeMb = sizeMbText.trim().toLongOrNull()
    val sizeBytes = (parsedSizeMb ?: 0L).coerceAtLeast(0L) * 1024L * 1024L
    val sanitizedName = VentoyPersistenceEngine.sanitizeDatFileName(fileNameText)
    val matchingExisting = scan?.datFiles?.firstOrNull { it.name.equals(sanitizedName, ignoreCase = true) }

    val validationError = remember(scan, sanitizedName, parsedSizeMb, effectiveLabel, overwriteExisting, matchingExisting) {
        if (scan == null) {
            "Menunggu hasil pemindaian partisi Ventoy..."
        } else if (parsedSizeMb == null || parsedSizeMb <= 0L) {
            "Masukkan ukuran angka dalam MB."
        } else if (matchingExisting != null && !overwriteExisting) {
            "File /persistence/$sanitizedName sudah ada. Centang timpa atau ganti nama."
        } else {
            val effectiveFree = if (matchingExisting != null && scan.totalBytes > 0L) {
                scan.freeBytes + matchingExisting.sizeBytes
            } else if (scan.totalBytes > 0L) {
                scan.freeBytes
            } else null
            VentoyPersistenceEngine.validateRequest(
                request = VentoyPersistenceRequest(
                    fileName = sanitizedName,
                    sizeBytes = parsedSizeMb * 1024L * 1024L,
                    volumeLabel = effectiveLabel,
                    createPersistenceConf = effectiveConf,
                    imagePath = selectedIso,
                    overwriteExisting = overwriteExisting,
                    autoSelect = autoSelect
                ),
                partition = scan.partition,
                freeBytes = effectiveFree
            )
        }
    }

    val installedCount = scan?.datFiles?.size ?: 0

    Dialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 700.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Persistence Wizard (.dat)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = if (scan != null) {
                            "${scan.partition.fsLabel} · Bebas ${Formatters.formatBytes(scan.freeBytes)}"
                        } else {
                            "Memindai partisi Ventoy..."
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onRefresh, enabled = !busy, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Refresh, contentDescription = "Muat ulang", modifier = Modifier.size(19.dp))
                    }
                    IconButton(onClick = onDismiss, enabled = !isBusy, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Tutup", modifier = Modifier.size(19.dp))
                    }
                }

                if (state.isLoading) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (state.error != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = state.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (activeTab == 0) {
                        FilledTonalButton(
                            onClick = { activeTab = 0 },
                            modifier = Modifier.weight(1f).height(34.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) { Text("Buat Baru", fontSize = 12.sp, maxLines = 1) }
                        OutlinedButton(
                            onClick = { activeTab = 1 },
                            modifier = Modifier.weight(1f).height(34.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) { Text("Terpasang ($installedCount)", fontSize = 12.sp, maxLines = 1) }
                    } else {
                        OutlinedButton(
                            onClick = { activeTab = 0 },
                            modifier = Modifier.weight(1f).height(34.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) { Text("Buat Baru", fontSize = 12.sp, maxLines = 1) }
                        FilledTonalButton(
                            onClick = { activeTab = 1 },
                            modifier = Modifier.weight(1f).height(34.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) { Text("Terpasang ($installedCount)", fontSize = 12.sp, maxLines = 1) }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider()

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (activeTab == 0) {
                        // Preset dropdown
                        ExposedDropdownMenuBox(
                            expanded = presetExpanded,
                            onExpandedChange = { if (!busy) presetExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = preset.displayName,
                                onValueChange = {},
                                readOnly = true,
                                enabled = !busy,
                                label = { Text("Preset Distro") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = presetExpanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            )
                            ExposedDropdownMenu(
                                expanded = presetExpanded,
                                onDismissRequest = { presetExpanded = false }
                            ) {
                                VentoyPersistencePreset.entries.forEach { p ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(p.displayName, style = MaterialTheme.typography.bodyMedium)
                                                val meta = if (p == VentoyPersistencePreset.CUSTOM) {
                                                    "Atur label & persistence.conf sendiri"
                                                } else if (p.createPersistenceConf) {
                                                    "Label: ${p.volumeLabel} · + /persistence.conf"
                                                } else {
                                                    "Label: ${p.volumeLabel}"
                                                }
                                                Text(
                                                    meta,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = {
                                            preset = p
                                            presetExpanded = false
                                            if (!fileNameManuallyEdited) {
                                                fileNameText = VentoyPersistenceEngine.suggestDatFileName(selectedIso, p)
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        if (preset == VentoyPersistencePreset.CUSTOM) {
                            OutlinedTextField(
                                value = customLabel,
                                onValueChange = { customLabel = it.take(16) },
                                enabled = !busy,
                                singleLine = true,
                                label = { Text("Label Volume ext4 (maks. 16)") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = customConf,
                                    onCheckedChange = { customConf = it },
                                    enabled = !busy
                                )
                                Text("Buat /persistence.conf (berisi \"/ union\")", style = MaterialTheme.typography.bodySmall)
                            }
                        } else {
                            val hint = if (effectiveConf) {
                                "Label ext4: \"$effectiveLabel\" · otomatis membuat /persistence.conf (\"/ union\")."
                            } else {
                                "Label ext4: \"$effectiveLabel\"."
                            }
                            Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        // Size quick chips
                        Text("Ukuran File Persistensi", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            QUICK_SIZES_ROW1.forEach { (mb, label) ->
                                val selected = parsedSizeMb == mb
                                val allowed = !busy && (!isFat32 || mb <= VentoyPersistenceEngine.FAT32_SAFE_MAX_MB)
                                SizeChipButton(label, selected, allowed, Modifier.weight(1f)) {
                                    sizeMbText = mb.toString()
                                }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            QUICK_SIZES_ROW2.forEach { (mb, label) ->
                                val selected = parsedSizeMb == mb
                                val allowed = !busy && (!isFat32 || mb <= VentoyPersistenceEngine.FAT32_SAFE_MAX_MB)
                                SizeChipButton(label, selected, allowed, Modifier.weight(1f)) {
                                    sizeMbText = mb.toString()
                                }
                            }
                        }

                        OutlinedTextField(
                            value = sizeMbText,
                            onValueChange = { v -> sizeMbText = v.filter { it.isDigit() }.take(6) },
                            enabled = !busy,
                            singleLine = true,
                            label = { Text("Ukuran Kustom (MB)") },
                            supportingText = {
                                val helper = if (isFat32) {
                                    "Batas FAT32: maks. ${VentoyPersistenceEngine.FAT32_SAFE_MAX_MB} MB (< 4 GB)."
                                } else {
                                    "1024 MB = 1 GB · Minimal 16 MB, maksimal 65536 MB."
                                }
                                Text(helper)
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )

                        // ISO link dropdown
                        val isoList = scan?.isoPaths.orEmpty()
                        ExposedDropdownMenuBox(
                            expanded = isoExpanded,
                            onExpandedChange = { if (!busy) isoExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = selectedIso ?: "— Jangan tautkan dulu —",
                                onValueChange = {},
                                readOnly = true,
                                enabled = !busy,
                                singleLine = true,
                                label = { Text("Tautkan ke ISO (${isoList.size} ditemukan)") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = isoExpanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            )
                            ExposedDropdownMenu(
                                expanded = isoExpanded,
                                onDismissRequest = { isoExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("— Jangan tautkan dulu —") },
                                    onClick = {
                                        selectedIso = null
                                        isoExpanded = false
                                        if (!fileNameManuallyEdited) {
                                            fileNameText = VentoyPersistenceEngine.suggestDatFileName(null, preset)
                                        }
                                    }
                                )
                                isoList.forEach { isoPath ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                isoPath,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        onClick = {
                                            selectedIso = isoPath
                                            isoExpanded = false
                                            if (!fileNameManuallyEdited) {
                                                fileNameText = VentoyPersistenceEngine.suggestDatFileName(isoPath, preset)
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        // Target filename
                        OutlinedTextField(
                            value = fileNameText,
                            onValueChange = {
                                fileNameText = it
                                fileNameManuallyEdited = true
                            },
                            enabled = !busy,
                            singleLine = true,
                            label = { Text("Nama File di /persistence/") },
                            supportingText = {
                                Text("Tujuan: /persistence/$sanitizedName", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = overwriteExisting,
                                onCheckedChange = { overwriteExisting = it },
                                enabled = !busy
                            )
                            Text("Timpa jika file .dat sudah ada", style = MaterialTheme.typography.bodySmall)
                        }

                        if (selectedIso != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = autoSelect,
                                    onCheckedChange = { autoSelect = it },
                                    enabled = !busy
                                )
                                Text("Pilih otomatis saat boot (autosel)", style = MaterialTheme.typography.bodySmall)
                            }
                        }

                        if (validationError != null && scan != null) {
                            Text(
                                text = validationError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    } else {
                        // Tab 1: Installed .dat files and links
                        val datFiles = scan?.datFiles.orEmpty()
                        val links = scan?.links.orEmpty()
                        val datPathsLower = datFiles.map { UsbFileManager.normalizePath(it.path).lowercase() }.toSet()
                        val orphanLinks = links.filter { UsbFileManager.normalizePath(it.backendPath).lowercase() !in datPathsLower }

                        if (scan != null && datFiles.isEmpty() && orphanLinks.isEmpty()) {
                            Text(
                                text = "Belum ada file persistensi di /persistence/ maupun tautan di /ventoy/ventoy.json.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }

                        datFiles.forEach { dat ->
                            val datLinks = links.filter {
                                UsbFileManager.normalizePath(it.backendPath).equals(UsbFileManager.normalizePath(dat.path), ignoreCase = true)
                            }
                            DatFileCard(
                                dat = dat,
                                links = datLinks,
                                enabled = !busy,
                                hasIsos = scan?.isoPaths?.isNotEmpty() == true,
                                onRelink = { oldImg -> pendingRelink = Pair(dat.path, oldImg) },
                                onUnlink = { img -> onUnlink(dat.path, img) },
                                onDelete = { pendingDelete = dat }
                            )
                        }

                        if (orphanLinks.isNotEmpty()) {
                            Text(
                                text = "Tautan lain di ventoy.json",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                            orphanLinks.forEach { link ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(link.backendPath, fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("ISO: ${link.imagePath}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        TextButton(
                                            onClick = { onUnlink(link.backendPath, link.imagePath) },
                                            enabled = !busy
                                        ) { Text("Lepas", fontSize = 12.sp) }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss, enabled = !isBusy) {
                        Text(if (activeTab == 0) "Batal" else "Tutup")
                    }
                    if (activeTab == 0) {
                        Button(
                            onClick = {
                                onCreate(
                                    VentoyPersistenceRequest(
                                        fileName = sanitizedName,
                                        sizeBytes = sizeBytes,
                                        volumeLabel = effectiveLabel,
                                        createPersistenceConf = effectiveConf,
                                        imagePath = selectedIso,
                                        overwriteExisting = overwriteExisting,
                                        autoSelect = autoSelect
                                    )
                                )
                            },
                            enabled = !busy && validationError == null && sizeBytes > 0L
                        ) {
                            Text("Buat & Simpan")
                        }
                    }
                }
            }
        }
    }

    pendingRelink?.let { (backendPath, oldImg) ->
        RelinkIsoDialog(
            backendPath = backendPath,
            initialImage = oldImg,
            isoPaths = scan?.isoPaths.orEmpty(),
            onConfirm = { newImg, autosel ->
                pendingRelink = null
                onRelink(backendPath, oldImg, newImg, autosel)
            },
            onDismiss = { pendingRelink = null }
        )
    }

    pendingDelete?.let { dat ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Hapus File Persistensi?") },
            text = {
                Text("File '${dat.path}' (${Formatters.formatBytes(dat.sizeBytes)}) dan seluruh tautannya di /ventoy/ventoy.json akan dihapus permanen.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDelete = null
                        onDelete(dat.path)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Hapus") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun SizeChipButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    if (selected) {
        FilledTonalButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.height(32.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
        ) {
            Text(label, fontSize = 11.sp, maxLines = 1)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.height(32.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
        ) {
            Text(label, fontSize = 11.sp, maxLines = 1)
        }
    }
}

@Composable
private fun DatFileCard(
    dat: VentoyDatFile,
    links: List<VentoyPersistenceLink>,
    enabled: Boolean,
    hasIsos: Boolean,
    onRelink: (oldImagePath: String?) -> Unit,
    onUnlink: (imagePath: String) -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = dat.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = Formatters.formatBytes(dat.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (links.isEmpty()) {
                Text(
                    text = "Belum ditautkan ke ISO",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                links.forEach { link ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val suffix = if (link.autosel != null) " · autosel=${link.autosel}" else ""
                        Text(
                            text = "→ ${link.imagePath}$suffix",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { onUnlink(link.imagePath) },
                            enabled = enabled,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp)
                        ) { Text("Lepas", fontSize = 11.sp) }
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(
                    onClick = { onRelink(links.firstOrNull()?.imagePath) },
                    enabled = enabled && hasIsos,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text(if (links.isEmpty()) "Tautkan" else "Ubah ISO", fontSize = 12.sp)
                }
                TextButton(
                    onClick = onDelete,
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text("Hapus", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RelinkIsoDialog(
    backendPath: String,
    initialImage: String?,
    isoPaths: List<String>,
    onConfirm: (newImagePath: String, autoSelect: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var chosen by remember { mutableStateOf(initialImage?.takeIf { it in isoPaths } ?: isoPaths.firstOrNull() ?: "") }
    var expanded by remember { mutableStateOf(false) }
    var autoSelect by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tautkan ke ISO") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(backendPath, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { expanded = it }
                ) {
                    OutlinedTextField(
                        value = chosen.ifEmpty { "Tidak ada ISO ditemukan" },
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        label = { Text("Pilih File ISO") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        isoPaths.forEach { p ->
                            DropdownMenuItem(
                                text = { Text(p, fontFamily = FontFamily.Monospace, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                onClick = {
                                    chosen = p
                                    expanded = false
                                }
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = autoSelect, onCheckedChange = { autoSelect = it })
                    Text("Pilih otomatis saat boot (autosel)", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(chosen, autoSelect) }, enabled = chosen.isNotBlank()) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}
