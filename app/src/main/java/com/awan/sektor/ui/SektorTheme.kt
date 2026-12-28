package com.awan.sektor.ui

import androidx.compose.material3.LocalContentColor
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
import androidx.compose.foundation.border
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF0A66C2),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E9FF),
    onPrimaryContainer = Color(0xFF002B59),
    secondary = Color(0xFF007A8C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCDEFF4),
    onSecondaryContainer = Color(0xFF00323B),
    tertiary = Color(0xFF3F5BD8),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFDDE3FF),
    onTertiaryContainer = Color(0xFF0B1F6B),
    background = Color(0xFFEFF4FA),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFF6F9FD),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2EBF5),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F7FC),
    surfaceContainer = Color(0xFFEDF3FA),
    surfaceContainerHigh = Color(0xFFE6EEF8),
    surfaceContainerHighest = Color(0xFFDEE8F4),
    outline = Color(0xFF94A3B8),
    outlineVariant = Color(0xFFCBD5E1),
    error = Color(0xFFCC2B3E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDADE),
    onErrorContainer = Color(0xFF5A0010)
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF58A6FF),
    onPrimary = Color(0xFF002B59),
    primaryContainer = Color(0xFF103B6A),
    onPrimaryContainer = Color(0xFFD6E9FF),
    secondary = Color(0xFF47C7D8),
    onSecondary = Color(0xFF00323B),
    secondaryContainer = Color(0xFF0D444E),
    onSecondaryContainer = Color(0xFFCDEFF4),
    tertiary = Color(0xFF8BA2FF),
    onTertiary = Color(0xFF0D206E),
    tertiaryContainer = Color(0xFF233583),
    onTertiaryContainer = Color(0xFFDDE3FF),
    background = Color(0xFF080E18),
    onBackground = Color(0xFFE6EDF6),
    surface = Color(0xFF0D1523),
    onSurface = Color(0xFFE6EDF6),
    surfaceVariant = Color(0xFF162235),
    onSurfaceVariant = Color(0xFFA9B8CE),
    surfaceContainerLowest = Color(0xFF070C15),
    surfaceContainerLow = Color(0xFF0E1726),
    surfaceContainer = Color(0xFF131E30),
    surfaceContainerHigh = Color(0xFF19263C),
    surfaceContainerHighest = Color(0xFF203049),
    outline = Color(0xFF526580),
    outlineVariant = Color(0xFF283850),
    error = Color(0xFFFF6B7A),
    onError = Color(0xFF56000D),
    errorContainer = Color(0xFF6B1420),
    onErrorContainer = Color(0xFFFFDADE)
)

private val LightGlassPalette = SektorGlassPalette(
    backdropTop = Color(0xFFE5EFFA),
    backdropMid = Color(0xFFF1F6FC),
    backdropBottom = Color(0xFFE8EEF7),
    orbPrimary = Color(0x380A66C2),
    orbSecondary = Color(0x3000A3B8),
    cardFillTop = Color(0xD8FFFFFF),
    cardFillBottom = Color(0xB8F5F9FF),
    cardElevatedTop = Color(0xEEFFFFFF),
    cardElevatedBottom = Color(0xD6F0F6FE),
    cardSubtleTop = Color(0xA6EAF2FC),
    cardSubtleBottom = Color(0x8CE3ECF8),
    cardBorderTop = Color(0xF0FFFFFF),
    cardBorderBottom = Color(0x6694A3B8),
    innerSurface = Color(0x8CFFFFFF),
    innerSurfaceSelected = Color(0xD9F0F7FF),
    tabTrackFill = Color(0x88D7E4F3),
    tabTrackBorder = Color(0x99FFFFFF),
    tabIndicatorTop = Color(0xF5FFFFFF),
    tabIndicatorBottom = Color(0xE0F2F7FF),
    tabIndicatorBorder = Color(0xFFFFFFFF),
    logBg = Color(0x99E3ECF7),
    logError = Color(0xFFB41E30),
    logWarn = Color(0xFF9A5B00),
    logSuccess = Color(0xFF0D7A43),
    logHeader = Color(0xFF0A58A8),
    logText = Color(0xFF1E293B),
    statusSuccess = Color(0xFF0D8A4B),
    statusSuccessBg = Color(0x240D8A4B),
    statusWarning = Color(0xFFB46900),
    statusWarningBg = Color(0x24B46900),
    divider = Color(0x4064748B)
)

private val DarkGlassPalette = SektorGlassPalette(
    backdropTop = Color(0xFF070D17),
    backdropMid = Color(0xFF0B1422),
    backdropBottom = Color(0xFF09101C),
    orbPrimary = Color(0x421D6FD1),
    orbSecondary = Color(0x3400A5B5),
    cardFillTop = Color(0xA8162338),
    cardFillBottom = Color(0x8A101A2B),
    cardElevatedTop = Color(0xCC1B2B45),
    cardElevatedBottom = Color(0xB0132035),
    cardSubtleTop = Color(0x78131E30),
    cardSubtleBottom = Color(0x600E1726),
    cardBorderTop = Color(0x38FFFFFF),
    cardBorderBottom = Color(0x12FFFFFF),
    innerSurface = Color(0x5A0D1625),
    innerSurfaceSelected = Color(0x9E142D4F),
    tabTrackFill = Color(0x990D1727),
    tabTrackBorder = Color(0x22FFFFFF),
    tabIndicatorTop = Color(0xE0213554),
    tabIndicatorBottom = Color(0xCC192942),
    tabIndicatorBorder = Color(0x40FFFFFF),
    logBg = Color(0xB3070D17),
    logError = Color(0xFFFF7A88),
    logWarn = Color(0xFFFFC15E),
    logSuccess = Color(0xFF4ADE80),
    logHeader = Color(0xFF6CB4FF),
    logText = Color(0xFFCBD5E1),
    statusSuccess = Color(0xFF4ADE80),
    statusSuccessBg = Color(0x264ADE80),
    statusWarning = Color(0xFFFFC15E),
    statusWarningBg = Color(0x26FFC15E),
    divider = Color(0x2E94A3B8)
)

private val SektorShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

val LocalSektorGlass = staticCompositionLocalOf { LightGlassPalette }

@Composable
fun SektorTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val colors = if (darkTheme) DarkColorScheme else LightColorScheme
    val glass = if (darkTheme) DarkGlassPalette else LightGlassPalette
    CompositionLocalProvider(LocalSektorGlass provides glass) {
        MaterialTheme(
            colorScheme = colors,
            shapes = SektorShapes
        ) {
            CompositionLocalProvider(LocalContentColor provides colors.onBackground) {
                content()
            }
        }
    }
}

/**
 * Ambient layered gradient backdrop so translucent glass cards show depth cleanly
 * on all Android versions (API 26+) without expensive per-frame blur overhead.
 */
object SektorMotion {
    val tabSpec = tween<Float>(durationMillis = 190, easing = FastOutSlowInEasing)
    val tabSpring = tabSpec
    val pillSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )
    val expandSpec: EnterTransition =
        expandVertically(animationSpec = tween(160, easing = FastOutSlowInEasing)) +
            fadeIn(animationSpec = tween(130, easing = FastOutSlowInEasing))
    val shrinkSpec: ExitTransition =
        shrinkVertically(animationSpec = tween(130, easing = FastOutSlowInEasing)) +
            fadeOut(animationSpec = tween(140, easing = FastOutSlowInEasing))

    fun subTabTransition(forward: Boolean): ContentTransform {
        val dir = if (forward) 1 else -1
        val enter = slideInHorizontally(tween(210, easing = FastOutSlowInEasing)) { dir * it / 14 } +
            fadeIn(tween(190, easing = FastOutSlowInEasing))
        val exit = slideOutHorizontally(tween(160, easing = FastOutSlowInEasing)) { -dir * it / 14 } +
            fadeOut(tween(130, easing = FastOutSlowInEasing))
        return enter.togetherWith(exit)
    }
}

/**
 * Dialog wrapper with smooth scale+fade (modal) or slide-up+fade (full-screen)
 * enter/exit transitions without abrupt window popping.
 */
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
    val glass = LocalSektorGlass.current
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val bgBrush = Brush.verticalGradient(
                        colors = listOf(glass.backdropTop, glass.backdropMid, glass.backdropBottom)
                    )
                    val orb1Center = Offset(size.width * 0.14f, size.height * 0.08f)
                    val orb1Radius = size.maxDimension * 0.48f
                    val orb1Brush = Brush.radialGradient(
                        colors = listOf(glass.orbPrimary, Color.Transparent),
                        center = orb1Center,
                        radius = orb1Radius
                    )
                    val orb2Center = Offset(size.width * 0.90f, size.height * 0.34f)
                    val orb2Radius = size.maxDimension * 0.42f
                    val orb2Brush = Brush.radialGradient(
                        colors = listOf(glass.orbSecondary, Color.Transparent),
                        center = orb2Center,
                        radius = orb2Radius
                    )
                    onDrawBehind {
                        drawRect(brush = bgBrush)
                        drawCircle(brush = orb1Brush, center = orb1Center, radius = orb1Radius)
                        drawCircle(brush = orb2Brush, center = orb2Center, radius = orb2Radius)
                    }
                }
        )
        content()
    }
}

/**
 * Translucent frosted-glass card with a luminous specular border and spring content sizing.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    subtle: Boolean = false,
    shape: Shape = RoundedCornerShape(20.dp),
    borderBrushOverride: Brush? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val glass = LocalSektorGlass.current
    val fillBrush = remember(glass, elevated, subtle) {
        when {
            elevated -> Brush.verticalGradient(listOf(glass.cardElevatedTop, glass.cardElevatedBottom))
            subtle -> Brush.verticalGradient(listOf(glass.cardSubtleTop, glass.cardSubtleBottom))
            else -> Brush.verticalGradient(listOf(glass.cardFillTop, glass.cardFillBottom))
        }
    }
    val borderBrush = borderBrushOverride ?: remember(glass) {
        Brush.verticalGradient(listOf(glass.cardBorderTop, glass.cardBorderBottom))
    }
    Surface(
        modifier = modifier,
        shape = shape,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, borderBrush)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(fillBrush),
            content = content
        )
    }
}

/**
 * Floating capsule tab switcher with a spring-driven sliding frosted pill indicator.
 */
@Composable
fun GlassSegmentedTabs(
    titles: List<String>,
    selectedIndex: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    indicatorPosition: Float? = null,
    indicatorPositionProvider: (() -> Float)? = null,
    height: Dp = 46.dp
) {
    val glass = LocalSektorGlass.current
    val haptic = LocalHapticFeedback.current
    val trackShape = remember { RoundedCornerShape(16.dp) }
    val pillShape = remember { RoundedCornerShape(12.dp) }
    val pillBrush = remember(glass) {
        Brush.verticalGradient(listOf(glass.tabIndicatorTop, glass.tabIndicatorBottom))
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(trackShape)
            .background(glass.tabTrackFill)
            .border(1.dp, glass.tabTrackBorder, trackShape)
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
                .background(pillBrush)
                .border(0.9.dp, glass.tabIndicatorBorder, pillShape)
        )

        Row(modifier = Modifier.fillMaxSize()) {
            titles.forEachIndexed { index, title ->
                val selected = index == selectedIndex
                val textColor by animateColorAsState(
                    targetValue = when {
                        !enabled && !selected -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        selected -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = tween(180),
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
    height: Dp = 7.dp,
    color: Color = MaterialTheme.colorScheme.primary
) {
    val trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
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
            animationSpec = tween(durationMillis = 160),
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
        color = containerColor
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

/**
 * Minimalist USB drive brand mark drawn via Canvas (zero external icon dependency).
 */
@Composable
fun SektorBrandLogo(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val r = w * 0.28f
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF0A66C2), Color(0xFF00A3B8)),
                start = Offset(0f, 0f),
                end = Offset(w, h)
            ),
            cornerRadius = CornerRadius(r, r)
        )
        // Subtle specular sheen on top half
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.White.copy(alpha = 0.26f), Color.Transparent),
                startY = 0f,
                endY = h * 0.55f
            ),
            cornerRadius = CornerRadius(r, r)
        )
        // USB metal plug
        drawRoundRect(
            color = Color.White.copy(alpha = 0.88f),
            topLeft = Offset(w * 0.36f, h * 0.20f),
            size = Size(w * 0.28f, h * 0.18f),
            cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
        )
        // Plug pin holes
        drawRect(
            color = Color(0xFF0A66C2),
            topLeft = Offset(w * 0.42f, h * 0.26f),
            size = Size(w * 0.055f, h * 0.06f)
        )
        drawRect(
            color = Color(0xFF008FA8),
            topLeft = Offset(w * 0.525f, h * 0.26f),
            size = Size(w * 0.055f, h * 0.06f)
        )
        // USB body
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.27f, h * 0.36f),
            size = Size(w * 0.46f, h * 0.44f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f)
        )
        // Flash bolt inside USB body
        val bolt = Path().apply {
            moveTo(w * 0.53f, h * 0.44f)
            lineTo(w * 0.41f, h * 0.59f)
            lineTo(w * 0.50f, h * 0.59f)
            lineTo(w * 0.47f, h * 0.72f)
            lineTo(w * 0.59f, h * 0.56f)
            lineTo(w * 0.50f, h * 0.56f)
            close()
        }
        drawPath(bolt, color = Color(0xFF0A66C2))
    }
}

/**
 * Crisp Canvas icon for ThemeMode (System half-moon, Light sun, Dark crescent).
 */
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

/**
 * Crisp Canvas icon for contextual Help ("?" inside a circular outline).
 */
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


@Composable
fun LanguageGlobeIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension * 0.42f
        val sw = (size.minDimension * 0.095f).coerceAtLeast(1.4f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round)
        drawCircle(color = tint, radius = r, center = Offset(cx, cy), style = stroke)
        drawOval(
            color = tint,
            topLeft = Offset(cx - r * 0.46f, cy - r),
            size = Size(r * 0.92f, r * 2f),
            style = stroke
        )
        drawLine(
            color = tint,
            start = Offset(cx - r * 0.94f, cy),
            end = Offset(cx + r * 0.94f, cy),
            strokeWidth = sw,
            cap = StrokeCap.Round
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
    val glass = LocalSektorGlass.current
    val surfaceTop = glass.innerSurfaceSelected
    val surfaceBottom = glass.innerSurface
    val cardShape = remember { RoundedCornerShape(14.dp) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(cardShape)
            .border(1.dp, accent.copy(alpha = 0.24f), cardShape)
            .drawWithCache {
                val bg = Brush.linearGradient(
                    colors = listOf(surfaceTop, surfaceBottom),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height)
                )
                val cx = size.width / 2f
                val cy = size.height / 2f
                val s = minOf(size.width, size.height)
                val glow = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.26f), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = s * 0.95f
                )
                val badgeSize = s * 0.72f
                val badgeTopLeft = Offset(cx - badgeSize / 2f, cy - badgeSize / 2f)
                val badgeRadius = CornerRadius(badgeSize * 0.28f, badgeSize * 0.28f)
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
                    drawRect(brush = bg)
                    drawRect(brush = glow)
                    drawRoundRect(
                        color = accent.copy(alpha = 0.15f),
                        topLeft = badgeTopLeft,
                        size = Size(badgeSize, badgeSize),
                        cornerRadius = badgeRadius
                    )

                    when (task) {
                        SektorTaskThumbnail.ISO_DD -> {
                            val r = s * 0.20f
                            val dcx = cx - s * 0.03f
                            val dcy = cy - s * 0.02f
                            drawCircle(accent.copy(alpha = 0.20f), radius = r, center = Offset(dcx, dcy))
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
                            drawRoundRect(accent.copy(alpha = 0.82f), Offset(startX + cell + gap, startY), Size(cell, cell), cr)
                            drawRoundRect(accent.copy(alpha = 0.82f), Offset(startX, startY + cell + gap), Size(cell, cell), cr)
                            drawRoundRect(accent.copy(alpha = 0.62f), Offset(startX + cell + gap, startY + cell + gap), Size(cell, cell), cr)
                        }
                        SektorTaskThumbnail.VENTOY -> {
                            val barH = s * 0.075f
                            val gap = s * 0.055f
                            val totalH = barH * 3 + gap * 2
                            val startY = cy - totalH / 2f
                            val left = cx - s * 0.22f
                            val widths = floatArrayOf(s * 0.44f, s * 0.36f, s * 0.28f)
                            val alphas = floatArrayOf(0.95f, 0.62f, 0.38f)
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
                                    val a = if ((r + c) % 2 == 0) 0.90f else 0.38f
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
                            drawPath(folderPath, color = accent.copy(alpha = 0.26f))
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
