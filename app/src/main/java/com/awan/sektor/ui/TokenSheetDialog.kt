package com.awan.sektor.ui

import androidx.compose.material3.HorizontalDivider
import com.awan.sektor.R
import androidx.compose.ui.res.stringResource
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
                    contentDescription = stringResource(R.string.cd_add_token),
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
    val isLive = MonetizationManager.isEnabled
    if ((!isLive && !BuildConfig.AD_PREVIEW_PLACEHOLDERS) || networkStatus != AdNetworkStatus.OK) {
        return
    }
    if (isLive) {
        MonetizationManager.BannerSlot(placement = placement, modifier = modifier)
        return
    }

    val glass = LocalSektorGlass.current
    val colors = MaterialTheme.colorScheme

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
                border = BorderStroke(1.dp, glass.divider)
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
                            text = stringResource(R.string.ad_badge_large),
                            textColor = colors.onSurfaceVariant,
                            containerColor = colors.surfaceVariant.copy(alpha = 0.85f),
                            modifier = Modifier.align(Alignment.TopEnd)
                        )
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.ad_preview_large_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurfaceVariant
                            )
                            Text(
                                text = stringResource(R.string.ad_preview_large_sub),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant.copy(alpha = 0.8f),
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
                border = BorderStroke(1.dp, glass.divider)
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
                            text = stringResource(R.string.ad_preview_bottom),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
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
    val productPrices by MonetizationManager.productPrices.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(TokenActionBusy.NONE) }
    var feedbackText by remember { mutableStateOf<String?>(null) }
    var feedbackIsPositive by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        MonetizationManager.refreshProductPrices()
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
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .heightIn(max = 680.dp),
            elevated = true,
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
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
                            text = stringResource(R.string.token_sheet_title),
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
                                    text = stringResource(R.string.token_pro_active_badge),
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
                                    text = stringResource(R.string.token_available_fmt, tokenState.balance),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onPrimaryContainer
                                )
                            }
                        }
                        if (!tokenState.isPro) {
                            Text(
                                text = stringResource(R.string.token_rate_hint),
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
                            contentDescription = stringResource(R.string.common_close),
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
                                        text = stringResource(R.string.token_free_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = stringResource(R.string.token_free_subtitle),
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
                                        text = stringResource(R.string.token_loading_video),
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
                                                    feedbackText = context.getString(R.string.token_earned_fmt, res.amount)
                                                }
                                                RewardResult.Dismissed -> {
                                                    feedbackIsPositive = false
                                                    feedbackText = context.getString(R.string.token_video_dismissed)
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
                                        text = stringResource(if (isBlockedOrOffline) R.string.common_retry else R.string.token_play_video),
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
                                    text = stringResource(R.string.token_ad_break_info),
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
                                            text = stringResource(R.string.token_adblock_title),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.error,
                                            textAlign = TextAlign.Center
                                        )
                                        Text(
                                            text = stringResource(R.string.token_adblock_hint),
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
                                            text = stringResource(R.string.token_offline_title),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.error,
                                            textAlign = TextAlign.Center
                                        )
                                        Text(
                                            text = stringResource(R.string.token_offline_hint),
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
                                    text = stringResource(R.string.token_pack5_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = productPrices[StoreProduct.TOKEN_PACK_5] ?: StoreProduct.TOKEN_PACK_5.fallbackPriceIdr,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = colors.primary
                                    )
                                    StatusPill(
                                        text = stringResource(R.string.token_save_30),
                                        textColor = glass.statusSuccess,
                                        containerColor = glass.statusSuccessBg
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.token_pack5_subtitle),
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
                                                feedbackText = context.getString(R.string.token_pack5_added)
                                            }
                                            PurchaseResult.Pending -> {
                                                feedbackIsPositive = false
                                                feedbackText = context.getString(R.string.token_purchase_pending)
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
                                    Text(stringResource(R.string.common_buy), fontWeight = FontWeight.SemiBold)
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
                                        text = stringResource(if (tokenState.isPro) R.string.common_active else R.string.token_pro_best),
                                        textColor = if (tokenState.isPro) glass.statusSuccess else colors.onPrimary,
                                        containerColor = if (tokenState.isPro) glass.statusSuccessBg else colors.secondary
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = productPrices[StoreProduct.PRO_LIFETIME] ?: StoreProduct.PRO_LIFETIME.fallbackPriceIdr,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = colors.primary
                                    )
                                    Text(
                                        text = stringResource(R.string.token_pro_one_time),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            listOf(
                                stringResource(R.string.token_pro_perk_tokens),
                                stringResource(R.string.token_pro_perk_ads),
                                stringResource(R.string.token_pro_perk_account)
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
                                            feedbackText = context.getString(R.string.token_pro_thanks)
                                        }
                                        PurchaseResult.Pending -> {
                                            feedbackIsPositive = false
                                            feedbackText = context.getString(R.string.token_purchase_pending)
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
                                    text = stringResource(if (tokenState.isPro) R.string.token_pro_already_active else R.string.token_pro_unlock_btn),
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
                            text = stringResource(R.string.token_preview_notice),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Text(
                        text = stringResource(R.string.token_storage_disclaimer),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        lineHeight = 14.sp
                    )
                }

            }
            HorizontalDivider(color = glass.divider)
            // Baris bawah: Pulihkan Pro & Bantuan (pinned di luar scroll)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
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
                                        feedbackText = context.getString(R.string.token_restore_success)
                                    }
                                    RestoreResult.NothingToRestore -> {
                                        feedbackIsPositive = false
                                        feedbackText = context.getString(R.string.token_restore_none)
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
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.token_restore_pro),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text("·", color = colors.onSurfaceVariant)
                    TextButton(
                        onClick = onContactSupport,
                        enabled = busy == TokenActionBusy.NONE,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.support_and_feedback),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
            }
        }
    }
}
