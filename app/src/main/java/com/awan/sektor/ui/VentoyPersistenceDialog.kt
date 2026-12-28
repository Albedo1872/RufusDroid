package com.awan.sektor.ui

import com.awan.sektor.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Immutable
import androidx.compose.animation.AnimatedContent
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
import com.awan.sektor.engine.Formatters
import com.awan.sektor.engine.UsbFileManager
import com.awan.sektor.engine.VentoyDatFile
import com.awan.sektor.engine.VentoyPersistenceEngine
import com.awan.sektor.engine.VentoyPersistenceLink
import com.awan.sektor.engine.VentoyPersistencePreset
import com.awan.sektor.engine.VentoyPersistenceRequest
import com.awan.sektor.engine.VentoyPersistenceScanResult

@Immutable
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
    val context = LocalContext.current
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

    val validationError = remember(context, scan, sanitizedName, parsedSizeMb, effectiveLabel, overwriteExisting, matchingExisting) {
        if (scan == null) {
            context.getString(R.string.vp_err_waiting_scan)
        } else if (parsedSizeMb == null || parsedSizeMb <= 0L) {
            context.getString(R.string.vp_err_invalid_size)
        } else if (matchingExisting != null && !overwriteExisting) {
            context.getString(R.string.vp_err_file_exists_fmt, sanitizedName)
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

    SektorAnimatedDialog(
        onDismissRequest = onDismiss,
        canDismiss = !isBusy
    ) { dismiss ->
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
                            text = stringResource(R.string.vp_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = if (scan != null) {
                            stringResource(R.string.vp_subtitle_fmt, scan.partition.fsLabel, Formatters.formatBytes(scan.freeBytes))
                        } else {
                            stringResource(R.string.vp_scanning)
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
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.cd_reload), modifier = Modifier.size(19.dp))
                    }
                    IconButton(onClick = dismiss, enabled = !isBusy, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close), modifier = Modifier.size(19.dp))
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

                GlassSegmentedTabs(
                    titles = listOf(stringResource(R.string.vp_tab_create), stringResource(R.string.vp_tab_installed_fmt, installedCount)),
                    selectedIndex = activeTab,
                    enabled = true,
                    onSelect = { activeTab = it },
                    height = 40.dp
                )

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider()

                AnimatedContent(
                    targetState = activeTab,
                    transitionSpec = { SektorMotion.subTabTransition(targetState > initialState) },
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth(),
                    label = "persistTab"
                ) { tab ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (tab == 0) {
                        // Preset dropdown
                        ExposedDropdownMenuBox(
                            expanded = presetExpanded,
                            onExpandedChange = { if (!busy) presetExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = preset.localizedDisplayName(),
                                onValueChange = {},
                                readOnly = true,
                                enabled = !busy,
                                label = { Text(stringResource(R.string.iso_persist_distro_preset)) },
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
                                                Text(p.localizedDisplayName(), style = MaterialTheme.typography.bodyMedium)
                                                val meta = if (p == VentoyPersistencePreset.CUSTOM) {
                                                    stringResource(R.string.vp_meta_custom)
                                                } else if (p.createPersistenceConf) {
                                                    stringResource(R.string.vp_meta_label_conf_fmt, p.volumeLabel)
                                                } else {
                                                    stringResource(R.string.common_label_inline_fmt, p.volumeLabel)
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
                                label = { Text(stringResource(R.string.vp_custom_label)) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = customConf,
                                    onCheckedChange = { customConf = it },
                                    enabled = !busy
                                )
                                Text(stringResource(R.string.vp_create_conf_cb), style = MaterialTheme.typography.bodySmall)
                            }
                        } else {
                            val hint = if (effectiveConf) {
                                stringResource(R.string.vp_hint_label_conf_fmt, effectiveLabel)
                            } else {
                                stringResource(R.string.vp_hint_label_fmt, effectiveLabel)
                            }
                            Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        // Size quick chips
                        Text(stringResource(R.string.vp_size_title), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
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
                            label = { Text(stringResource(R.string.vp_custom_size_label)) },
                            supportingText = {
                                val helper = if (isFat32) {
                                    stringResource(R.string.vp_fat32_limit_fmt, VentoyPersistenceEngine.FAT32_SAFE_MAX_MB)
                                } else {
                                    stringResource(R.string.vp_size_hint)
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
                                value = selectedIso ?: stringResource(R.string.vp_no_link_yet),
                                onValueChange = {},
                                readOnly = true,
                                enabled = !busy,
                                singleLine = true,
                                label = { Text(stringResource(R.string.vp_link_iso_label_fmt, isoList.size)) },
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
                                    text = { Text(stringResource(R.string.vp_no_link_yet)) },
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
                            label = { Text(stringResource(R.string.vp_filename_label)) },
                            supportingText = {
                                Text(stringResource(R.string.vp_filename_dest_fmt, sanitizedName), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = overwriteExisting,
                                onCheckedChange = { overwriteExisting = it },
                                enabled = !busy
                            )
                            Text(stringResource(R.string.vp_overwrite_cb), style = MaterialTheme.typography.bodySmall)
                        }

                        if (selectedIso != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = autoSelect,
                                    onCheckedChange = { autoSelect = it },
                                    enabled = !busy
                                )
                                Text(stringResource(R.string.vp_autosel_cb), style = MaterialTheme.typography.bodySmall)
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
                                text = stringResource(R.string.vp_empty_installed),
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
                                text = stringResource(R.string.vp_other_links),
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
                                        ) { Text(stringResource(R.string.vp_unlink), fontSize = 12.sp) }
                                    }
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
                    TextButton(onClick = dismiss, enabled = !isBusy) {
                        Text(stringResource(if (activeTab == 0) R.string.common_cancel else R.string.common_close))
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
                            Text(stringResource(R.string.vp_btn_create_save))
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
            title = { Text(stringResource(R.string.vp_delete_title)) },
            text = {
                Text(stringResource(R.string.vp_delete_body_fmt, dat.path, Formatters.formatBytes(dat.sizeBytes)))
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDelete = null
                        onDelete(dat.path)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.common_cancel)) }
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
                    text = stringResource(R.string.vp_not_linked),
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
                        ) { Text(stringResource(R.string.vp_unlink), fontSize = 11.sp) }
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
                    Text(stringResource(if (links.isEmpty()) R.string.vp_link else R.string.vp_change_iso), fontSize = 12.sp)
                }
                TextButton(
                    onClick = onDelete,
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text(stringResource(R.string.common_delete), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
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
        title = { Text(stringResource(R.string.vp_relink_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(backendPath, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { expanded = it }
                ) {
                    OutlinedTextField(
                        value = chosen.ifEmpty { stringResource(R.string.vp_no_iso_found) },
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        label = { Text(stringResource(R.string.vp_pick_iso_label)) },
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
                    Text(stringResource(R.string.vp_autosel_cb), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(chosen, autoSelect) }, enabled = chosen.isNotBlank()) {
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        }
    )
}
