package com.rufusdroid.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rufusdroid.app.engine.ChecksumCalculator
import com.rufusdroid.app.engine.ChecksumResult
import com.rufusdroid.app.engine.FormatOperation
import com.rufusdroid.app.engine.FormatRequest
import com.rufusdroid.app.engine.Formatters
import com.rufusdroid.app.engine.SafImageSource
import com.rufusdroid.app.engine.NativeBridge
import com.rufusdroid.app.engine.PersistencePartitioner
import com.rufusdroid.app.engine.PersistenceRequest
import com.rufusdroid.app.engine.SelectedIsoInfo
import com.rufusdroid.app.engine.VentoyAssetMeta
import com.rufusdroid.app.engine.VentoyConfig
import com.rufusdroid.app.engine.VentoyDiskInfo
import com.rufusdroid.app.engine.VentoyOperation
import com.rufusdroid.app.engine.VentoyRequest
import com.rufusdroid.app.engine.AndroidUefiNtfsProvider
import com.rufusdroid.app.engine.UsbFileManager
import com.rufusdroid.app.engine.UsbFsEntry
import com.rufusdroid.app.engine.UsbPartitionInfo
import com.rufusdroid.app.engine.VerifyMode
import com.rufusdroid.app.engine.WindowsIsoRequest
import com.rufusdroid.app.service.FlashStateHolder
import com.rufusdroid.app.service.FlashStatus
import com.rufusdroid.app.service.FlashUiState
import com.rufusdroid.app.usb.UsbDriveInfo
import com.rufusdroid.app.usb.UsbProbeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

enum class PendingActionType {
    FLASH,
    WINDOWS_ISO,
    FORMAT,
    VENTOY_INSTALL,
    VENTOY_UPDATE,
    VENTOY_CLEAN
}

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
@Composable
fun RufusDroidScreen(
    drives: List<UsbDriveInfo>,
    selectedDeviceId: Int?,
    ventoyPackageMeta: VentoyAssetMeta?,
    confirmAction: PendingActionType?,
    onSelectDevice: (Int) -> Unit,
    onRefreshDrives: () -> Unit,
    onRequestPermissionForProbe: (UsbDriveInfo) -> Unit,
    onEjectDrive: (UsbDriveInfo) -> Unit,
    onRequestAction: (UsbDriveInfo, PendingActionType) -> Unit,
    onDismissConfirm: () -> Unit,
    onConfirmFlash: (UsbDriveInfo, SelectedIsoInfo, VerifyMode, Boolean, PersistenceRequest?) -> Unit,
    onConfirmWindowsIso: (UsbDriveInfo, SelectedIsoInfo, WindowsIsoRequest, Boolean) -> Unit,
    onConfirmFormat: (UsbDriveInfo, FormatRequest, Boolean) -> Unit,
    onConfirmVentoy: (UsbDriveInfo, VentoyRequest, Boolean) -> Unit,
    fsState: FileManagerUiState,
    onFsScanAndRefresh: (UsbDriveInfo) -> Unit,
    onFsSelectPartition: (UsbDriveInfo, UsbPartitionInfo) -> Unit,
    onFsNavigate: (UsbDriveInfo, UsbPartitionInfo, String) -> Unit,
    onFsCreateFolder: (UsbDriveInfo, UsbPartitionInfo, String, String) -> Unit,
    onFsRenameEntry: (UsbDriveInfo, UsbPartitionInfo, String, UsbFsEntry, String) -> Unit,
    onFsDeleteEntries: (UsbDriveInfo, UsbPartitionInfo, String, List<UsbFsEntry>) -> Unit,
    onFsImportFiles: (UsbDriveInfo, UsbPartitionInfo, String, List<Uri>, Boolean) -> Unit,
    onFsExportFile: (UsbDriveInfo, UsbPartitionInfo, String, UsbFsEntry, Uri, Boolean) -> Unit,
    onSaveVentoyConfigToUsb: (UsbDriveInfo, VentoyDiskInfo, String) -> Unit,
    onOpenVentoyFolder: (UsbDriveInfo, VentoyDiskInfo, String) -> Unit,
    onCancelOperation: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val flashState by FlashStateHolder.state.collectAsStateWithLifecycle()
    val probeStates by FlashStateHolder.probeStates.collectAsStateWithLifecycle()
    val logs by FlashStateHolder.logs.collectAsStateWithLifecycle()
    val fsRefreshVersion by FlashStateHolder.fsRefreshVersion.collectAsStateWithLifecycle()
    var pendingExportEntry by remember { mutableStateOf<UsbFsEntry?>(null) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedIso by remember { mutableStateOf<SelectedIsoInfo?>(null) }
    var verifyMode by remember { mutableStateOf(VerifyMode.FIRST_4MB) }
    var highSpeed by remember { mutableStateOf(false) }
    var bootSelection by remember { mutableStateOf(BootSelection.DISK_OR_ISO) }
    var persistenceRequest by remember { mutableStateOf(PersistenceRequest()) }
    var windowsRequest by remember { mutableStateOf(WindowsIsoRequest()) }
    val uefiNtfsAvailable = remember(context) { AndroidUefiNtfsProvider(context.assets).loadMeta() != null }
    var formatRequest by remember { mutableStateOf(FormatRequest()) }
    var ventoyRequest by remember { mutableStateOf(VentoyRequest()) }
    var ventoyConfig by remember { mutableStateOf(VentoyConfig()) }
    var pendingJsonToSave by remember { mutableStateOf<String?>(null) }

    var checksumJob by remember { mutableStateOf<Job?>(null) }
    var checksumProgress by remember { mutableStateOf<Float?>(null) }
    var checksumResult by remember { mutableStateOf<ChecksumResult?>(null) }

    val fsImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val drive = drives.firstOrNull { it.deviceId == selectedDeviceId }
        val part = fsState.selectedPartition
        if (uris.isNotEmpty() && drive != null && part != null) {
            onFsImportFiles(drive, part, fsState.currentPath, uris, highSpeed)
        }
    }

    val fsExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val entry = pendingExportEntry
        pendingExportEntry = null
        val drive = drives.firstOrNull { it.deviceId == selectedDeviceId }
        val part = fsState.selectedPartition
        if (uri != null && entry != null && drive != null && part != null) {
            onFsExportFile(drive, part, fsState.currentPath, entry, uri, highSpeed)
        }
    }

    val createJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val payload = pendingJsonToSave
        pendingJsonToSave = null
        if (uri != null && payload != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(payload.toByteArray(Charsets.UTF_8))
                        } ?: throw IllegalStateException("Tidak bisa membuka stream output.")
                    }
                    FlashStateHolder.log("VENTOY: ventoy.json berhasil disimpan.")
                } catch (e: Exception) {
                    FlashStateHolder.log("ERROR simpan ventoy.json: ${e.message}")
                }
            }
        }
    }

    val isoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            checksumJob?.cancel()
            checksumProgress = null
            checksumResult = null
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            scope.launch {
                try {
                    val info = withContext(Dispatchers.IO) {
                        SafImageSource.inspect(context.contentResolver, uri, includeMetadata = true)
                    }
                    selectedIso = info
                    val labelPart = info.metadata.volumeLabel?.let { ", label='$it'" } ?: ""
                    FlashStateHolder.log("ISO dipilih: ${info.displayName} (${Formatters.formatBytes(info.sizeBytes)}$labelPart)")
                } catch (e: Exception) {
                    FlashStateHolder.log("ERROR baca ISO: ${e.message}")
                }
            }
        }
    }

    val selectedDrive = drives.firstOrNull { it.deviceId == selectedDeviceId }
    val selectedProbe = selectedDrive?.let { probeStates[it.deviceId] }
    val isProbingAny = !flashState.isActive && drives.any { probeStates[it.deviceId] is UsbProbeState.Probing }
    val isEjectingAny = !flashState.isActive && drives.any { probeStates[it.deviceId] is UsbProbeState.Ejecting }

    val isoTooLarge = selectedIso != null &&
        selectedProbe is UsbProbeState.Ready &&
        selectedIso!!.sizeBytes > selectedProbe.capacityBytes

    val driveReadyForAction = selectedDrive != null &&
        selectedDrive.isBotSupported &&
        selectedProbe !is UsbProbeState.Probing &&
        selectedProbe !is UsbProbeState.Ejecting &&
        selectedProbe !is UsbProbeState.Ejected

    val canFlash = !flashState.isActive && driveReadyForAction && !fsState.isLoading && selectedIso != null && !isoTooLarge

    LaunchedEffect(selectedTab, selectedDeviceId, selectedProbe, fsRefreshVersion) {
        val d = selectedDrive
        if (selectedTab == 3 && d != null && selectedProbe is UsbProbeState.Ready && !flashState.isActive && NativeBridge.isLoaded) {
            onFsScanAndRefresh(d)
        }
    }
    val canFormat = !flashState.isActive && driveReadyForAction && !fsState.isLoading

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("RufusDroid", fontWeight = FontWeight.Bold)
                        Text(
                            "v0.8.0 · Non-Root USB Utility",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Pinned USB Drive Card
            UsbDeviceCard(
                drives = drives,
                selectedDeviceId = selectedDeviceId,
                probeStates = probeStates,
                isBusy = flashState.isActive,
                onSelectDevice = onSelectDevice,
                onRefresh = onRefreshDrives,
                onRequestPermission = onRequestPermissionForProbe,
                onEject = onEjectDrive
            )

            // 3-Tab Mode Selector
            val tabTitles = listOf("ISO / DD", "Ventoy", "Format", "File")
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                tabTitles.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { if (!flashState.isActive) selectedTab = index },
                        text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }

            when (selectedTab) {
                0 -> IsoDdTab(
                    bootSelection = bootSelection,
                    selectedIso = selectedIso,
                    isoTooLarge = isoTooLarge,
                    selectedProbe = selectedProbe,
                    verifyMode = verifyMode,
                    highSpeed = highSpeed,
                    persistence = persistenceRequest,
                    windowsRequest = windowsRequest,
                    uefiNtfsAvailable = uefiNtfsAvailable,
                    isBusy = flashState.isActive,
                    canFlash = canFlash,
                    checksumProgress = checksumProgress,
                    checksumResult = checksumResult,
                    onBootSelectionChange = { bootSelection = it },
                    onPickIso = { isoPickerLauncher.launch(arrayOf("*/*")) },
                    onComputeChecksum = {
                        val iso = selectedIso ?: return@IsoDdTab
                        checksumJob?.cancel()
                        checksumResult = null
                        checksumProgress = 0f
                        checksumJob = scope.launch {
                            try {
                                val res = withContext(Dispatchers.IO) {
                                    SafImageSource.open(context.contentResolver, iso.uri).use { src ->
                                        ChecksumCalculator.compute(src) { p ->
                                            checksumProgress = p
                                        }
                                    }
                                }
                                checksumResult = res
                                checksumProgress = null
                                FlashStateHolder.log("HASH MD5: ${res.md5}")
                                FlashStateHolder.log("HASH SHA-256: ${res.sha256}")
                            } catch (_: CancellationException) {
                                checksumProgress = null
                            } catch (e: Exception) {
                                checksumProgress = null
                                FlashStateHolder.log("ERROR hitung checksum: ${e.message}")
                            }
                        }
                    },
                    onCancelChecksum = {
                        checksumJob?.cancel()
                        checksumProgress = null
                    },
                    onVerifyModeChange = { verifyMode = it },
                    onHighSpeedChange = { highSpeed = it },
                    onPersistenceChange = { persistenceRequest = it },
                    onWindowsRequestChange = { windowsRequest = it },
                    onStartFlash = { selectedDrive?.let { onRequestAction(it, PendingActionType.FLASH) } },
                    onStartWindowsIso = { selectedDrive?.let { onRequestAction(it, PendingActionType.WINDOWS_ISO) } },
                    onCancelOperation = onCancelOperation
                )
                1 -> VentoyTab(
                    packageMeta = ventoyPackageMeta,
                    diskInfo = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo,
                    request = ventoyRequest,
                    config = ventoyConfig,
                    isBusy = flashState.isActive,
                    canRun = canFormat,
                    onRequestChange = { ventoyRequest = it },
                    onConfigChange = { ventoyConfig = it },
                    onAction = { op ->
                        ventoyRequest = ventoyRequest.copy(operation = op)
                        val actionType = when (op) {
                            VentoyOperation.INSTALL -> PendingActionType.VENTOY_INSTALL
                            VentoyOperation.UPDATE -> PendingActionType.VENTOY_UPDATE
                            VentoyOperation.CLEAN -> PendingActionType.VENTOY_CLEAN
                        }
                        selectedDrive?.let { onRequestAction(it, actionType) }
                    },
                    onSaveConfigJson = { json ->
                        pendingJsonToSave = json
                        createJsonLauncher.launch("ventoy.json")
                    },
                    onSaveConfigToUsb = { json ->
                        val d = selectedDrive
                        val info = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo
                        if (d != null && info != null) onSaveVentoyConfigToUsb(d, info, json)
                    },
                    onOpenVentoyFolder = { path ->
                        val d = selectedDrive
                        val info = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo
                        if (d != null && info != null) {
                            onOpenVentoyFolder(d, info, path)
                            selectedTab = 3
                        }
                    },
                    onCancelOperation = onCancelOperation
                )
                2 -> FormatTab(
                    request = formatRequest,
                    isBusy = flashState.isActive,
                    canRun = canFormat,
                    onRequestChange = { formatRequest = it },
                    onStartFormat = { selectedDrive?.let { onRequestAction(it, PendingActionType.FORMAT) } },
                    onCancelOperation = onCancelOperation
                )
                3 -> FileManagerTab(
                    hasReadyDrive = selectedDrive != null && selectedProbe is UsbProbeState.Ready && selectedDrive.hasPermission,
                    isServiceBusy = flashState.isActive,
                    highSpeed = highSpeed,
                    onHighSpeedChange = { highSpeed = it },
                    state = fsState,
                    onScanAndRefresh = { selectedDrive?.let { onFsScanAndRefresh(it) } },
                    onSelectPartition = { part -> selectedDrive?.let { onFsSelectPartition(it, part) } },
                    onNavigate = { path ->
                        val d = selectedDrive; val p = fsState.selectedPartition
                        if (d != null && p != null) onFsNavigate(d, p, path)
                    },
                    onNavigateUp = {
                        val d = selectedDrive; val p = fsState.selectedPartition
                        if (d != null && p != null) onFsNavigate(d, p, UsbFileManager.parentPath(fsState.currentPath))
                    },
                    onCreateFolder = { name ->
                        val d = selectedDrive; val p = fsState.selectedPartition
                        if (d != null && p != null) onFsCreateFolder(d, p, fsState.currentPath, name)
                    },
                    onRenameEntry = { entry, newName ->
                        val d = selectedDrive; val p = fsState.selectedPartition
                        if (d != null && p != null) onFsRenameEntry(d, p, fsState.currentPath, entry, newName)
                    },
                    onDeleteEntries = { entries ->
                        val d = selectedDrive; val p = fsState.selectedPartition
                        if (d != null && p != null) onFsDeleteEntries(d, p, fsState.currentPath, entries)
                    },
                    onImportFiles = { fsImportLauncher.launch(arrayOf("*/*")) },
                    onExportEntry = { entry ->
                        pendingExportEntry = entry
                        fsExportLauncher.launch(entry.name)
                    }
                )
            }

            // Progress Card
            ProgressCard(flashState = flashState, onCancel = onCancelOperation)

            // Live Log Viewer
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Live Log (${logs.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Row {
                            TextButton(
                                onClick = { clipboard.setText(AnnotatedString(logs.joinToString("\n"))) },
                                enabled = logs.isNotEmpty()
                            ) {
                                Text("Copy")
                            }
                            IconButton(onClick = { FlashStateHolder.clearLogs() }, enabled = logs.isNotEmpty()) {
                                Icon(Icons.Default.Delete, contentDescription = "Clear log")
                            }
                        }
                    }
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(6.dp))
                    val listState = rememberLazyListState()
                    LaunchedEffect(logs.size) {
                        if (logs.isNotEmpty()) {
                            listState.animateScrollToItem(logs.lastIndex)
                        }
                    }
                    SelectionContainer {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(190.dp)
                        ) {
                            if (logs.isEmpty()) {
                                item {
                                    Text(
                                        "Belum ada log.",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                items(logs) { line ->
                                    Text(
                                        text = line,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        lineHeight = 14.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    // Modal Loading Dialog while probing/ejecting USB
    if (isProbingAny || isEjectingAny) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Mohon Tunggu...") },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                    Text(if (isEjectingAny) "Mengeluarkan Drive USB..." else "Membaca Data USB...")
                }
            },
            confirmButton = {}
        )
    }

    // Confirmation Dialog for Flash or Format
    if (confirmAction != null && selectedDrive != null) {
        val capacityLine = when (val probe = probeStates[selectedDrive.deviceId]) {
            is UsbProbeState.Ready -> Formatters.formatDriveCapacity(probe.capacityBytes)
            is UsbProbeState.Probing -> "Sedang membaca..."
            else -> "Belum terbaca"
        }

        if (confirmAction == PendingActionType.FLASH && selectedIso != null) {
            val readyCap = (probeStates[selectedDrive.deviceId] as? UsbProbeState.Ready)?.capacityBytes ?: 0L
            val maxPersist = (readyCap - selectedIso!!.sizeBytes - PersistencePartitioner.UI_OVERHEAD_BYTES).coerceAtLeast(0L)
            val effectivePersistence = persistenceRequest.takeIf {
                it.isActive && NativeBridge.isLoaded && maxPersist >= PersistencePartitioner.UI_MIN_PERSIST_BYTES
            }
            AlertDialog(
                onDismissRequest = onDismissConfirm,
                icon = { Icon(Icons.Default.Warning, contentDescription = null) },
                title = { Text("Hapus & Timpa Drive USB?") },
                text = {
                    Text(
                        "SEMUA DATA pada drive berikut akan hilang permanen:\n\n" +
                            "Target: ${selectedDrive.displayTitle} (${selectedDrive.vidPid})\n" +
                            "Kapasitas: $capacityLine\n" +
                            "Image: ${selectedIso!!.displayName}\n" +
                            "Ukuran: ${Formatters.formatBytes(selectedIso!!.sizeBytes)}\n" +
                            "Verifikasi: ${verifyMode.label}\n" +
                            if (effectivePersistence != null) {
                                val pSize = if (effectivePersistence.useAllRemaining) "Semua sisa ruang" else Formatters.formatBytes(effectivePersistence.sizeBytes.coerceAtMost(maxPersist))
                                "Persistensi: ext4 (${effectivePersistence.effectiveLabel}, $pSize)\n\n"
                            } else { "\n" } +
                            "Pastikan ini drive yang benar dan jangan cabut selama proses berlangsung."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { onConfirmFlash(selectedDrive, selectedIso!!, verifyMode, highSpeed, effectivePersistence) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Ya, Mulai Flash")
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissConfirm) { Text("Batal") }
                }
            )
        } else if (confirmAction == PendingActionType.WINDOWS_ISO && selectedIso != null) {
            val opts = buildList {
                if (windowsRequest.bypassTpmRamSecureBoot) add("Bypass TPM/RAM/SB")
                if (windowsRequest.bypassOnlineAccount) add("BypassNRO")
                if (windowsRequest.disableBitLocker) add("No BitLocker")
                if (windowsRequest.disableDataCollection) add("No Telemetry")
                if (windowsRequest.localUsername.isNotBlank()) add("User: ${windowsRequest.localUsername.trim()}")
            }
            AlertDialog(
                onDismissRequest = onDismissConfirm,
                icon = { Icon(Icons.Default.Warning, contentDescription = null) },
                title = { Text("Buat USB Windows & Hapus Drive?") },
                text = {
                    Text(
                        "SEMUA DATA pada drive berikut akan hilang permanen:\n\n" +
                            "Target: ${selectedDrive.displayTitle} (${selectedDrive.vidPid})\n" +
                            "Kapasitas: $capacityLine\n" +
                            "ISO: ${selectedIso!!.displayName}\n" +
                            "Layout: ${windowsRequest.scheme.name} · NTFS + UEFI:NTFS\n" +
                            "Label: ${windowsRequest.volumeLabel.ifBlank { "WIN_INSTALL" }}\n" +
                            "Opsi: ${opts.ifEmpty { listOf("Standar") }.joinToString(", ")}\n\n" +
                            "Pastikan ini drive yang benar dan jangan cabut selama proses berlangsung."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { onConfirmWindowsIso(selectedDrive, selectedIso!!, windowsRequest, highSpeed) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Ya, Buat USB Windows")
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissConfirm) { Text("Batal") }
                }
            )
        } else if (confirmAction == PendingActionType.FORMAT) {
            val detail = if (formatRequest.operation == FormatOperation.WIPE_ONLY) {
                "Operasi: Hapus Tabel Partisi (Wipe 1 MB)"
            } else {
                "Operasi: Format Cepat (${formatRequest.scheme.name} · ${formatRequest.filesystem.label})\n" +
                    "Label: ${formatRequest.volumeLabel.ifBlank { "(tanpa label)" }}"
            }
            AlertDialog(
                onDismissRequest = onDismissConfirm,
                icon = { Icon(Icons.Default.Warning, contentDescription = null) },
                title = { Text("Konfirmasi Format / Wipe?") },
                text = {
                    Text(
                        "SEMUA DATA pada drive berikut akan hilang permanen:\n\n" +
                            "Target: ${selectedDrive.displayTitle} (${selectedDrive.vidPid})\n" +
                            "Kapasitas: $capacityLine\n" +
                            "$detail\n\n" +
                            "Pastikan ini flashdisk/SD card yang benar."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { onConfirmFormat(selectedDrive, formatRequest, highSpeed) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Ya, Lanjutkan")
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissConfirm) { Text("Batal") }
                }
            )
        } else if (confirmAction == PendingActionType.VENTOY_INSTALL) {
            val sbText = if (ventoyRequest.secureBoot || ventoyPackageMeta?.nosbSupported == false) "Aktif" else "Nonaktif"
            AlertDialog(
                onDismissRequest = onDismissConfirm,
                icon = { Icon(Icons.Default.Warning, contentDescription = null) },
                title = { Text("Instal Ventoy?") },
                text = {
                    Text(
                        "SEMUA DATA pada drive berikut akan dihapus permanen:\n\n" +
                            "Target: ${selectedDrive.displayTitle} (${selectedDrive.vidPid})\n" +
                            "Kapasitas: $capacityLine\n" +
                            "Versi: ${ventoyPackageMeta?.version ?: "-"}\n" +
                            "Partisi: ${ventoyRequest.scheme.name} · ${ventoyRequest.filesystem.label}\n" +
                            "Secure Boot: $sbText\n\n" +
                            "Setelah selesai, cabut & colok ulang lalu salin ISO ke partisi Ventoy."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { onConfirmVentoy(selectedDrive, ventoyRequest.copy(operation = VentoyOperation.INSTALL), highSpeed) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) { Text("Ya, Instal") }
                },
                dismissButton = { TextButton(onClick = onDismissConfirm) { Text("Batal") } }
            )
        } else if (confirmAction == PendingActionType.VENTOY_UPDATE) {
            val sbText = if (ventoyRequest.secureBoot || ventoyPackageMeta?.nosbSupported == false) "Aktif" else "Nonaktif"
            val oldVer = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo?.version ?: "?"
            AlertDialog(
                onDismissRequest = onDismissConfirm,
                icon = { Icon(Icons.Default.Info, contentDescription = null) },
                title = { Text("Perbarui Ventoy?") },
                text = {
                    Text(
                        "Operasi ini hanya memperbarui bootloader & partisi VTOYEFI. File ISO di partisi utama TIDAK akan dihapus.\n\n" +
                            "Target: ${selectedDrive.displayTitle}\n" +
                            "Versi: $oldVer → ${ventoyPackageMeta?.version ?: "-"}\n" +
                            "Secure Boot: $sbText\n\n" +
                            "Jangan cabut drive selama proses berlangsung."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { onConfirmVentoy(selectedDrive, ventoyRequest.copy(operation = VentoyOperation.UPDATE), highSpeed) }
                    ) { Text("Ya, Perbarui") }
                },
                dismissButton = { TextButton(onClick = onDismissConfirm) { Text("Batal") } }
            )
        } else if (confirmAction == PendingActionType.VENTOY_CLEAN) {
            AlertDialog(
                onDismissRequest = onDismissConfirm,
                icon = { Icon(Icons.Default.Warning, contentDescription = null) },
                title = { Text("Bersihkan Ventoy?") },
                text = {
                    Text(
                        "Bootloader Ventoy, header VTOYEFI, dan seluruh tabel partisi akan dihapus (SEMUA DATA hilang).\n\n" +
                            "Target: ${selectedDrive.displayTitle} (${selectedDrive.vidPid})\n" +
                            "Kapasitas: $capacityLine\n\n" +
                            "Setelah dibersihkan, format drive di tab Format agar terbaca kembali oleh OS."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { onConfirmVentoy(selectedDrive, ventoyRequest.copy(operation = VentoyOperation.CLEAN), highSpeed) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) { Text("Ya, Bersihkan") }
                },
                dismissButton = { TextButton(onClick = onDismissConfirm) { Text("Batal") } }
            )
        }
    }
}

@Composable
private fun UsbDeviceCard(
    drives: List<UsbDriveInfo>,
    selectedDeviceId: Int?,
    probeStates: Map<Int, UsbProbeState>,
    isBusy: Boolean,
    onSelectDevice: (Int) -> Unit,
    onRefresh: () -> Unit,
    onRequestPermission: (UsbDriveInfo) -> Unit,
    onEject: (UsbDriveInfo) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Perangkat USB OTG",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(onClick = onRefresh, enabled = !isBusy) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh USB")
                }
            }

            if (drives.isEmpty()) {
                Text(
                    "Tidak ada perangkat terhubung. Colokkan flashdisk atau card reader USB OTG.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                drives.forEach { drive ->
                    val isSelected = drive.deviceId == selectedDeviceId
                    val probe = probeStates[drive.deviceId]
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isBusy) { onSelectDevice(drive.deviceId) },
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = drive.displayTitle,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (drive.isBotSupported && drive.hasPermission && probe is UsbProbeState.Ready) {
                                    TextButton(
                                        onClick = { onEject(drive) },
                                        enabled = !isBusy,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Text("Keluarkan", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                            Text(
                                "VID:PID ${drive.vidPid} · ${drive.deviceName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            when {
                                !drive.isBotSupported -> {
                                    Text(
                                        if (drive.isUaspDetected) "UASP-only (belum didukung)" else "Protokol tidak didukung",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                !drive.hasPermission -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "BOT siap · Izinkan USB untuk cek ukuran",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = { onRequestPermission(drive) },
                                            enabled = !isBusy,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                        ) {
                                            Text("Izinkan", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                probe is UsbProbeState.Probing -> {
                                    Text(
                                        "Membaca kapasitas...",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                probe is UsbProbeState.Ejecting -> {
                                    Text(
                                        "Mengeluarkan drive...",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                probe is UsbProbeState.Ejected -> {
                                    Text(
                                        "Aman dicabut · Tekan Refresh untuk baca ulang",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                probe is UsbProbeState.Ready -> {
                                    Text(
                                        "Ukuran: ${Formatters.formatDriveCapacity(probe.capacityBytes)} · ${probe.blockSize} B/sektor",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    probe.ventoyInfo?.let { vi ->
                                        Text(
                                            vi.summaryBadge,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                    Text(
                                        "BOT siap · Izin aktif",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                probe is UsbProbeState.Error -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "Gagal baca ukuran (cek kartu/hub)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = { onRequestPermission(drive) },
                                            enabled = !isBusy,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                        ) {
                                            Text("Coba Lagi", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                else -> {
                                    Text(
                                        "BOT siap · Izin aktif",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgressCard(flashState: FlashUiState, onCancel: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val icon = when (flashState.status) {
                    FlashStatus.DONE -> Icons.Default.CheckCircle
                    FlashStatus.ERROR, FlashStatus.CANCELLED -> Icons.Default.Warning
                    else -> Icons.Default.Info
                }
                Icon(icon, contentDescription = null)
                Text(
                    flashState.message,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (flashState.isActive) {
                    TextButton(
                        onClick = onCancel,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text("Batalkan", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (flashState.status == FlashStatus.PREPARING || flashState.status == FlashStatus.SYNCING) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else if (flashState.customFraction != null || flashState.totalBytes > 0L) {
                LinearProgressIndicator(
                    progress = { flashState.progressFraction },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            when (flashState.status) {
                FlashStatus.DONE -> {
                    val summary = flashState.doneSummary ?: run {
                        val total = if (flashState.isoTotalBytes > 0L) flashState.isoTotalBytes else flashState.totalBytes
                        String.format(
                            Locale.US,
                            "%s · %.2f MB/s · %s",
                            Formatters.formatBytes(total),
                            flashState.averageSpeedMBps,
                            Formatters.formatEta(flashState.elapsedSeconds)
                        )
                    }
                    Text(
                        text = "100% · $summary",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FlashStatus.FORMATTING, FlashStatus.VENTOY -> {
                    val pct = (flashState.progressFraction * 100f).toInt()
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
                FlashStatus.SYNCING -> {
                    val total = if (flashState.isoTotalBytes > 0L) flashState.isoTotalBytes else flashState.totalBytes
                    if (total > 0L) {
                        Text(
                            text = "100% · ${Formatters.formatBytes(total)} · sync...",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
                else -> {
                    if (flashState.totalBytes > 0L) {
                        val pct = (flashState.progressFraction * 100f).toInt()
                        val prefix = if (flashState.status == FlashStatus.VERIFYING) "Verifikasi " else ""
                        Text(
                            text = String.format(
                                Locale.US,
                                "%s%d%% · %s / %s · %.1f MB/s · %s",
                                prefix,
                                pct,
                                Formatters.formatBytes(flashState.bytesProcessed),
                                Formatters.formatBytes(flashState.totalBytes),
                                flashState.speedMBps,
                                Formatters.formatEta(flashState.etaSeconds)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            flashState.errorMessage?.let { err ->
                Text(
                    err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
