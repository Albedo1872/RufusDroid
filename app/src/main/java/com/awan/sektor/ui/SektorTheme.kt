package com.awan.sektor.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class ThemeMode(val label: String) {
    SYSTEM("Sistem"),
    LIGHT("Terang"),
    DARK("Gelap")
}

enum class UiLayoutMode(val label: String) {
    STUDIO("Default"),
    GRID("Grid")
}

@Immutable
data class SektorGlassPalette(
    val backdropTop: Color,
    val backdropMid: Color,
    val backdropBottom: Color,
    val orbPrimary: Color,
    val orbSecondary: Color,
    val cardFillTop: Color,
    val cardFillBottom: Color,
    val cardElevatedTop: Color,
    val cardElevatedBottom: Color,
    val cardSubtleTop: Color,
    val cardSubtleBottom: Color,
    val cardBorderTop: Color,
    val cardBorderBottom: Color,
    val innerSurface: Color,
    val innerSurfaceSelected: Color,
    val tabTrackFill: Color,
    val tabTrackBorder: Color,
    val tabIndicatorTop: Color,
    val tabIndicatorBottom: Color,
    val tabIndicatorBorder: Color,
    val logBg: Color,
    val logError: Color,
    val logWarn: Color,
    val logSuccess: Color,
    val logHeader: Color,
    val logText: Color,
    val statusSuccess: Color,
    val statusSuccessBg: Color,
    val statusWarning: Color,
    val statusWarningBg: Color,
    val divider: Color
)

private val M3LightColorScheme = lightColorScheme(
    primary = Color(0xFF0B57D0),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3E3FD),
    onPrimaryContainer = Color(0xFF041E49),
    secondary = Color(0xFF00639B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC2E7FF),
    onSecondaryContainer = Color(0xFF001D35),
    tertiary = Color(0xFF146C2E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC4EED0),
    onTertiaryContainer = Color(0xFF072711),
    background = Color(0xFFF8F9FA),
    onBackground = Color(0xFF1F1F1F),
    surface = Color(0xFFF8F9FA),
    onSurface = Color(0xFF1F1F1F),
    surfaceVariant = Color(0xFFE1E3E1),
    onSurfaceVariant = Color(0xFF444746),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F4F9),
    surfaceContainer = Color(0xFFE9EEF6),
    surfaceContainerHigh = Color(0xFFE1E8F2),
    surfaceContainerHighest = Color(0xFFD8E2EF),
    outline = Color(0xFF747775),
    outlineVariant = Color(0xFFC4C7C5),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B)
)

private val M3DarkColorScheme = darkColorScheme(
    primary = Color(0xFFA8C7FA),
    onPrimary = Color(0xFF062E6F),
    primaryContainer = Color(0xFF0842A0),
    onPrimaryContainer = Color(0xFFD3E3FD),
    secondary = Color(0xFF7FCFFF),
    onSecondary = Color(0xFF003355),
    secondaryContainer = Color(0xFF004A77),
    onSecondaryContainer = Color(0xFFC2E7FF),
    tertiary = Color(0xFF6DD58C),
    onTertiary = Color(0xFF0A3818),
    tertiaryContainer = Color(0xFF0F5223),
    onTertiaryContainer = Color(0xFFC4EED0),
    background = Color(0xFF131314),
    onBackground = Color(0xFFE3E3E3),
    surface = Color(0xFF131314),
    onSurface = Color(0xFFE3E3E3),
    surfaceVariant = Color(0xFF444746),
    onSurfaceVariant = Color(0xFFC4C7C5),
    surfaceContainerLowest = Color(0xFF0E0E0E),
    surfaceContainerLow = Color(0xFF1B1B1D),
    surfaceContainer = Color(0xFF1E1F20),
    surfaceContainerHigh = Color(0xFF282A2C),
    surfaceContainerHighest = Color(0xFF333537),
    outline = Color(0xFF8E918F),
    outlineVariant = Color(0xFF444746),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC)
)

private fun materialGlassPalette(colors: ColorScheme, darkTheme: Boolean): SektorGlassPalette {
    val success = if (darkTheme) Color(0xFF6DD58C) else Color(0xFF146C2E)
    val successBg = if (darkTheme) Color(0xFF0F5223).copy(alpha = 0.55f) else Color(0xFFC4EED0)
    val warning = if (darkTheme) Color(0xFFFDD663) else Color(0xFFB06000)
    val warningBg = if (darkTheme) Color(0xFF4F3400).copy(alpha = 0.65f) else Color(0xFFFEEFC3)
    return SektorGlassPalette(
        backdropTop = colors.surface,
        backdropMid = colors.surface,
        backdropBottom = colors.surface,
        orbPrimary = Color.Transparent,
        orbSecondary = Color.Transparent,
        cardFillTop = colors.surfaceContainerLow,
        cardFillBottom = colors.surfaceContainerLow,
        cardElevatedTop = colors.surfaceContainerHigh,
        cardElevatedBottom = colors.surfaceContainerHigh,
        cardSubtleTop = colors.surfaceContainer,
        cardSubtleBottom = colors.surfaceContainer,
        cardBorderTop = colors.outlineVariant,
        cardBorderBottom = colors.outlineVariant,
        innerSurface = colors.surfaceContainerHighest,
        innerSurfaceSelected = colors.secondaryContainer,
        tabTrackFill = colors.surfaceContainerHigh,
        tabTrackBorder = Color.Transparent,
        tabIndicatorTop = colors.secondaryContainer,
        tabIndicatorBottom = colors.secondaryContainer,
        tabIndicatorBorder = Color.Transparent,
        logBg = colors.surfaceContainerLowest,
        logError = colors.error,
        logWarn = warning,
        logSuccess = success,
        logHeader = colors.primary,
        logText = colors.onSurface,
        statusSuccess = success,
        statusSuccessBg = successBg,
        statusWarning = warning,
        statusWarningBg = warningBg,
        divider = colors.outlineVariant
    )
}

private val SektorShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

val LocalSektorGlass = staticCompositionLocalOf { materialGlassPalette(M3LightColorScheme, false) }

@Composable
fun SektorTheme(
    darkTheme: Boolean,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> M3DarkColorScheme
        else -> M3LightColorScheme
    }
    val glass = remember(colors, darkTheme) { materialGlassPalette(colors, darkTheme) }
    CompositionLocalProvider(LocalSektorGlass provides glass) {
        MaterialTheme(
            colorScheme = colors,
            shapes = SektorShapes
        ) {
            CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
                content()
            }
        }
    }
}

object SektorMotion {
    val tabSpec = tween<Float>(durationMillis = 180, easing = FastOutSlowInEasing)
    val tabSpring = tabSpec
    val pillSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )
    val expandSpec: EnterTransition =
        expandVertically(animationSpec = tween(150, easing = FastOutSlowInEasing)) +
            fadeIn(animationSpec = tween(120, easing = FastOutSlowInEasing))
    val shrinkSpec: ExitTransition =
        shrinkVertically(animationSpec = tween(120, easing = FastOutSlowInEasing)) +
            fadeOut(animationSpec = tween(110, easing = FastOutSlowInEasing))

    fun subTabTransition(forward: Boolean): ContentTransform {
        val dir = if (forward) 1 else -1
        val enter = slideInHorizontally(tween(180, easing = FastOutSlowInEasing)) { dir * it / 16 } +
            fadeIn(tween(150, easing = FastOutSlowInEasing))
        val exit = slideOutHorizontally(tween(140, easing = FastOutSlowInEasing)) { -dir * it / 16 } +
            fadeOut(tween(110, easing = FastOutSlowInEasing))
        return enter.togetherWith(exit)
    }
}

@Composable
fun SektorAnimatedDialog(
    onDismissRequest: () -> Unit,
    canDismiss: Boolean = true,
    fullScreen: Boolean = false,
    dismissOnClickOutside: Boolean = !fullScreen,
    content: @Composable (dismiss: () -> Unit) -> Unit
) {
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(false) }
    var dismissing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { visible = true }

    val triggerDismiss: () -> Unit = {
        if (canDismiss && !dismissing) {
            dismissing = true
            visible = false
            scope.launch {
                delay(160)
                onDismissRequest()
            }
        }
    }

    Dialog(
        onDismissRequest = triggerDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            dismissOnBackPress = canDismiss
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (dismissOnClickOutside) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = triggerDismiss
                        )
                    } else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            val enter = if (fullScreen) {
                slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 12 } +
                    fadeIn(tween(190, easing = FastOutSlowInEasing))
            } else {
                scaleIn(initialScale = 0.94f, animationSpec = tween(210, easing = FastOutSlowInEasing)) +
                    fadeIn(tween(170, easing = FastOutSlowInEasing))
            }
            val exit = if (fullScreen) {
                slideOutVertically(tween(160, easing = FastOutSlowInEasing)) { it / 14 } +
                    fadeOut(tween(140, easing = FastOutSlowInEasing))
            } else {
                scaleOut(targetScale = 0.95f, animationSpec = tween(150, easing = FastOutSlowInEasing)) +
                    fadeOut(tween(130, easing = FastOutSlowInEasing))
            }
            AnimatedVisibility(visible = visible, enter = enter, exit = exit) {
                Box(
                    modifier = if (dismissOnClickOutside) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                    } else Modifier,
                    contentAlignment = Alignment.Center
                ) {
                    content(triggerDismiss)
                }
            }
        }
    }
}

@Composable
fun SektorBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
        content = content
    )
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    subtle: Boolean = false,
    shape: Shape = RoundedCornerShape(20.dp),
    borderBrushOverride: Brush? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val containerColor = when {
        elevated -> colors.surfaceContainerHigh
        subtle -> colors.surfaceContainer
        else -> colors.surfaceContainerLow
    }
    Surface(
        modifier = modifier,
        shape = shape,
        color = containerColor,
        contentColor = colors.onSurface,
        border = borderBrushOverride?.let { BorderStroke(1.dp, it) }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}

@Composable
fun GlassSegmentedTabs(
    titles: List<String>,
    selectedIndex: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    indicatorPosition: Float? = null,
    indicatorPositionProvider: (() -> Float)? = null,
    height: Dp = 44.dp
) {
    val colors = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val trackShape = remember { RoundedCornerShape(22.dp) }
    val pillShape = remember { RoundedCornerShape(18.dp) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(trackShape)
            .background(colors.surfaceContainerHigh)
            .padding(4.dp)
    ) {
        val count = maxOf(1, titles.size)
        val itemWidth = maxWidth / count
        val animatedPosState = animateFloatAsState(
            targetValue = selectedIndex.coerceIn(0, count - 1).toFloat(),
            animationSpec = SektorMotion.pillSpring,
            label = "tabPillPos"
        )

        Box(
            modifier = Modifier
                .graphicsLayer {
                    val raw = indicatorPositionProvider?.invoke() ?: indicatorPosition ?: animatedPosState.value
                    translationX = raw.coerceIn(0f, (count - 1).toFloat()) * size.width
                }
                .width(itemWidth)
                .fillMaxHeight()
                .clip(pillShape)
                .background(colors.secondaryContainer)
        )

        Row(modifier = Modifier.fillMaxSize()) {
            titles.forEachIndexed { index, title ->
                val selected = index == selectedIndex
                val textColor by animateColorAsState(
                    targetValue = when {
                        !enabled && !selected -> colors.onSurfaceVariant.copy(alpha = 0.45f)
                        selected -> colors.onSecondaryContainer
                        else -> colors.onSurfaceVariant
                    },
                    animationSpec = tween(130),
                    label = "tabTextColor"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            enabled = enabled,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (index != selectedIndex) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onSelect(index)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = title,
                        color = textColor,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun PolishedProgressBar(
    progress: Float?,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
    color: Color = MaterialTheme.colorScheme.primary
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val barMod = modifier
        .fillMaxWidth()
        .height(height)
        .clip(RoundedCornerShape(height / 2))

    if (progress == null) {
        LinearProgressIndicator(
            modifier = barMod,
            color = color,
            trackColor = trackColor,
            strokeCap = StrokeCap.Round
        )
    } else {
        val animated by animateFloatAsState(
            targetValue = progress.coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 140),
            label = "progressBar"
        )
        LinearProgressIndicator(
            progress = { animated },
            modifier = barMod,
            color = color,
            trackColor = trackColor,
            strokeCap = StrokeCap.Round
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    textColor: Color,
    containerColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = containerColor,
        contentColor = textColor
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun SektorBrandLogo(modifier: Modifier = Modifier) {
    val container = MaterialTheme.colorScheme.primaryContainer
    val fg = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val r = w * 0.28f
            val bolt = Path().apply {
                moveTo(w * 0.53f, h * 0.44f)
                lineTo(w * 0.41f, h * 0.59f)
                lineTo(w * 0.50f, h * 0.59f)
                lineTo(w * 0.47f, h * 0.72f)
                lineTo(w * 0.59f, h * 0.56f)
                lineTo(w * 0.50f, h * 0.56f)
                close()
            }
            onDrawBehind {
                drawRoundRect(color = container, cornerRadius = CornerRadius(r, r))
                drawRoundRect(
                    color = fg.copy(alpha = 0.85f),
                    topLeft = Offset(w * 0.36f, h * 0.20f),
                    size = Size(w * 0.28f, h * 0.18f),
                    cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
                )
                drawRect(container, Offset(w * 0.42f, h * 0.26f), Size(w * 0.055f, h * 0.06f))
                drawRect(container, Offset(w * 0.525f, h * 0.26f), Size(w * 0.055f, h * 0.06f))
                drawRoundRect(
                    color = fg,
                    topLeft = Offset(w * 0.27f, h * 0.36f),
                    size = Size(w * 0.46f, h * 0.44f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f)
                )
                drawPath(bolt, color = container)
            }
        }
    )
}

@Composable
fun ThemeModeIcon(
    mode: ThemeMode,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val strokeW = size.minDimension * 0.085f
        when (mode) {
            ThemeMode.LIGHT -> {
                drawCircle(color = tint, radius = size.minDimension * 0.20f, style = Stroke(width = strokeW))
                val inner = size.minDimension * 0.32f
                val outer = size.minDimension * 0.43f
                for (i in 0 until 8) {
                    val angle = i * (PI / 4.0)
                    val sx = cx + (cos(angle) * inner).toFloat()
                    val sy = cy + (sin(angle) * inner).toFloat()
                    val ex = cx + (cos(angle) * outer).toFloat()
                    val ey = cy + (sin(angle) * outer).toFloat()
                    drawLine(tint, Offset(sx, sy), Offset(ex, ey), strokeWidth = strokeW, cap = StrokeCap.Round)
                }
            }
            ThemeMode.DARK -> {
                val r = size.minDimension * 0.39f
                drawArc(
                    color = tint,
                    startAngle = 35f,
                    sweepAngle = 250f,
                    useCenter = false,
                    topLeft = Offset(cx - r, cy - r),
                    size = Size(r * 2f, r * 2f),
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
                drawArc(
                    color = tint,
                    startAngle = 90f,
                    sweepAngle = 155f,
                    useCenter = false,
                    topLeft = Offset(cx - r * 0.39f, cy - r * 0.96f),
                    size = Size(r * 1.65f, r * 1.65f),
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
            }
            ThemeMode.SYSTEM -> {
                val r = size.minDimension * 0.42f
                drawCircle(color = tint, radius = r, style = Stroke(width = strokeW))
                drawArc(
                    color = tint,
                    startAngle = -90f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = Offset(cx - r, cy - r),
                    size = Size(r * 2f, r * 2f)
                )
            }
        }
    }
}

@Composable
fun HelpCircleIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension * 0.42f
        val sw = size.minDimension * 0.085f

        drawCircle(
            color = tint,
            radius = r,
            style = Stroke(width = sw)
        )

        val qPath = Path().apply {
            moveTo(cx - r * 0.24f, cy - r * 0.20f)
            cubicTo(
                cx - r * 0.24f, cy - r * 0.50f,
                cx + r * 0.27f, cy - r * 0.50f,
                cx + r * 0.27f, cy - r * 0.19f
            )
            cubicTo(
                cx + r * 0.27f, cy - r * 0.01f,
                cx, cy + r * 0.02f,
                cx, cy + r * 0.16f
            )
        }
        drawPath(
            path = qPath,
            color = tint,
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )

        drawCircle(
            color = tint,
            radius = sw * 0.65f,
            center = Offset(cx, cy + r * 0.39f)
        )
    }
}

enum class SektorTaskThumbnail(val label: String) {
    ISO_DD("Pasang ISO"),
    WINDOWS_ISO("Pasang Windows"),
    VENTOY("Ventoy"),
    FORMAT("Format USB"),
    FILE_MANAGER("Kelola File"),
    DOWNLOAD_USB("Unduh ISO")
}

@Composable
fun SektorTaskThumbnailCard(
    task: SektorTaskThumbnail,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val tileBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val cardShape = remember { RoundedCornerShape(14.dp) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp)
            .clip(cardShape)
            .background(tileBg)
            .drawWithCache {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val s = minOf(size.width, size.height)
                val badgeSize = s * 0.72f
                val badgeTopLeft = Offset(cx - badgeSize / 2f, cy - badgeSize / 2f)
                val badgeRadius = CornerRadius(badgeSize * 0.30f, badgeSize * 0.30f)
                val sw = (s * 0.055f).coerceAtLeast(2f)

                val boltPath = Path().apply {
                    moveTo(cx + s * 0.16f, cy + s * 0.01f)
                    lineTo(cx + s * 0.09f, cy + s * 0.15f)
                    lineTo(cx + s * 0.15f, cy + s * 0.15f)
                    lineTo(cx + s * 0.12f, cy + s * 0.27f)
                    lineTo(cx + s * 0.23f, cy + s * 0.11f)
                    lineTo(cx + s * 0.17f, cy + s * 0.11f)
                    close()
                }
                val folderPath = Path().apply {
                    val fw = s * 0.44f
                    val fh = s * 0.34f
                    val l = cx - fw / 2f
                    val t = cy - fh / 2f
                    moveTo(l, t + fh * 0.12f)
                    lineTo(l + fw * 0.38f, t + fh * 0.12f)
                    lineTo(l + fw * 0.48f, t + fh * 0.28f)
                    lineTo(l + fw, t + fh * 0.28f)
                    lineTo(l + fw, t + fh)
                    lineTo(l, t + fh)
                    close()
                }

                onDrawBehind {
                    drawRoundRect(
                        color = accent.copy(alpha = 0.14f),
                        topLeft = badgeTopLeft,
                        size = Size(badgeSize, badgeSize),
                        cornerRadius = badgeRadius
                    )

                    when (task) {
                        SektorTaskThumbnail.ISO_DD -> {
                            val r = s * 0.20f
                            val dcx = cx - s * 0.03f
                            val dcy = cy - s * 0.02f
                            drawCircle(accent, radius = r, center = Offset(dcx, dcy), style = Stroke(width = sw))
                            drawCircle(accent, radius = r * 0.28f, center = Offset(dcx, dcy))
                            drawPath(boltPath, color = accent)
                        }
                        SektorTaskThumbnail.WINDOWS_ISO -> {
                            val gap = s * 0.045f
                            val cell = s * 0.17f
                            val startX = cx - cell - gap / 2f
                            val startY = cy - cell - gap / 2f
                            val cr = CornerRadius(s * 0.035f, s * 0.035f)
                            drawRoundRect(accent, Offset(startX, startY), Size(cell, cell), cr)
                            drawRoundRect(accent.copy(alpha = 0.85f), Offset(startX + cell + gap, startY), Size(cell, cell), cr)
                            drawRoundRect(accent.copy(alpha = 0.85f), Offset(startX, startY + cell + gap), Size(cell, cell), cr)
                            drawRoundRect(accent.copy(alpha = 0.68f), Offset(startX + cell + gap, startY + cell + gap), Size(cell, cell), cr)
                        }
                        SektorTaskThumbnail.VENTOY -> {
                            val barH = s * 0.075f
                            val gap = s * 0.055f
                            val totalH = barH * 3 + gap * 2
                            val startY = cy - totalH / 2f
                            val left = cx - s * 0.22f
                            val widths = floatArrayOf(s * 0.44f, s * 0.36f, s * 0.28f)
                            val alphas = floatArrayOf(0.95f, 0.68f, 0.45f)
                            val cr = CornerRadius(barH * 0.45f, barH * 0.45f)
                            for (i in 0..2) {
                                drawRoundRect(
                                    color = accent.copy(alpha = alphas[i]),
                                    topLeft = Offset(left, startY + i * (barH + gap)),
                                    size = Size(widths[i], barH),
                                    cornerRadius = cr
                                )
                            }
                        }
                        SektorTaskThumbnail.FORMAT -> {
                            val cols = 3
                            val rows = 2
                            val cell = s * 0.115f
                            val gap = s * 0.045f
                            val totalW = cols * cell + (cols - 1) * gap
                            val totalH = rows * cell + (rows - 1) * gap
                            val startX = cx - totalW / 2f
                            val startY = cy - totalH / 2f
                            val cr = CornerRadius(s * 0.03f, s * 0.03f)
                            for (r in 0 until rows) {
                                for (c in 0 until cols) {
                                    val a = if ((r + c) % 2 == 0) 0.92f else 0.42f
                                    drawRoundRect(
                                        color = accent.copy(alpha = a),
                                        topLeft = Offset(startX + c * (cell + gap), startY + r * (cell + gap)),
                                        size = Size(cell, cell),
                                        cornerRadius = cr
                                    )
                                }
                            }
                        }
                        SektorTaskThumbnail.FILE_MANAGER -> {
                            drawPath(folderPath, color = accent.copy(alpha = 0.22f))
                            drawPath(folderPath, color = accent, style = Stroke(width = sw, cap = StrokeCap.Round))
                        }
                        SektorTaskThumbnail.DOWNLOAD_USB -> {
                            val topY = cy - s * 0.19f
                            val tipY = cy + s * 0.08f
                            drawLine(accent, Offset(cx, topY), Offset(cx, tipY), strokeWidth = sw, cap = StrokeCap.Round)
                            drawLine(accent, Offset(cx - s * 0.12f, tipY - s * 0.11f), Offset(cx, tipY), strokeWidth = sw, cap = StrokeCap.Round)
                            drawLine(accent, Offset(cx + s * 0.12f, tipY - s * 0.11f), Offset(cx, tipY), strokeWidth = sw, cap = StrokeCap.Round)
                            val trayY = cy + s * 0.18f
                            drawLine(accent, Offset(cx - s * 0.18f, trayY), Offset(cx + s * 0.18f, trayY), strokeWidth = sw, cap = StrokeCap.Round)
                        }
                    }
                }
            }
    )
}
