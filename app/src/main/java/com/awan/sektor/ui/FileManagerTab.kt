package com.awan.sektor.ui

import androidx.compose.runtime.Immutable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.awan.sektor.engine.Formatters
import com.awan.sektor.engine.NativeBridge
import com.awan.sektor.engine.UsbFileManager
import com.awan.sektor.engine.UsbFsEntry
import com.awan.sektor.engine.UsbPartitionInfo

enum class FsClipboardMode {
    MOVE,
    COPY
}

@Immutable
data class FsClipboard(
    val mode: FsClipboardMode,
    val partStartLba: Long,
    val srcDirPath: String,
    val entries: List<UsbFsEntry>
)

@Immutable
data class FileManagerUiState(
    val isLoading: Boolean = false,
    val partitions: List<UsbPartitionInfo> = emptyList(),
    val selectedPartition: UsbPartitionInfo? = null,
    val currentPath: String = "/",
    val entries: List<UsbFsEntry> = emptyList(),
    val totalBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val volumeLabel: String = "",
    val error: String? = null,
    val clipboard: FsClipboard? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileManagerTab(
    hasReadyDrive: Boolean,
    isServiceBusy: Boolean,
    highSpeed: Boolean,
    onHighSpeedChange: (Boolean) -> Unit,
    state: FileManagerUiState,
    onScanAndRefresh: () -> Unit,
    onSelectPartition: (UsbPartitionInfo) -> Unit,
    onNavigate: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameEntry: (UsbFsEntry, String) -> Unit,
    onDeleteEntries: (List<UsbFsEntry>) -> Unit,
    onImportFiles: () -> Unit,
    onOpenDownloadDialog: () -> Unit,
    onOpenEntry: (UsbFsEntry) -> Unit,
    onExportEntry: (UsbFsEntry) -> Unit,
    onSetClipboard: (FsClipboard?) -> Unit,
    onPasteClipboard: (FsClipboard) -> Unit
) {
    val busy = isServiceBusy || state.isLoading
    var partExpanded by remember { mutableStateOf(false) }
    var showMkdirDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var pendingDeleteList by remember { mutableStateOf<List<UsbFsEntry>>(emptyList()) }
    var pendingRename by remember { mutableStateOf<UsbFsEntry?>(null) }
    var renameText by remember { mutableStateOf("") }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedNames by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(state.selectedPartition?.startLba, state.currentPath, state.entries) {
        selectionMode = false
        selectedNames = emptySet()
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Header & Partition Selector Card
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "File Manager USB",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onScanAndRefresh, enabled = hasReadyDrive && !busy) {
                        if (state.isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Muat Ulang")
                        }
                    }
                }

                if (!NativeBridge.isLoaded) {
                    Text(
                        "Engine native tidak tersedia — File Manager dinonaktifkan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (!hasReadyDrive) {
                    Text(
                        "Colok drive USB OTG dan berikan izin akses terlebih dahulu.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (state.partitions.isEmpty() && !state.isLoading) {
                    Text(
                        state.error ?: "Belum ada partisi dimuat. Tekan tombol di bawah untuk memindai drive.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onScanAndRefresh,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Pindai Partisi USB")
                    }
                } else if (state.partitions.isNotEmpty()) {
                    val sel = state.selectedPartition
                    ExposedDropdownMenuBox(
                        expanded = partExpanded,
                        onExpandedChange = { if (!busy) partExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = sel?.let { "${it.displayTitle} · ${Formatters.formatBytes(it.sizeBytes)}" } ?: "Pilih partisi",
                            onValueChange = {},
                            readOnly = true,
                            enabled = !busy,
                            label = { Text("Partisi Aktif") },
                            textStyle = MaterialTheme.typography.bodyMedium,
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = partExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth(),
                            singleLine = false,
                            maxLines = 2
                        )
                        ExposedDropdownMenu(
                            expanded = partExpanded,
                            onDismissRequest = { partExpanded = false }
                        ) {
                            state.partitions.forEach { p ->
                                DropdownMenuItem(
                                    text = {
                                        Text("${p.displayTitle} (${Formatters.formatBytes(p.sizeBytes)}, ${p.scheme})")
                                    },
                                    enabled = p.isSupported,
                                    onClick = {
                                        partExpanded = false
                                        onSelectPartition(p)
                                    }
                                )
                            }
                        }
                    }

                    if (state.totalBytes > 0L) {
                        val used = (state.totalBytes - state.freeBytes).coerceAtLeast(0L)
                        val frac = (used.toDouble() / state.totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            PolishedProgressBar(progress = frac, height = 6.dp)
                            val lblPart = state.volumeLabel.takeIf { it.isNotBlank() }?.let { "Label: $it · " } ?: ""
                            Text(
                                "${lblPart}Terpakai ${Formatters.formatBytes(used)} / ${Formatters.formatBytes(state.totalBytes)} (Bebas ${Formatters.formatBytes(state.freeBytes)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Action Bar & Directory Listing Card
        if (hasReadyDrive && NativeBridge.isLoaded && state.selectedPartition?.isSupported == true) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onImportFiles,
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Salin HP → USB", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                newFolderName = ""
                                showMkdirDialog = true
                            },
                            enabled = !busy,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text("Folder Baru", maxLines = 1, fontSize = 13.sp)
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenDownloadDialog,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text("Unduh dari Internet", maxLines = 1, fontSize = 13.sp)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Mode kecepatan-tinggi (256 KB)",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = highSpeed,
                            onCheckedChange = onHighSpeedChange,
                            enabled = !busy
                        )
                    }

                    // Path / Breadcrumb Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = { onNavigate("/") },
                            enabled = !busy && state.currentPath != "/",
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.Home, contentDescription = "Root", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = onNavigateUp,
                            enabled = !busy && state.currentPath != "/",
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Naik", modifier = Modifier.size(20.dp))
                        }
                        Text(
                            text = state.currentPath,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (state.entries.isNotEmpty() && !selectionMode) {
                            TextButton(
                                onClick = {
                                    selectionMode = true
                                    selectedNames = emptySet()
                                },
                                enabled = !busy,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text("Pilih", fontSize = 12.sp)
                            }
                        }
                    }

                    val activePart = state.selectedPartition
                    AnimatedVisibility(visible = state.clipboard != null) {
                        val clip = state.clipboard
                        if (clip != null) {
                            val samePartition = clip.partStartLba == activePart.startLba
                            val sameFolder = UsbFileManager.normalizePath(clip.srcDirPath)
                                .equals(UsbFileManager.normalizePath(state.currentPath), ignoreCase = true)
                            val intoSelf = clip.entries.any { e ->
                                e.isDirectory && UsbFileManager.isSameOrSubPath(
                                    UsbFileManager.joinPath(clip.srcDirPath, e.name),
                                    state.currentPath
                                )
                            }
                            val blockedReason = when {
                                !samePartition -> "Partisi berbeda"
                                intoSelf -> "Di dalam folder sendiri"
                                clip.mode == FsClipboardMode.MOVE && sameFolder -> "Pilih folder lain"
                                else -> null
                            }
                            val actionWord = if (clip.mode == FsClipboardMode.MOVE) "Pindah" else "Salin"
                            val itemDesc = if (clip.entries.size == 1) clip.entries.first().name else "${clip.entries.size} item"
                            val bannerBg = if (clip.mode == FsClipboardMode.MOVE) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = bannerBg,
                                border = BorderStroke(1.dp, LocalSektorGlass.current.divider)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "$actionWord: $itemDesc",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = blockedReason ?: "Dari ${clip.srcDirPath}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (blockedReason != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(
                                            onClick = { onSetClipboard(null) },
                                            enabled = !busy,
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Default.Close, contentDescription = "Batal tempel", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                    Button(
                                        onClick = { onPasteClipboard(clip) },
                                        enabled = !busy && blockedReason == null,
                                        modifier = Modifier.fillMaxWidth().height(34.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                                    ) {
                                        Text("Tempel di sini", fontSize = 12.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = selectionMode) {
                        val allSelected = selectedNames.size == state.entries.size && state.entries.isNotEmpty()
                        val selectedList = state.entries.filter { it.name in selectedNames }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        selectionMode = false
                                        selectedNames = emptySet()
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Batal pilih", modifier = Modifier.size(18.dp))
                                }
                                Text(
                                    "${selectedNames.size} dipilih",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        selectedNames = if (allSelected) emptySet() else state.entries.map { it.name }.toSet()
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text(if (allSelected) "Batal Semua" else "Semua", fontSize = 12.sp)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        state.selectedPartition?.let { p ->
                                            onSetClipboard(FsClipboard(FsClipboardMode.MOVE, p.startLba, state.currentPath, selectedList))
                                            selectionMode = false
                                            selectedNames = emptySet()
                                        }
                                    },
                                    enabled = !busy && selectedList.isNotEmpty(),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f).height(32.dp)
                                ) {
                                    Text("Pindah", fontSize = 12.sp, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        state.selectedPartition?.let { p ->
                                            onSetClipboard(FsClipboard(FsClipboardMode.COPY, p.startLba, state.currentPath, selectedList))
                                            selectionMode = false
                                            selectedNames = emptySet()
                                        }
                                    },
                                    enabled = !busy && selectedList.isNotEmpty(),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f).height(32.dp)
                                ) {
                                    Text("Salin", fontSize = 12.sp, maxLines = 1)
                                }
                                Button(
                                    onClick = {
                                        pendingDeleteList = selectedList
                                    },
                                    enabled = !busy && selectedList.isNotEmpty(),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f).height(32.dp)
                                ) {
                                    Text("Hapus", fontSize = 12.sp, maxLines = 1)
                                }
                            }
                        }
                    }

                    if (state.error != null) {
                        Text(
                            state.error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    HorizontalDivider()

                    if (state.isLoading && state.entries.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    } else if (state.entries.isEmpty()) {
                        Text(
                            "Folder ini kosong.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    } else {
                        Column {
                            state.entries.forEachIndexed { idx, entry ->
                                val isSelected = entry.name in selectedNames
                                FsEntryRow(
                                    entry = entry,
                                    enabled = !busy,
                                    selectionMode = selectionMode,
                                    selected = isSelected,
                                    onClick = {
                                        if (selectionMode) {
                                            selectedNames = if (isSelected) selectedNames - entry.name else selectedNames + entry.name
                                        } else if (entry.isDirectory) {
                                            val next = if (state.currentPath == "/") "/${entry.name}" else "${state.currentPath}/${entry.name}"
                                            onNavigate(next)
                                        } else {
                                            onOpenEntry(entry)
                                        }
                                    },
                                    onLongClick = {
                                        if (!selectionMode) {
                                            selectionMode = true
                                            selectedNames = setOf(entry.name)
                                        }
                                    },
                                    onOpen = { onOpenEntry(entry) },
                                    onMove = {
                                        state.selectedPartition?.let { p ->
                                            onSetClipboard(FsClipboard(FsClipboardMode.MOVE, p.startLba, state.currentPath, listOf(entry)))
                                        }
                                    },
                                    onCopy = {
                                        state.selectedPartition?.let { p ->
                                            onSetClipboard(FsClipboard(FsClipboardMode.COPY, p.startLba, state.currentPath, listOf(entry)))
                                        }
                                    },
                                    onRename = {
                                        renameText = entry.name
                                        pendingRename = entry
                                    },
                                    onExport = { onExportEntry(entry) },
                                    onDelete = { pendingDeleteList = listOf(entry) }
                                )
                                if (idx < state.entries.lastIndex) {
                                    HorizontalDivider(thickness = 0.5.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMkdirDialog) {
        AlertDialog(
            onDismissRequest = { showMkdirDialog = false },
            title = { Text("Buat Folder Baru") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it.replace("/", "").replace("\\", "").take(128) },
                    label = { Text("Nama folder") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = newFolderName.trim()
                        if (name.isNotEmpty()) onCreateFolder(name)
                        showMkdirDialog = false
                    },
                    enabled = newFolderName.trim().isNotEmpty()
                ) { Text("Buat") }
            },
            dismissButton = {
                TextButton(onClick = { showMkdirDialog = false }) { Text("Batal") }
            }
        )
    }

    pendingRename?.let { entry ->
        val trimmed = renameText.trim()
        val canConfirm = trimmed.isNotEmpty() && trimmed != entry.name && trimmed != "." && trimmed != ".."
        AlertDialog(
            onDismissRequest = { pendingRename = null },
            title = { Text(if (entry.isDirectory) "Ganti Nama Folder" else "Ganti Nama File") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it.replace("/", "").replace("\\", "").take(255) },
                    label = { Text("Nama baru") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameEntry(entry, trimmed)
                        pendingRename = null
                    },
                    enabled = canConfirm
                ) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRename = null }) { Text("Batal") }
            }
        )
    }

    if (pendingDeleteList.isNotEmpty()) {
        val list = pendingDeleteList
        val single = list.singleOrNull()
        AlertDialog(
            onDismissRequest = { pendingDeleteList = emptyList() },
            title = {
                Text(
                    when {
                        single != null && single.isDirectory -> "Hapus Folder?"
                        single != null -> "Hapus File?"
                        else -> "Hapus ${list.size} Item?"
                    }
                )
            },
            text = {
                Text(
                    when {
                        single != null && single.isDirectory ->
                            "Folder '${single.name}' beserta seluruh isinya akan dihapus permanen dari USB."
                        single != null ->
                            "File '${single.name}' (${Formatters.formatBytes(single.sizeBytes)}) akan dihapus permanen dari USB."
                        else ->
                            "${list.size} item yang dipilih (termasuk isi folder jika ada) akan dihapus permanen dari USB."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteEntries(list)
                        pendingDeleteList = emptyList()
                        selectionMode = false
                        selectedNames = emptySet()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Hapus") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteList = emptyList() }) { Text("Batal") }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FsEntryRow(
    entry: UsbFsEntry,
    enabled: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onOpen: () -> Unit,
    onMove: () -> Unit,
    onCopy: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val badgeText = if (entry.isDirectory) {
        "DIR"
    } else {
        entry.name.substringAfterLast('.', "").uppercase().take(4).ifEmpty { "FILE" }
    }
    val ext = if (entry.isDirectory) "" else entry.name.substringAfterLast('.', "").uppercase()
    val (badgeColor, badgeTextColor) = when {
        entry.isDirectory -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        ext in setOf("ISO", "IMG", "WIM", "VHD", "VHDX") -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        ext in setOf("JSON", "XML", "CFG", "CONF", "TXT", "MD", "LOG") -> Color(0x260D8A4B) to LocalSektorGlass.current.statusSuccess
        ext in setOf("PNG", "JPG", "JPEG", "WEBP", "GIF", "PDF") -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                enabled = enabled,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (selectionMode) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onClick() },
                enabled = enabled,
                modifier = Modifier.size(28.dp)
            )
        }
        Surface(
            color = badgeColor,
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.width(42.dp).height(26.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = badgeText,
                    color = badgeTextColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!entry.isDirectory) {
                Text(
                    text = Formatters.formatBytes(entry.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (!selectionMode) {
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    enabled = enabled,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Opsi lainnya", modifier = Modifier.size(19.dp))
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    if (!entry.isDirectory) {
                        DropdownMenuItem(
                            text = { Text("Buka") },
                            onClick = {
                                menuExpanded = false
                                onOpen()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Pindah") },
                        onClick = {
                            menuExpanded = false
                            onMove()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Salin") },
                        onClick = {
                            menuExpanded = false
                            onCopy()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Ganti nama") },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        }
                    )
                    if (!entry.isDirectory) {
                        DropdownMenuItem(
                            text = { Text("Ekspor ke HP") },
                            onClick = {
                                menuExpanded = false
                                onExport()
                            }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Hapus", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}
