package com.awan.sektor.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

enum class GridTaskDestination(
    val title: String,
    val subtitle: String,
    val badge: String,
    val thumbnail: SektorTaskThumbnail,
    val tabIndex: Int,
    val isWindowsIso: Boolean = false,
    val openDownloadDirectly: Boolean = false
) {
    ISO_DD(
        title = "Flash ISO / DD",
        subtitle = "Tulis ISO & cek SHA-256",
        badge = "RAW",
        thumbnail = SektorTaskThumbnail.ISO_DD,
        tabIndex = 0,
        isWindowsIso = false
    ),
    WINDOWS_ISO(
        title = "Windows UEFI:NTFS",
        subtitle = "Bypass TPM, NRO & akun lokal",
        badge = "WIN11",
        thumbnail = SektorTaskThumbnail.WINDOWS_ISO,
        tabIndex = 0,
        isWindowsIso = true
    ),
    VENTOY(
        title = "Ventoy Multiboot",
        subtitle = "Instal, .dat & tema GRUB2",
        badge = "BOOT",
        thumbnail = SektorTaskThumbnail.VENTOY,
        tabIndex = 1
    ),
    FORMAT(
        title = "Format Drive",
        subtitle = "MBR/GPT · exFAT/NTFS/ext4",
        badge = "DISK",
        thumbnail = SektorTaskThumbnail.FORMAT,
        tabIndex = 2
    ),
    FILE_MANAGER(
        title = "File Manager",
        subtitle = "Kelola file, salin & ekspor",
        badge = "FS",
        thumbnail = SektorTaskThumbnail.FILE_MANAGER,
        tabIndex = 3
    ),
    DOWNLOAD_USB(
        title = "Unduh ke USB",
        subtitle = "Streaming ISO tanpa penuhin HP",
        badge = "NET",
        thumbnail = SektorTaskThumbnail.DOWNLOAD_USB,
        tabIndex = 1,
        openDownloadDirectly = true
    )
}

@Composable
fun SektorGridLauncher(
    enabled: Boolean,
    onSelectTask: (GridTaskDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    val glass = LocalSektorGlass.current
    val rows = GridTaskDestination.entries.chunked(2)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Pilih Tugas",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )

        rows.forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { task ->
                    val accent = when (task) {
                        GridTaskDestination.ISO_DD -> MaterialTheme.colorScheme.primary
                        GridTaskDestination.WINDOWS_ISO -> Color(0xFF0EA5E9)
                        GridTaskDestination.VENTOY -> Color(0xFF10B981)
                        GridTaskDestination.FORMAT -> Color(0xFFF59E0B)
                        GridTaskDestination.FILE_MANAGER -> Color(0xFF6366F1)
                        GridTaskDestination.DOWNLOAD_USB -> Color(0xFF06B6D4)
                    }
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(enabled = enabled) { onSelectTask(task) },
                        shape = RoundedCornerShape(18.dp),
                        color = glass.innerSurface.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, glass.cardBorderTop)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SektorTaskThumbnailCard(
                                task = task.thumbnail,
                                accent = accent
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = task.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.size(4.dp))
                                StatusPill(
                                    text = task.badge,
                                    textColor = accent,
                                    containerColor = accent.copy(alpha = 0.14f)
                                )
                            }
                            Text(
                                text = task.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (pair.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun SektorFocusedTaskHeader(
    task: GridTaskDestination,
    canBack: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        subtle = true,
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onBack,
                enabled = canBack,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Kembali ke Grid"
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = task.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            StatusPill(
                text = "FOKUS",
                textColor = MaterialTheme.colorScheme.primary,
                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            )
        }
    }
}
