package com.awan.sektor.ui

import com.awan.sektor.ipc.NativeRuntimeStatus
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.awan.sektor.R
import androidx.compose.ui.res.stringResource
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
    val nativeRuntime by NativeRuntimeStatus.state.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    var bootExpanded by remember { mutableStateOf(false) }
    var presetExpanded by remember { mutableStateOf(false) }
    var winSchemeExpanded by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Boot Selection & ISO Picker
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.iso_card_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                ExposedDropdownMenuBox(
                    expanded = bootExpanded,
                    onExpandedChange = { if (!isBusy) bootExpanded = it }
                ) {
                    OutlinedTextField(
                        value = bootSelection?.localizedLabel() ?: "",
                        onValueChange = {},
                        readOnly = true,
                        enabled = !isBusy,
                        label = { Text(stringResource(R.string.iso_boot_selection)) },
                        placeholder = { Text(stringResource(R.string.iso_boot_placeholder)) },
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
                            text = { Text(BootSelection.DISK_OR_ISO.localizedLabel()) },
                            onClick = {
                                onBootSelectionChange(BootSelection.DISK_OR_ISO)
                                bootExpanded = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(BootSelection.WINDOWS_ISO.localizedLabel()) },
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
                        append(stringResource(R.string.common_size_fmt, Formatters.formatBytes(selectedIso.sizeBytes)))
                        meta.volumeLabel?.let { append("  ·  " + stringResource(R.string.common_label_inline_fmt, it)) }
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
                            stringResource(R.string.iso_detected_format_fmt, tags.joinToString(" · ")),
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
                                stringResource(R.string.iso_windows_detected_warn),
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
                            Text(stringResource(R.string.iso_switch_to_windows))
                        }
                    }
                } else {
                    Text(
                        stringResource(R.string.iso_no_file_selected),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (selectedIso != null && bootSelection == null && !isBusy) {
                    Text(
                        stringResource(R.string.iso_choose_boot_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (isoTooLarge && selectedProbe is UsbProbeState.Ready) {
                    Text(
                        stringResource(R.string.iso_too_large_fmt, Formatters.formatDriveCapacity(selectedProbe.capacityBytes)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickIso, enabled = !isBusy) {
                        Text(stringResource(if (selectedIso == null) R.string.iso_pick_file else R.string.iso_change_file))
                    }
                    if (selectedIso != null) {
                        if (checksumProgress != null) {
                            TextButton(onClick = onCancelChecksum) {
                                Text(stringResource(R.string.iso_cancel_hash))
                            }
                        } else {
                            TextButton(onClick = onComputeChecksum, enabled = !isBusy) {
                                Text(stringResource(if (checksumResult == null) R.string.iso_check_checksum else R.string.iso_recompute_checksum))
                            }
                        }
                    }
                }

                if (checksumProgress != null) {
                    val pct = (checksumProgress * 100f).toInt()
                    PolishedProgressBar(progress = checksumProgress, height = 6.dp)
                    Text(
                        stringResource(R.string.iso_computing_hash_fmt, pct),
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
            val canPersist = nativeRuntime.isLoaded && maxPersistBytes >= minPersistBytes

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.iso_persist_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (!nativeRuntime.isLoaded) {
                                    stringResource(R.string.iso_persist_no_ext4)
                                } else if (selectedProbe !is UsbProbeState.Ready) {
                                    stringResource(R.string.iso_persist_connect_usb)
                                } else if (maxPersistBytes < minPersistBytes) {
                                    stringResource(R.string.iso_persist_not_enough_space)
                                } else {
                                    stringResource(R.string.iso_persist_available_fmt, Formatters.formatBytes(maxPersistBytes))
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
                            Text(stringResource(R.string.iso_persist_size), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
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
                                value = persistence.preset.localizedDisplayName(),
                                onValueChange = {},
                                readOnly = true,
                                enabled = !isBusy,
                                label = { Text(stringResource(R.string.iso_persist_distro_preset)) },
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
                                                Text(preset.localizedDisplayName(), style = MaterialTheme.typography.bodyMedium)
                                                Text(
                                                    preset.localizedDescription(),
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
                                label = { Text(stringResource(R.string.common_volume_label)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (!selectedIso.metadata.isHybridMbr) {
                            Text(
                                stringResource(R.string.iso_persist_non_hybrid_warn),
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
                    Text(stringResource(R.string.iso_win_options_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                    OutlinedTextField(
                        value = windowsRequest.volumeLabel,
                        onValueChange = { onWindowsRequestChange(windowsRequest.copy(volumeLabel = it.take(32))) },
                        enabled = !isBusy,
                        label = { Text(stringResource(R.string.common_volume_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    ExposedDropdownMenuBox(
                        expanded = winSchemeExpanded,
                        onExpandedChange = { if (!isBusy) winSchemeExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = windowsRequest.scheme.localizedLabel(),
                            onValueChange = {},
                            readOnly = true,
                            enabled = !isBusy,
                            label = { Text(stringResource(R.string.common_partition_scheme)) },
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
                                    text = { Text(scheme.localizedLabel()) },
                                    onClick = {
                                        onWindowsRequestChange(windowsRequest.copy(scheme = scheme))
                                        winSchemeExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    Text(
                        stringResource(R.string.iso_win_customize_title),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )

                    WinOptionCheckbox(
                        checked = windowsRequest.bypassTpmRamSecureBoot,
                        enabled = !isBusy,
                        label = stringResource(R.string.iso_win_bypass_tpm),
                        onCheckedChange = { onWindowsRequestChange(windowsRequest.copy(bypassTpmRamSecureBoot = it)) }
                    )
                    WinOptionCheckbox(
                        checked = windowsRequest.bypassOnlineAccount,
                        enabled = !isBusy,
                        label = stringResource(R.string.iso_win_bypass_nro),
                        onCheckedChange = { onWindowsRequestChange(windowsRequest.copy(bypassOnlineAccount = it)) }
                    )
                    WinOptionCheckbox(
                        checked = windowsRequest.disableBitLocker,
                        enabled = !isBusy,
                        label = stringResource(R.string.iso_win_disable_bitlocker),
                        onCheckedChange = { onWindowsRequestChange(windowsRequest.copy(disableBitLocker = it)) }
                    )
                    WinOptionCheckbox(
                        checked = windowsRequest.disableDataCollection,
                        enabled = !isBusy,
                        label = stringResource(R.string.iso_win_disable_telemetry),
                        onCheckedChange = { onWindowsRequestChange(windowsRequest.copy(disableDataCollection = it)) }
                    )

                    OutlinedTextField(
                        value = windowsRequest.localUsername,
                        onValueChange = { onWindowsRequestChange(windowsRequest.copy(localUsername = it.take(20))) },
                        enabled = !isBusy,
                        label = { Text(stringResource(R.string.iso_win_local_user)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (!nativeRuntime.isLoaded) {
                        Text(
                            stringResource(R.string.iso_win_unavailable_build),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else if (!uefiNtfsAvailable) {
                        Text(
                            stringResource(R.string.iso_win_uefi_missing),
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
                    Text(stringResource(R.string.iso_verify_label), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        VerifyMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = verifyMode == mode,
                                onClick = { onVerifyModeChange(mode) },
                                enabled = !isBusy,
                                shape = SegmentedButtonDefaults.itemShape(index, VerifyMode.entries.size)
                            ) {
                                Text(mode.localizedLabel())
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
                        stringResource(R.string.iso_fast_mode),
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
                        Text(stringResource(R.string.common_cancel_action))
                    }
                } else {
                    when (bootSelection) {
                        BootSelection.WINDOWS_ISO -> {
                            Button(
                                onClick = onStartWindowsIso,
                                modifier = Modifier.fillMaxWidth(),
                                enabled = canFlash && nativeRuntime.isLoaded && uefiNtfsAvailable
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.iso_btn_create_windows))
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
                                Text(stringResource(R.string.iso_btn_start_flash))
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
                Text(stringResource(R.string.common_copy), fontSize = 11.sp)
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
