package com.awan.sektor.ui

import com.awan.sektor.ipc.NativeRuntimeStatus
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.awan.sektor.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.awan.sektor.engine.PartitionScheme
import com.awan.sektor.engine.TargetFilesystem
import com.awan.sektor.engine.VentoyAssetMeta
import com.awan.sektor.engine.VentoyDiskInfo
import com.awan.sektor.engine.VentoyOperation
import com.awan.sektor.engine.VentoyRequest

private val VENTOY_CLUSTER_OPTIONS = listOf(
    0 to "Otomatis (Default)",
    4 * 1024 to "4 KB",
    8 * 1024 to "8 KB",
    16 * 1024 to "16 KB",
    32 * 1024 to "32 KB",
    64 * 1024 to "64 KB",
    128 * 1024 to "128 KB"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VentoyTab(
    packageMeta: VentoyAssetMeta?,
    diskInfo: VentoyDiskInfo?,
    request: VentoyRequest,
    isBusy: Boolean,
    canRun: Boolean,
    onRequestChange: (VentoyRequest) -> Unit,
    onAction: (VentoyOperation) -> Unit,
    onOpenConfigHub: (Int) -> Unit,
    onOpenVentoyFolder: ((String) -> Unit)? = null,
    onDownloadToVentoy: (() -> Unit)? = null,
    onOpenPersistenceWizard: (() -> Unit)? = null,
    onCancelOperation: () -> Unit
) {
    val nativeRuntime by NativeRuntimeStatus.state.collectAsStateWithLifecycle()
    var schemeExpanded by remember { mutableStateOf(false) }
    var fsExpanded by remember { mutableStateOf(false) }
    var clusterExpanded by remember { mutableStateOf(false) }

    val hasAssets = packageMeta != null
    val needsUpdate = packageMeta != null && diskInfo != null && diskInfo.version != packageMeta.version

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.ventoy_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(stringResource(R.string.ventoy_version_app), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = packageMeta?.version ?: stringResource(R.string.common_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasAssets) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(stringResource(R.string.ventoy_version_usb), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val deviceLabel = when {
                        diskInfo == null -> stringResource(R.string.ventoy_not_installed)
                        needsUpdate -> stringResource(R.string.ventoy_update_available_fmt, diskInfo.version)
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
                        true -> stringResource(R.string.common_enabled)
                        false -> stringResource(R.string.common_disabled)
                        null -> stringResource(R.string.common_unknown)
                    }
                    Text(
                        text = stringResource(R.string.ventoy_detail_fmt, diskInfo.scheme.name, diskInfo.part1Fs ?: "?", sbText),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (!hasAssets) {
                    Text(
                        stringResource(R.string.ventoy_assets_missing),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ExposedDropdownMenuBox(
                    expanded = schemeExpanded,
                    onExpandedChange = { if (!isBusy) schemeExpanded = it }
                ) {
                    OutlinedTextField(
                        value = request.scheme.localizedLabel(),
                        onValueChange = {},
                        readOnly = true,
                        enabled = !isBusy,
                        label = { Text(stringResource(R.string.ventoy_label_scheme)) },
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
                                text = { Text(scheme.localizedLabel()) },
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
                        label = { Text(stringResource(R.string.ventoy_label_fs)) },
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
                        val ntfsAvailable = nativeRuntime.isLoaded
                        TargetFilesystem.entries.filter { it != TargetFilesystem.EXT4 }.forEach { fs ->
                            val enabled = fs != TargetFilesystem.NTFS || ntfsAvailable
                            val label = if (!enabled) stringResource(R.string.ventoy_ntfs_unavailable) else fs.label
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
                val clusterLabel = localizedClusterLabel(request.clusterSizeBytes)

                ExposedDropdownMenuBox(
                    expanded = clusterExpanded,
                    onExpandedChange = { if (!isBusy) clusterExpanded = it }
                ) {
                    OutlinedTextField(
                        value = clusterLabel,
                        onValueChange = {},
                        readOnly = true,
                        enabled = !isBusy,
                        label = { Text(stringResource(R.string.ventoy_label_cluster)) },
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
                        visibleClusters.forEach { (bytes, _) ->
                            DropdownMenuItem(
                                text = { Text(localizedClusterLabel(bytes)) },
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
                    Text("Secure Boot", style = MaterialTheme.typography.bodyMedium)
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
                    Text(stringResource(R.string.common_align_4k), style = MaterialTheme.typography.bodyMedium)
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
                            Text(stringResource(R.string.ventoy_btn_install))
                        }
                        FilledTonalButton(
                            onClick = { onAction(VentoyOperation.UPDATE) },
                            enabled = canRun && hasAssets && diskInfo != null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.ventoy_btn_update))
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
                            Text(stringResource(R.string.ventoy_btn_clean))
                        }
                        OutlinedButton(
                            onClick = { onOpenConfigHub(0) },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.ventoy_btn_config))
                        }
                    }
                    if (diskInfo != null && nativeRuntime.isLoaded && onOpenVentoyFolder != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onOpenVentoyFolder("/ventoy") },
                                enabled = canRun,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.ventoy_btn_manage_folder))
                            }
                            OutlinedButton(
                                onClick = { onOpenVentoyFolder("/") },
                                enabled = canRun,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.ventoy_btn_open_files))
                            }
                        }
                        if (onDownloadToVentoy != null) {
                            OutlinedButton(
                                onClick = onDownloadToVentoy,
                                enabled = canRun,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.ventoy_btn_download_iso))
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (onOpenPersistenceWizard != null) {
                                OutlinedButton(
                                    onClick = onOpenPersistenceWizard,
                                    enabled = canRun,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(stringResource(R.string.ventoy_btn_persistence), maxLines = 1)
                                }
                            }
                            OutlinedButton(
                                onClick = { onOpenConfigHub(1) },
                                enabled = canRun,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.ventoy_btn_grub_theme), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

    }

}
