package com.awan.sektor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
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
import com.awan.sektor.engine.ChecksumResult
import com.awan.sektor.engine.Formatters
import com.awan.sektor.engine.NativeBridge
import com.awan.sektor.engine.PersistencePartitioner
import com.awan.sektor.engine.PersistencePreset
import com.awan.sektor.engine.PersistenceRequest
import com.awan.sektor.engine.SelectedIsoInfo
import com.awan.sektor.engine.PartitionScheme
import com.awan.sektor.engine.VerifyMode
import com.awan.sektor.engine.WindowsIsoRequest
import com.awan.sektor.usb.UsbProbeState

enum class BootSelection(val label: String) {
    DISK_OR_ISO("Disk atau citra ISO (DD)"),
    WINDOWS_ISO("ISO Windows 10 / 11 (UEFI:NTFS)")
}

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
@Composable
fun IsoDdTab(
    bootSelection: BootSelection?,
    selectedIso: SelectedIsoInfo?,
    isoTooLarge: Boolean,
    selectedProbe: UsbProbeState?,
    verifyMode: VerifyMode,
    highSpeed: Boolean,
    persistence: PersistenceRequest,
    windowsRequest: WindowsIsoRequest,
    uefiNtfsAvailable: Boolean,
    isBusy: Boolean,
    canFlash: Boolean,
    checksumProgress: Float?,
    checksumResult: ChecksumResult?,
    onBootSelectionChange: (BootSelection) -> Unit,
    onPickIso: () -> Unit,
    onComputeChecksum: () -> Unit,
    onCancelChecksum: () -> Unit,
    onVerifyModeChange: (VerifyMode) -> Unit,
    onHighSpeedChange: (Boolean) -> Unit,
    onPersistenceChange: (PersistenceRequest) -> Unit,
    onWindowsRequestChange: (WindowsIsoRequest) -> Unit,
    onStartFlash: () -> Unit,
    onStartWindowsIso: () -> Unit,
    onCancelOperation: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var bootExpanded by remember { mutableStateOf(false) }
    var presetExpanded by remember { mutableStateOf(false) }
    var winSchemeExpanded by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Boot Selection & ISO Picker
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Pasang ISO", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                ExposedDropdownMenuBox(
                    expanded = bootExpanded,
                    onExpandedChange = { if (!isBusy) bootExpanded = it }
                ) {
                    OutlinedTextField(
                        value = bootSelection?.label ?: "",
                        onValueChange = {},
                        readOnly = true,
                        enabled = !isBusy,
                        label = { Text("Pilihan Boot") },
                        placeholder = { Text("Pilih mode boot...") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bootExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                        singleLine = true
                    )
                    ExposedDropdownMenu(
                        expanded = bootExpanded,
                        onDismissRequest = { bootExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(BootSelection.DISK_OR_ISO.label) },
                            onClick = {
                                onBootSelectionChange(BootSelection.DISK_OR_ISO)
                                bootExpanded = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(BootSelection.WINDOWS_ISO.label) },
                            onClick = {
                                onBootSelectionChange(BootSelection.WINDOWS_ISO)
                                bootExpanded = false
                            }
                        )
                    }
                }

                if (selectedIso != null) {
                    Text(selectedIso.displayName, fontWeight = FontWeight.Medium)
                    val meta = selectedIso.metadata
                    val labelLine = buildString {
                        append("Ukuran: ${Formatters.formatBytes(selectedIso.sizeBytes)}")
                        meta.volumeLabel?.let { append("  ·  Label: $it") }
                    }
                    Text(
                        labelLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val tags = buildList {
                        if (meta.isHybridMbr) add("Hybrid MBR")
                        if (meta.isIso9660) add("ISO9660")
                        if (meta.hasUdf) add("UDF")
                    }
                    if (tags.isNotEmpty()) {
                        Text(
                            "Format terdeteksi: ${tags.joinToString(" · ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (meta.isLikelyNonHybridUdf && bootSelection == BootSelection.DISK_OR_ISO) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                "Terdeteksi ISO Windows. Gunakan mode Windows agar bisa boot.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        TextButton(
                            onClick = { onBootSelectionChange(BootSelection.WINDOWS_ISO) },
                            enabled = !isBusy,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                        ) {
                            Text("Pindah ke Mode ISO Windows")
                        }
                    }
                } else {
                    Text(
                        "Belum ada file dipilih.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (selectedIso != null && bootSelection == null && !isBusy) {
                    Text(
                        "Pilih mode boot di atas untuk melanjutkan.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (isoTooLarge && selectedProbe is UsbProbeState.Ready) {
                    Text(
                        "Ukuran ISO melebihi kapasitas drive (${Formatters.formatDriveCapacity(selectedProbe.capacityBytes)}).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickIso, enabled = !isBusy) {
                        Text(if (selectedIso == null) "Pilih File ISO / IMG" else "Ganti File")
                    }
                    if (selectedIso != null) {
                        if (checksumProgress != null) {
                            TextButton(onClick = onCancelChecksum) {
                                Text("Batal Hash")
                            }
                        } else {
                            TextButton(onClick = onComputeChecksum, enabled = !isBusy) {
                                Text(if (checksumResult == null) "Cek Checksum" else "Hitung Ulang")
                            }
                        }
                    }
                }

                if (checksumProgress != null) {
                    val pct = (checksumProgress * 100f).toInt()
                    PolishedProgressBar(progress = checksumProgress, height = 6.dp)
                    Text(
                        "Menghitung MD5 & SHA-256... $pct%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (checksumResult != null) {
                    ChecksumRow(
                        label = "MD5",
                        value = checksumResult.md5,
                        onCopy = { clipboard.setText(AnnotatedString(checksumResult.md5)) }
                    )
                    ChecksumRow(
                        label = "SHA-256",
                        value = checksumResult.sha256,
                        onCopy = { clipboard.setText(AnnotatedString(checksumResult.sha256)) }
                    )
                }
            }
        }


        // Live Linux Persistence Partition (DD Mode)
        if (bootSelection == BootSelection.DISK_OR_ISO && selectedIso != null && !isoTooLarge) {
            val readyCap = (selectedProbe as? UsbProbeState.Ready)?.capacityBytes ?: 0L
            val maxPersistBytes = (readyCap - selectedIso.sizeBytes - PersistencePartitioner.UI_OVERHEAD_BYTES).coerceAtLeast(0L)
            val minPersistBytes = PersistencePartitioner.UI_MIN_PERSIST_BYTES
            val canPersist = NativeBridge.isLoaded && maxPersistBytes >= minPersistBytes

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Partisi Persisten (ext4)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (!NativeBridge.isLoaded) {
                                    "Engine ext4 native tidak tersedia."
                                } else if (selectedProbe !is UsbProbeState.Ready) {
                                    "Hubungkan USB untuk cek sisa ruang."
                                } else if (maxPersistBytes < minPersistBytes) {
                                    "Sisa ruang di drive tidak cukup untuk partisi persisten."
                                } else {
                                    "Tersedia ${Formatters.formatBytes(maxPersistBytes)}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = persistence.enabled && canPersist,
                            onCheckedChange = { checked ->
                                val defaultSize = if (persistence.sizeBytes >= minPersistBytes) {
                                    persistence.sizeBytes.coerceAtMost(maxPersistBytes)
                                } else {
                                    minOf(maxPersistBytes, maxOf(minPersistBytes, maxPersistBytes / 2L))
                                }
                                onPersistenceChange(
                                    persistence.copy(
                                        enabled = checked,
                                        sizeBytes = defaultSize
                                    )
                                )
                            },
                            enabled = !isBusy && canPersist
                        )
                    }

                    if (persistence.enabled && canPersist) {
                        val effectiveBytes = if (persistence.useAllRemaining) {
                            maxPersistBytes
                        } else {
                            persistence.sizeBytes.coerceIn(minPersistBytes, maxPersistBytes)
                        }
                        val maxMb = (maxPersistBytes / (1024L * 1024L)).toFloat().coerceAtLeast(16f)
                        val curMb = (effectiveBytes / (1024L * 1024L)).toFloat().coerceIn(16f, maxMb)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Ukuran Partisi", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                            Text(
                                Formatters.formatBytes(effectiveBytes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Slider(
                            value = curMb,
                            onValueChange = { mb ->
                                val steppedMb = ((mb.toLong() + 16L) / 32L).coerceAtLeast(1L) * 32L
                                val bytes = (steppedMb * 1024L * 1024L).coerceIn(minPersistBytes, maxPersistBytes)
                                onPersistenceChange(
                                    persistence.copy(
                                        sizeBytes = bytes,
                                        useAllRemaining = bytes >= maxPersistBytes - 32L * 1024L * 1024L
                                    )
                                )
                            },
                            valueRange = 16f..maxMb,
                            enabled = !isBusy
                        )

                        ExposedDropdownMenuBox(
                            expanded = presetExpanded,
                            onExpandedChange = { if (!isBusy) presetExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = persistence.preset.displayName,
                                onValueChange = {},
                                readOnly = true,
                                enabled = !isBusy,
                                label = { Text("Preset Distro") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = presetExpanded) },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth(),
                                singleLine = true
                            )
                            ExposedDropdownMenu(
                                expanded = presetExpanded,
                                onDismissRequest = { presetExpanded = false }
                            ) {
                                PersistencePreset.entries.forEach { preset ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(preset.displayName, style = MaterialTheme.typography.bodyMedium)
                                                Text(
                                                    preset.description,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = {
                                            onPersistenceChange(persistence.copy(preset = preset))
                                            presetExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        if (persistence.preset == PersistencePreset.CUSTOM) {
                            OutlinedTextField(
                                value = persistence.customLabel,
                                onValueChange = { onPersistenceChange(persistence.copy(customLabel = it.take(16))) },
                                enabled = !isBusy,
                                label = { Text("Label volume") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (!selectedIso.metadata.isHybridMbr) {
                            Text(
                                "Peringatan: ISO ini belum terdeteksi sebagai Hybrid MBR. Jika tidak memiliki tabel partisi GPT, penambahan partisi persisten akan gagal.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }


        // Windows 10/11 Installation Options (UEFI:NTFS)
        if (bootSelection == BootSelection.WINDOWS_ISO) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Opsi Instalasi Windows", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                    OutlinedTextField(
                        value = windowsRequest.volumeLabel,
                        onValueChange = { onWindowsRequestChange(windowsRequest.copy(volumeLabel = it.take(32))) },
                        enabled = !isBusy,
                        label = { Text("Label volume") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    ExposedDropdownMenuBox(
                        expanded = winSchemeExpanded,
                        onExpandedChange = { if (!isBusy) winSchemeExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = windowsRequest.scheme.label,
                            onValueChange = {},
                            readOnly = true,
                            enabled = !isBusy,
                            label = { Text("Tabel Partisi") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = winSchemeExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth(),
                            singleLine = true
                        )
                        ExposedDropdownMenu(
                            expanded = winSchemeExpanded,
                            onDismissRequest = { winSchemeExpanded = false }
                        ) {
                            PartitionScheme.entries.forEach { scheme ->
                                DropdownMenuItem(
                                    text = { Text(scheme.label) },
                                    onClick = {
                                        onWindowsRequestChange(windowsRequest.copy(scheme = scheme))
                                        winSchemeExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    Text(
                        "Kustomisasi Windows (autounattend.xml)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )

                    WinOptionCheckbox(
                        checked = windowsRequest.bypassTpmRamSecureBoot,
                        enabled = !isBusy,
                        label = "Lewati syarat RAM, TPM & Secure Boot",
                        onCheckedChange = { onWindowsRequestChange(windowsRequest.copy(bypassTpmRamSecureBoot = it)) }
                    )
                    WinOptionCheckbox(
                        checked = windowsRequest.bypassOnlineAccount,
                        enabled = !isBusy,
                        label = "Lewati akun Microsoft",
                        onCheckedChange = { onWindowsRequestChange(windowsRequest.copy(bypassOnlineAccount = it)) }
                    )
                    WinOptionCheckbox(
                        checked = windowsRequest.disableBitLocker,
                        enabled = !isBusy,
                        label = "Matikan enkripsi BitLocker",
                        onCheckedChange = { onWindowsRequestChange(windowsRequest.copy(disableBitLocker = it)) }
                    )
                    WinOptionCheckbox(
                        checked = windowsRequest.disableDataCollection,
                        enabled = !isBusy,
                        label = "Matikan telemetri",
                        onCheckedChange = { onWindowsRequestChange(windowsRequest.copy(disableDataCollection = it)) }
                    )

                    OutlinedTextField(
                        value = windowsRequest.localUsername,
                        onValueChange = { onWindowsRequestChange(windowsRequest.copy(localUsername = it.take(20))) },
                        enabled = !isBusy,
                        label = { Text("Nama akun lokal (opsional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (!NativeBridge.isLoaded) {
                        Text(
                            "Mode Windows tidak tersedia di build ini.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else if (!uefiNtfsAvailable) {
                        Text(
                            "Aset bootloader UEFI:NTFS tidak ditemukan di dalam APK.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // Options & Flash Action
        if (bootSelection != null || isBusy) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (bootSelection == BootSelection.DISK_OR_ISO) {
                    Text("Verifikasi", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        VerifyMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = verifyMode == mode,
                                onClick = { onVerifyModeChange(mode) },
                                enabled = !isBusy,
                                shape = SegmentedButtonDefaults.itemShape(index, VerifyMode.entries.size)
                            ) {
                                Text(mode.label)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Mode cepat",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = highSpeed,
                        onCheckedChange = onHighSpeedChange,
                        enabled = !isBusy
                    )
                }

                if (isBusy) {
                    Button(
                        onClick = onCancelOperation,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Batalkan")
                    }
                } else {
                    when (bootSelection) {
                        BootSelection.WINDOWS_ISO -> {
                            Button(
                                onClick = onStartWindowsIso,
                                modifier = Modifier.fillMaxWidth(),
                                enabled = canFlash && NativeBridge.isLoaded && uefiNtfsAvailable
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Buat USB Windows")
                            }
                        }
                        BootSelection.DISK_OR_ISO -> {
                            Button(
                                onClick = onStartFlash,
                                modifier = Modifier.fillMaxWidth(),
                                enabled = canFlash
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Mulai Pasang")
                            }
                        }
                        null -> Unit
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun ChecksumRow(label: String, value: String, onCopy: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
            TextButton(
                onClick = onCopy,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text("Copy", fontSize = 11.sp)
            }
        }
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            lineHeight = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun WinOptionCheckbox(
    checked: Boolean,
    enabled: Boolean,
    label: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}
