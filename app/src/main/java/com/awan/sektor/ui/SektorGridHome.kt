package com.awan.sektor.ui

import com.awan.sektor.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
        title = "Pasang ISO",
        subtitle = "Linux & file ISO lainnya",
        badge = "ISO",
        thumbnail = SektorTaskThumbnail.ISO_DD,
        tabIndex = 0,
        isWindowsIso = false
    ),
    WINDOWS_ISO(
        title = "Pasang Windows",
        subtitle = "Bootable Windows 10 & 11",
        badge = "WIN",
        thumbnail = SektorTaskThumbnail.WINDOWS_ISO,
        tabIndex = 0,
        isWindowsIso = true
    ),
    VENTOY(
        title = "Ventoy",
        subtitle = "Banyak ISO di 1 flashdisk",
        badge = "BOOT",
        thumbnail = SektorTaskThumbnail.VENTOY,
        tabIndex = 1
    ),
    FORMAT(
        title = "Format USB",
        subtitle = "Hapus & ubah sistem file",
        badge = "DISK",
        thumbnail = SektorTaskThumbnail.FORMAT,
        tabIndex = 2
    ),
    FILE_MANAGER(
        title = "Kelola File",
        subtitle = "Buka, salin & hapus isi USB",
        badge = "FILE",
        thumbnail = SektorTaskThumbnail.FILE_MANAGER,
        tabIndex = 3
    ),
    DOWNLOAD_USB(
        title = "Unduh ISO",
        subtitle = "Simpan langsung ke flashdisk",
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
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        rows.forEach { pair ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                            .fillMaxHeight()
                            .clickable(enabled = enabled) { onSelectTask(task) },
                        shape = RoundedCornerShape(18.dp),
                        color = glass.cardFillTop,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, glass.cardBorderTop)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SektorTaskThumbnailCard(
                                task = task.thumbnail,
                                accent = accent
                            )
                            Text(
                                text = task.localizedTitle(),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = task.localizedSubtitle(),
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
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.localizedTitle(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = task.localizedSubtitle(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
