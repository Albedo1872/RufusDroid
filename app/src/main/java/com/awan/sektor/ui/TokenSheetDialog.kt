package com.awan.sektor.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.awan.sektor.BuildConfig
import com.awan.sektor.monetization.AdNetworkStatus
import com.awan.sektor.monetization.AdPlacement
import com.awan.sektor.monetization.MonetizationManager
import com.awan.sektor.monetization.PurchaseResult
import com.awan.sektor.monetization.RestoreResult
import com.awan.sektor.monetization.RewardResult
import com.awan.sektor.monetization.StoreProduct
import com.awan.sektor.monetization.TokenState
import com.awan.sektor.monetization.findActivity
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Ikon token heksagon khas Sektor (berbeda dari ikon petir standar).
 */
@Composable
fun TokenHexIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension * 0.44f
        val sw = (size.minDimension * 0.10f).coerceAtLeast(1.6f)

        val hex = Path().apply {
            for (i in 0 until 6) {
                val angle = (i * 60.0 - 30.0) * PI / 180.0
                val x = cx + (cos(angle) * r).toFloat()
                val y = cy + (sin(angle) * r).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        drawPath(hex, color = tint.copy(alpha = 0.16f))
        drawPath(hex, color = tint, style = Stroke(width = sw))

        val dr = r * 0.42f
        val diamond = Path().apply {
            moveTo(cx, cy - dr)
            lineTo(cx + dr, cy)
            lineTo(cx, cy + dr)
            lineTo(cx - dr, cy)
            close()
        }
        drawPath(diamond, color = tint)
    }
}

@Composable
private fun TokenStackIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        TokenHexIcon(
            tint = tint.copy(alpha = 0.55f),
            modifier = Modifier
                .size(16.dp)
                .align(Alignment.TopStart)
        )
        TokenHexIcon(
            tint = tint.copy(alpha = 0.75f),
            modifier = Modifier
                .size(16.dp)
                .align(Alignment.TopEnd)
        )
        TokenHexIcon(
            tint = tint,
            modifier = Modifier
                .size(18.dp)
                .align(Alignment.BottomCenter)
        )
    }
}

/**
 * Tombol pil saldo token ringkas di TopAppBar.
 */
@Composable
fun TokenBalanceChip(
    balance: Int,
    isPro: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glass = LocalSektorGlass.current
    val shape = remember { RoundedCornerShape(15.dp) }
    val bgColor = if (isPro) glass.statusSuccessBg else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.80f)
    val fgColor = if (isPro) glass.statusSuccess else MaterialTheme.colorScheme.onPrimaryContainer
    val borderColor = if (isPro) glass.statusSuccess.copy(alpha = 0.36f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)

    Surface(
        modifier = modifier
            .height(30.dp)
            .clip(shape)
            .clickable(enabled = enabled, onClick = onClick),
        shape = shape,
        color = bgColor,
        contentColor = fgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (isPro) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = "Sektor Pro",
                    tint = fgColor,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = "PRO",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = fgColor,
                    maxLines = 1
                )
            } else {
                TokenHexIcon(tint = fgColor, modifier = Modifier.size(14.dp))
                Text(
                    text = balance.toString(),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = fgColor,
                    maxLines = 1
                )
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Tambah token",
                    tint = fgColor.copy(alpha = 0.85f),
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

/**
 * Wadah slot iklan halaman awal:
 * - [AdPlacement.HOME_TOP_LARGE_BANNER]: kartu banner besar di bawah kartu USB.
 * - [AdPlacement.HOME_BOTTOM_BANNER]: banner panjang melayang di bagian bawah layar.
 * Saat SDK belum ditautkan dan [BuildConfig.AD_PREVIEW_PLACEHOLDERS] aktif, menampilkan pratinjau tata letak.
 */
@Composable
fun SektorAdBannerSlot(
    placement: AdPlacement,
    networkStatus: AdNetworkStatus,
    modifier: Modifier = Modifier
) {
    val glass = LocalSektorGlass.current
    val colors = MaterialTheme.colorScheme

    val isLive = MonetizationManager.isEnabled
    if (!isLive && !BuildConfig.AD_PREVIEW_PLACEHOLDERS) return

    val statusHint: String? = when (networkStatus) {
        AdNetworkStatus.OFFLINE -> "Tidak ada koneksi internet"
        AdNetworkStatus.AD_BLOCKED -> "Pemblokir iklan / DNS terdeteksi"
        else -> null
    }
    val isWarning = statusHint != null

    when (placement) {
        AdPlacement.HOME_TOP_LARGE_BANNER -> {
            val shape = remember { RoundedCornerShape(18.dp) }
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .heightIn(min = if (isLive) 250.dp else 196.dp),
                shape = shape,
                color = glass.cardSubtleTop,
                contentColor = colors.onSurface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isWarning && !isLive) colors.error.copy(alpha = 0.35f) else glass.divider
                )
            ) {
                if (isLive) {
                    MonetizationManager.BannerSlot(
                        placement = placement,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 250.dp)
                            .clip(shape)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(196.dp)
                            .padding(14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        StatusPill(
                            text = "IKLAN",
                            textColor = colors.onSurfaceVariant,
                            containerColor = colors.surfaceVariant.copy(alpha = 0.85f),
                            modifier = Modifier.align(Alignment.TopEnd)
                        )
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Banner Besar (300×250)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurfaceVariant
                            )
                            Text(
                                text = statusHint ?: "Pratinjau ruang iklan · belum terhubung SDK",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isWarning) colors.error else colors.onSurfaceVariant.copy(alpha = 0.8f),
                                fontWeight = if (isWarning) FontWeight.Medium else FontWeight.Normal,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }

        AdPlacement.HOME_BOTTOM_BANNER -> {
            val shape = remember { RoundedCornerShape(14.dp) }
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                shape = shape,
                color = glass.cardElevatedTop,
                contentColor = colors.onSurface,
                shadowElevation = 4.dp,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isWarning && !isLive) colors.error.copy(alpha = 0.35f) else glass.divider
                )
            ) {
                if (isLive) {
                    MonetizationManager.BannerSlot(
                        placement = placement,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(shape)
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusPill(
                            text = "AD",
                            textColor = colors.onSurfaceVariant,
                            containerColor = colors.surfaceVariant.copy(alpha = 0.9f)
                        )
                        Text(
                            text = statusHint ?: "Banner Melayang (320×50) · Pratinjau",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isWarning) colors.error else colors.onSurfaceVariant,
                            fontWeight = if (isWarning) FontWeight.Medium else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        AdPlacement.POST_OPERATION -> Unit
    }
}

private enum class TokenActionBusy { NONE, AD, PACK5, PRO, RESTORE }

@Composable
fun TokenSheetDialog(
    tokenState: TokenState,
    promptMessage: String?,
    onDismiss: () -> Unit,
    onContactSupport: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val glass = LocalSektorGlass.current
    val colors = MaterialTheme.colorScheme

    val networkStatus by MonetizationManager.networkStatus.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(TokenActionBusy.NONE) }
    var feedbackText by remember { mutableStateOf<String?>(null) }
    var feedbackIsPositive by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!tokenState.isPro) {
            MonetizationManager.refreshNetworkStatus(context)
        }
    }

    val proBorder = remember(colors.primary, colors.secondary) {
        Brush.linearGradient(listOf(colors.primary, colors.secondary))
    }

    val isBlockedOrOffline = networkStatus == AdNetworkStatus.OFFLINE || networkStatus == AdNetworkStatus.AD_BLOCKED

    SektorAnimatedDialog(
        onDismissRequest = onDismiss,
        canDismiss = busy == TokenActionBusy.NONE
    ) { dismiss ->
        GlassCard(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .heightIn(max = 660.dp),
            elevated = true,
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Box(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Saldo Token",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (tokenState.isPro) glass.statusSuccessBg
                                    else colors.primaryContainer.copy(alpha = 0.70f)
                                )
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        ) {
                            if (tokenState.isPro) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = null,
                                    tint = glass.statusSuccess,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Sektor Pro aktif · Tanpa batas",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = glass.statusSuccess
                                )
                            } else {
                                TokenHexIcon(
                                    tint = colors.onPrimaryContainer,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Tersedia: ${tokenState.balance} token",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onPrimaryContainer
                                )
                            }
                        }
                        if (!tokenState.isPro) {
                            Text(
                                text = "Aksi kritis 2 token · Aksi biasa 1 token",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    IconButton(
                        onClick = dismiss,
                        enabled = busy == TokenActionBusy.NONE,
                        modifier = Modifier
                            .size(32.dp)
                            .align(Alignment.TopEnd)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Tutup",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Peringatan jika dibuka karena saldo kurang
                if (!promptMessage.isNullOrBlank() && !tokenState.isPro) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = glass.statusWarningBg,
                        contentColor = glass.statusWarning
                    ) {
                        Text(
                            text = promptMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = glass.statusWarning,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                // Kartu 1: Rewarded Ad (+1 token gratis)
                if (!tokenState.isPro) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = glass.innerSurface,
                        contentColor = colors.onSurface,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isBlockedOrOffline) colors.error.copy(alpha = 0.45f) else glass.divider
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    TokenHexIcon(
                                        tint = colors.onPrimaryContainer,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Tambah 1 Token Gratis",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Video singkat, maks. 60 detik",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                            }

                            if (busy == TokenActionBusy.AD) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(40.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.2.dp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = "Memuat video...",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = {
                                        feedbackText = null
                                        busy = TokenActionBusy.AD
                                        scope.launch {
                                            when (val res = MonetizationManager.watchRewardedForToken(context, context.findActivity())) {
                                                is RewardResult.Earned -> {
                                                    feedbackIsPositive = true
                                                    feedbackText = "+${res.amount} token berhasil ditambahkan."
                                                }
                                                RewardResult.Dismissed -> {
                                                    feedbackIsPositive = false
                                                    feedbackText = "Video ditutup sebelum selesai."
                                                }
                                                RewardResult.Offline, RewardResult.AdBlocked -> {
                                                    // Status merah ditampilkan langsung di bawah kartu video
                                                }
                                                is RewardResult.Unavailable -> {
                                                    feedbackIsPositive = false
                                                    feedbackText = res.message
                                                }
                                            }
                                            busy = TokenActionBusy.NONE
                                        }
                                    },
                                    enabled = busy == TokenActionBusy.NONE,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(40.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = colors.primaryContainer,
                                        contentColor = colors.onPrimaryContainer
                                    )
                                ) {
                                    Icon(
                                        imageVector = if (isBlockedOrOffline) Icons.Default.Refresh else Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isBlockedOrOffline) "Coba Lagi" else "Putar Video",
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Default.Info,
                                    contentDescription = null,
                                    tint = colors.onSurfaceVariant,
                                    modifier = Modifier
                                        .padding(top = 1.dp)
                                        .size(14.dp)
                                )
                                Text(
                                    text = "Satu jeda iklan berisi 1–3 klip pendek dengan total durasi maksimal 1 menit dan langsung menambah 1 token setelah selesai.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    lineHeight = 14.sp
                                )
                            }

                            // Status offline / pemblokir iklan di bagian bawah kartu video
                            when (networkStatus) {
                                AdNetworkStatus.AD_BLOCKED -> {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 2.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "Pemblokir iklan atau DNS pribadi aktif!",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.error,
                                            textAlign = TextAlign.Center
                                        )
                                        Text(
                                            text = "Matikan sementara agar video hadiah dapat dimuat.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                                AdNetworkStatus.OFFLINE -> {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 2.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "Tidak ada koneksi internet.",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.error,
                                            textAlign = TextAlign.Center
                                        )
                                        Text(
                                            text = "Hubungkan Wi-Fi atau data seluler lalu coba lagi.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                                else -> Unit
                            }
                        }
                    }

                    // Kartu 2: Paket 5 Token (30% lebih murah -> Rp 11.900)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = glass.innerSurface,
                        contentColor = colors.onSurface,
                        border = BorderStroke(1.dp, glass.divider)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.secondaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                TokenStackIcon(
                                    tint = colors.onSecondaryContainer,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Paket 5 Token",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = StoreProduct.TOKEN_PACK_5.fallbackPriceIdr,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = colors.primary
                                    )
                                    StatusPill(
                                        text = "Hemat 30%",
                                        textColor = glass.statusSuccess,
                                        containerColor = glass.statusSuccessBg
                                    )
                                }
                                Text(
                                    text = "Sekali beli · tidak kedaluwarsa",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(
                                onClick = {
                                    feedbackText = null
                                    busy = TokenActionBusy.PACK5
                                    scope.launch {
                                        when (val res = MonetizationManager.buyProduct(context, context.findActivity(), StoreProduct.TOKEN_PACK_5)) {
                                            is PurchaseResult.Success -> {
                                                feedbackIsPositive = true
                                                feedbackText = "5 token berhasil ditambahkan."
                                            }
                                            PurchaseResult.Pending -> {
                                                feedbackIsPositive = false
                                                feedbackText = "Pembayaran sedang diproses Google Play."
                                            }
                                            PurchaseResult.Cancelled -> Unit
                                            is PurchaseResult.Unavailable -> {
                                                feedbackIsPositive = false
                                                feedbackText = res.message
                                            }
                                        }
                                        busy = TokenActionBusy.NONE
                                    }
                                },
                                enabled = busy == TokenActionBusy.NONE,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                if (busy == TokenActionBusy.PACK5) {
                                    CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                                } else {
                                    Text("Beli", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                // Kartu 3: Sektor Pro (30% lebih murah -> Rp 59.500)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = glass.innerSurfaceSelected,
                    contentColor = colors.onSurface,
                    border = BorderStroke(1.5.dp, proBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = null,
                                    tint = colors.onPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Sektor Pro",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    StatusPill(
                                        text = if (tokenState.isPro) "Aktif" else "Terbaik",
                                        textColor = if (tokenState.isPro) glass.statusSuccess else colors.onPrimary,
                                        containerColor = if (tokenState.isPro) glass.statusSuccessBg else colors.secondary
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = StoreProduct.PRO_LIFETIME.fallbackPriceIdr,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = colors.primary
                                    )
                                    Text(
                                        text = "· sekali bayar",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            listOf(
                                "Bebas batas token",
                                "Bebas iklan selamanya",
                                "Terikat akun Google Play"
                            ).forEach { perk ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = null,
                                        tint = colors.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = perk,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurface
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                feedbackText = null
                                busy = TokenActionBusy.PRO
                                scope.launch {
                                    when (val res = MonetizationManager.buyProduct(context, context.findActivity(), StoreProduct.PRO_LIFETIME)) {
                                        is PurchaseResult.Success -> {
                                            feedbackIsPositive = true
                                            feedbackText = "Terima kasih! Sektor Pro sudah aktif."
                                        }
                                        PurchaseResult.Pending -> {
                                            feedbackIsPositive = false
                                            feedbackText = "Pembayaran sedang diproses Google Play."
                                        }
                                        PurchaseResult.Cancelled -> Unit
                                        is PurchaseResult.Unavailable -> {
                                            feedbackIsPositive = false
                                            feedbackText = res.message
                                        }
                                    }
                                    busy = TokenActionBusy.NONE
                                }
                            },
                            enabled = !tokenState.isPro && busy == TokenActionBusy.NONE,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (busy == TokenActionBusy.PRO) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.onPrimary
                                )
                            } else {
                                Text(
                                    text = if (tokenState.isPro) "Sudah Aktif" else "Buka Sektor Pro",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                // Feedback inline setelah klik
                feedbackText?.let { msg ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = if (feedbackIsPositive) glass.statusSuccessBg else colors.surfaceVariant.copy(alpha = 0.7f)
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (feedbackIsPositive) glass.statusSuccess else colors.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }

                // Catatan penyimpanan & pratinjau
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!tokenState.isEnforced) {
                        Text(
                            text = "Mode pratinjau: pemotongan token belum aktif sebelum rilis Google Play.",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Text(
                        text = "Token disimpan lokal di perangkat ini dan akan hilang jika aplikasi dihapus atau datanya dibersihkan. Akses Sektor Pro terikat ke akun Google Play dan dapat dipulihkan kapan saja.",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        lineHeight = 14.sp
                    )
                }

                // Baris bawah: Pulihkan Pro & Bantuan
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            feedbackText = null
                            busy = TokenActionBusy.RESTORE
                            scope.launch {
                                when (val res = MonetizationManager.restorePro(context)) {
                                    RestoreResult.RestoredPro -> {
                                        feedbackIsPositive = true
                                        feedbackText = "Sektor Pro berhasil dipulihkan."
                                    }
                                    RestoreResult.NothingToRestore -> {
                                        feedbackIsPositive = false
                                        feedbackText = "Tidak ada pembelian Pro pada akun ini."
                                    }
                                    is RestoreResult.Unavailable -> {
                                        feedbackIsPositive = false
                                        feedbackText = res.message
                                    }
                                }
                                busy = TokenActionBusy.NONE
                            }
                        },
                        enabled = busy == TokenActionBusy.NONE,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("Pulihkan Pro", style = MaterialTheme.typography.labelMedium)
                    }
                    Text("·", color = colors.onSurfaceVariant)
                    TextButton(
                        onClick = onContactSupport,
                        enabled = busy == TokenActionBusy.NONE,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("Butuh bantuan?", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
