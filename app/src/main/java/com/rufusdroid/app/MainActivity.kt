package com.rufusdroid.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rufusdroid.app.engine.Formatters
import com.rufusdroid.app.engine.SafImageSource
import com.rufusdroid.app.engine.SelectedIsoInfo
import com.rufusdroid.app.service.FlashService
import com.rufusdroid.app.service.FlashStateHolder
import com.rufusdroid.app.service.FlashStatus
import com.rufusdroid.app.usb.UsbDriveInfo
import com.rufusdroid.app.usb.UsbDriveManager
import java.util.Locale

class MainActivity : ComponentActivity() {

    private lateinit var driveManager: UsbDriveManager
    private var drivesState by mutableStateOf<List<UsbDriveInfo>>(emptyList())
    private var selectedDeviceIdState by mutableStateOf<Int?>(null)
    private var pendingConfirmAfterPermission by mutableStateOf(false)
    private var showConfirmDialogState by mutableStateOf(false)

    private val usbEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    FlashStateHolder.log("USB: Perangkat terpasang.")
                    refreshDrives()
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    FlashStateHolder.log("USB: Perangkat dicabut.")
                    refreshDrives()
                }
            }
        }
    }

    private val usbPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != UsbDriveManager.ACTION_USB_PERMISSION) return
            val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
            val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            FlashStateHolder.log("USB: Izin untuk ${device?.deviceName ?: "perangkat"} = $granted")
            refreshDrives()
            if (granted && pendingConfirmAfterPermission) {
                pendingConfirmAfterPermission = false
                showConfirmDialogState = true
            } else {
                pendingConfirmAfterPermission = false
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        driveManager = UsbDriveManager(this)
        registerUsbReceivers()
        refreshDrives()

        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colors) {
                RufusDroidScreen(
                    drives = drivesState,
                    selectedDeviceId = selectedDeviceIdState,
                    showConfirmDialog = showConfirmDialogState,
                    onSelectDevice = { selectedDeviceIdState = it },
                    onRefreshDrives = { refreshDrives() },
                    onRequestPermissionAndConfirm = { drive ->
                        if (driveManager.hasPermission(drive.device)) {
                            showConfirmDialogState = true
                        } else {
                            pendingConfirmAfterPermission = true
                            FlashStateHolder.log("USB: Meminta izin akses ke ${drive.displayTitle}...")
                            driveManager.requestPermission(drive.device)
                        }
                    },
                    onDismissConfirm = { showConfirmDialogState = false },
                    onConfirmFlash = { drive, iso, verify ->
                        showConfirmDialogState = false
                        FlashService.start(this, drive.deviceId, iso.uri, verify)
                    },
                    onCancelFlash = { FlashService.cancel(this) }
                )
            }
        }
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(usbEventReceiver)
        } catch (_: Exception) {
        }
        try {
            unregisterReceiver(usbPermissionReceiver)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    private fun registerUsbReceivers() {
        val eventFilter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(this, usbEventReceiver, eventFilter, ContextCompat.RECEIVER_EXPORTED)

        val permFilter = IntentFilter(UsbDriveManager.ACTION_USB_PERMISSION)
        ContextCompat.registerReceiver(this, usbPermissionReceiver, permFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun refreshDrives() {
        val found = driveManager.scanDrives()
        drivesState = found
        val current = selectedDeviceIdState
        if (current == null || found.none { it.deviceId == current }) {
            selectedDeviceIdState = found.firstOrNull { it.isBotSupported }?.deviceId ?: found.firstOrNull()?.deviceId
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RufusDroidScreen(
    drives: List<UsbDriveInfo>,
    selectedDeviceId: Int?,
    showConfirmDialog: Boolean,
    onSelectDevice: (Int) -> Unit,
    onRefreshDrives: () -> Unit,
    onRequestPermissionAndConfirm: (UsbDriveInfo) -> Unit,
    onDismissConfirm: () -> Unit,
    onConfirmFlash: (UsbDriveInfo, SelectedIsoInfo, Boolean) -> Unit,
    onCancelFlash: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val flashState by FlashStateHolder.state.collectAsStateWithLifecycle()
    val logs by FlashStateHolder.logs.collectAsStateWithLifecycle()

    var selectedIso by remember { mutableStateOf<SelectedIsoInfo?>(null) }
    var verifyAfterWrite by remember { mutableStateOf(true) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val isoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            try {
                val info = SafImageSource.inspect(context.contentResolver, uri)
                selectedIso = info
                FlashStateHolder.log("ISO dipilih: ${info.displayName} (${Formatters.formatBytes(info.sizeBytes)})")
            } catch (e: Exception) {
                FlashStateHolder.log("ERROR baca ISO: ${e.message}")
            }
        }
    }

    val selectedDrive = drives.firstOrNull { it.deviceId == selectedDeviceId }
    val canFlash = !flashState.isActive &&
        selectedDrive != null &&
        selectedDrive.isBotSupported &&
        selectedIso != null

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("RufusDroid", fontWeight = FontWeight.Bold)
                        Text(
                            "MVP 1 · Non-Root DD Mode (SCSI BOT)",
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
            Spacer(modifier = Modifier.height(4.dp))

            // 1. USB Drive Card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("1. Flashdisk USB OTG", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        IconButton(onClick = onRefreshDrives, enabled = !flashState.isActive) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh USB")
                        }
                    }

                    if (drives.isEmpty()) {
                        Text(
                            "Tidak ada flashdisk terdeteksi. Colokkan USB OTG lalu tekan Refresh.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        drives.forEach { drive ->
                            val isSelected = drive.deviceId == selectedDeviceId
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !flashState.isActive) { onSelectDevice(drive.deviceId) },
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(drive.displayTitle, fontWeight = FontWeight.Medium)
                                    Text(
                                        "VID:PID ${drive.vidPid} · ${drive.deviceName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    val badge = when {
                                        drive.isBotSupported && drive.hasPermission -> "BOT siap · Izin aktif"
                                        drive.isBotSupported -> "BOT siap · Perlu izin USB"
                                        drive.isUaspDetected -> "UASP-only (belum didukung)"
                                        else -> "Protokol tidak didukung"
                                    }
                                    Text(
                                        badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (drive.isBotSupported) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. ISO Picker Card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("2. File Image (.iso / .img)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    val iso = selectedIso
                    if (iso != null) {
                        Text(iso.displayName, fontWeight = FontWeight.Medium)
                        Text(
                            "${Formatters.formatBytes(iso.sizeBytes)} (${iso.sizeBytes} byte)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            "Belum ada file dipilih. (DD Mode cocok untuk ISO Linux / Ventoy / file .img mentah).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { isoPickerLauncher.launch(arrayOf("*/*")) },
                        enabled = !flashState.isActive
                    ) {
                        Text(if (iso == null) "Pilih File ISO / IMG" else "Ganti File")
                    }
                }
            }

            // 3. Options & Action
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Verifikasi 4 MB pertama", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "Baca ulang awal flashdisk setelah selesai untuk memastikan tidak korup.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = verifyAfterWrite,
                            onCheckedChange = { verifyAfterWrite = it },
                            enabled = !flashState.isActive
                        )
                    }

                    if (flashState.isActive) {
                        Button(
                            onClick = onCancelFlash,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Batalkan Flashing")
                        }
                    } else {
                        Button(
                            onClick = { selectedDrive?.let(onRequestPermissionAndConfirm) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = canFlash
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Flash ke USB (DD Mode)")
                        }
                    }
                }
            }

            // 4. Progress Card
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
                        Text(flashState.message, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }

                    if (flashState.status == FlashStatus.PREPARING || flashState.status == FlashStatus.SYNCING) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else if (flashState.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { flashState.progressFraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (flashState.totalBytes > 0L) {
                        val pct = (flashState.progressFraction * 100f).toInt()
                        Text(
                            String.format(
                                Locale.US,
                                "%d%% · %s / %s · %.2f MB/s · ETA %s",
                                pct,
                                Formatters.formatBytes(flashState.bytesProcessed),
                                Formatters.formatBytes(flashState.totalBytes),
                                flashState.speedMBps,
                                Formatters.formatEta(flashState.etaSeconds)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace
                        )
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

            // 5. Live Log Viewer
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
                                .height(200.dp)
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

    if (showConfirmDialog && selectedDrive != null && selectedIso != null) {
        AlertDialog(
            onDismissRequest = onDismissConfirm,
            icon = { Icon(Icons.Default.Warning, contentDescription = null) },
            title = { Text("Hapus & Timpa Flashdisk?") },
            text = {
                Text(
                    "SEMUA DATA pada flashdisk berikut akan hilang permanen:\n\n" +
                        "Target: ${selectedDrive.displayTitle} (${selectedDrive.vidPid})\n" +
                        "Image: ${selectedIso!!.displayName}\n" +
                        "Ukuran: ${Formatters.formatBytes(selectedIso!!.sizeBytes)}\n\n" +
                        "Pastikan ini adalah flashdisk yang benar dan jangan cabut selama proses berlangsung."
                )
            },
            confirmButton = {
                Button(
                    onClick = { onConfirmFlash(selectedDrive, selectedIso!!, verifyAfterWrite) },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Ya, Mulai Flash")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissConfirm) {
                    Text("Batal")
                }
            }
        )
    }
}
