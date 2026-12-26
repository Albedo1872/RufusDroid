package com.rufusdroid.app.ui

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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import com.rufusdroid.app.engine.FormatOperation
import com.rufusdroid.app.engine.FormatRequest
import com.rufusdroid.app.engine.PartitionScheme
import com.rufusdroid.app.engine.NativeBridge
import com.rufusdroid.app.engine.TargetFilesystem

private val CLUSTER_OPTIONS = listOf(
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
fun FormatTab(
    request: FormatRequest,
    isBusy: Boolean,
    canRun: Boolean,
    onRequestChange: (FormatRequest) -> Unit,
    onStartFormat: () -> Unit,
    onCancelOperation: () -> Unit
) {
    var schemeExpanded by remember { mutableStateOf(false) }
    var fsExpanded by remember { mutableStateOf(false) }
    var clusterExpanded by remember { mutableStateOf(false) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Format & Wipe Drive USB", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                FormatOperation.entries.forEachIndexed { index, op ->
                    SegmentedButton(
                        selected = request.operation == op,
                        onClick = { onRequestChange(request.copy(operation = op)) },
                        enabled = !isBusy,
                        shape = SegmentedButtonDefaults.itemShape(index, FormatOperation.entries.size)
                    ) {
                        Text(if (op == FormatOperation.QUICK_FORMAT) "Format Cepat" else "Wipe 1 MB")
                    }
                }
            }

            if (request.operation == FormatOperation.WIPE_ONLY) {
                Text(
                    "Menghapus 1 MB awal (MBR/GPT) dan 33 sektor akhir (backup GPT). " +
                        "Berguna untuk membersihkan struktur drive setelah DD Mode sebelum dipartisi ulang.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val maxLabelLen = if (request.filesystem == TargetFilesystem.NTFS) 32 else 11
                OutlinedTextField(
                    value = request.volumeLabel,
                    onValueChange = { onRequestChange(request.copy(volumeLabel = it.take(maxLabelLen))) },
                    enabled = !isBusy,
                    label = { Text("Label Volume (maks. $maxLabelLen karakter)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Partition Scheme
                ExposedDropdownMenuBox(
                    expanded = schemeExpanded,
                    onExpandedChange = { if (!isBusy) schemeExpanded = it }
                ) {
                    OutlinedTextField(
                        value = request.scheme.label,
                        onValueChange = {},
                        readOnly = true,
                        enabled = !isBusy,
                        label = { Text("Tabel Partisi") },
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

                // Filesystem
                ExposedDropdownMenuBox(
                    expanded = fsExpanded,
                    onExpandedChange = { if (!isBusy) fsExpanded = it }
                ) {
                    OutlinedTextField(
                        value = request.filesystem.label,
                        onValueChange = {},
                        readOnly = true,
                        enabled = !isBusy,
                        label = { Text("Sistem File") },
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
                        TargetFilesystem.entries.forEach { fs ->
                            val enabled = fs != TargetFilesystem.NTFS || ntfsAvailable
                            val label = if (!enabled) "NTFS (engine native tidak tersedia)" else fs.label
                            DropdownMenuItem(
                                text = { Text(label) },
                                enabled = enabled,
                                onClick = {
                                    val cap64k = fs == TargetFilesystem.FAT32 || fs == TargetFilesystem.NTFS
                                    val nextCluster = if (cap64k && request.clusterSizeBytes > 64 * 1024) 0 else request.clusterSizeBytes
                                    val nextMaxLabel = if (fs == TargetFilesystem.NTFS) 32 else 11
                                    onRequestChange(
                                        request.copy(
                                            filesystem = fs,
                                            clusterSizeBytes = nextCluster,
                                            volumeLabel = request.volumeLabel.take(nextMaxLabel)
                                        )
                                    )
                                    fsExpanded = false
                                }
                            )
                        }
                    }
                }

                // Cluster Size
                val visibleClusters = if (request.filesystem == TargetFilesystem.FAT32 || request.filesystem == TargetFilesystem.NTFS) {
                    CLUSTER_OPTIONS.filter { it.first <= 64 * 1024 }
                } else {
                    CLUSTER_OPTIONS
                }
                val currentClusterLabel = visibleClusters.firstOrNull { it.first == request.clusterSizeBytes }?.second
                    ?: "Otomatis (Default)"

                ExposedDropdownMenuBox(
                    expanded = clusterExpanded,
                    onExpandedChange = { if (!isBusy) clusterExpanded = it }
                ) {
                    OutlinedTextField(
                        value = currentClusterLabel,
                        onValueChange = {},
                        readOnly = true,
                        enabled = !isBusy,
                        label = { Text("Ukuran Cluster") },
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

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = request.align4k,
                        onCheckedChange = { onRequestChange(request.copy(align4k = it)) },
                        enabled = !isBusy
                    )
                    Text(
                        "Sejajarkan partisi 4K (offset 1 MB)",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                if (request.filesystem == TargetFilesystem.NTFS) {
                    Text(
                        "Catatan: Beberapa file manager bawaan Android tidak dapat membuka partisi NTFS secara langsung. NTFS terbaca normal di Windows, Linux, dan Ventoy.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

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
                Button(
                    onClick = onStartFormat,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = canRun,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.Build, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        if (request.operation == FormatOperation.WIPE_ONLY) "Hapus Tabel Partisi" else "Format Drive (${request.filesystem.label})"
                    )
                }
            }
        }
    }
}
