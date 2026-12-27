package com.awan.sektor.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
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

enum class UiLayoutMode(val label: String, val subtitle: String) {
    STUDIO("Studio", "Workbench terpadu dengan tab geser"),
    GRID("Grid Launcher", "Kartu tugas terpisah & fokus per fitur")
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
    onSurfaceVariant = Color(0xFF9FB0C7),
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
            shapes = SektorShapes,
            content = content
        )
    }
}

/**
 * Ambient layered gradient backdrop so translucent glass cards show depth cleanly
 * on all Android versions (API 26+) without expensive per-frame blur overhead.
 */
object SektorMotion {
    val tabSpring = spring<Float>(
        dampingRatio = 0.86f,
        stiffness = 420f
    )
    val pillSpring = spring<Float>(
        dampingRatio = 0.80f,
        stiffness = 480f
    )
    val expandSpec: EnterTransition =
        expandVertically(animationSpec = tween(220, easing = FastOutSlowInEasing)) +
            fadeIn(animationSpec = tween(180, easing = FastOutSlowInEasing))
    val shrinkSpec: ExitTransition =
        shrinkVertically(animationSpec = tween(180, easing = FastOutSlowInEasing)) +
            fadeOut(animationSpec = tween(140, easing = FastOutSlowInEasing))

    fun subTabTransition(forward: Boolean): ContentTransform {
        val dir = if (forward) 1 else -1
        val enter = slideInHorizontally(tween(210, easing = FastOutSlowInEasing)) { dir * it / 14 } +
            fadeIn(tween(190, easing = FastOutSlowInEasing))
        val exit = slideOutHorizontally(tween(160, easing = FastOutSlowInEasing)) { -dir * it / 14 } +
            fadeOut(tween(130, easing = FastOutSlowInEasing))
        return enter.togetherWith(exit).using(SizeTransform(clip = false))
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
        modifier = modifier.animateContentSize(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        ),
        shape = shape,
        color = Color.Transparent,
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
        val animatedPos by animateFloatAsState(
            targetValue = selectedIndex.coerceIn(0, count - 1).toFloat(),
            animationSpec = SektorMotion.pillSpring,
            label = "tabPillPos"
        )
        val activePos = (indicatorPosition ?: animatedPos).coerceIn(0f, (count - 1).toFloat())

        Box(
            modifier = Modifier
                .graphicsLayer { translationX = activePos * size.width }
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
        val radius = size.minDimension * 0.28f
        val strokeW = size.minDimension * 0.085f
        when (mode) {
            ThemeMode.LIGHT -> {
                drawCircle(color = tint, radius = radius * 0.85f, style = Stroke(width = strokeW))
                val inner = radius * 1.28f
                val outer = radius * 1.62f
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
                drawArc(
                    color = tint,
                    startAngle = 35f,
                    sweepAngle = 250f,
                    useCenter = false,
                    topLeft = Offset(cx - radius * 1.15f, cy - radius * 1.15f),
                    size = Size(radius * 2.3f, radius * 2.3f),
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
                drawArc(
                    color = tint,
                    startAngle = 90f,
                    sweepAngle = 155f,
                    useCenter = false,
                    topLeft = Offset(cx - radius * 0.45f, cy - radius * 1.1f),
                    size = Size(radius * 1.9f, radius * 1.9f),
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
            }
            ThemeMode.SYSTEM -> {
                val r = radius * 1.15f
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


enum class SektorTaskThumbnail(val label: String) {
    ISO_DD("Flash ISO / DD"),
    WINDOWS_ISO("Windows UEFI:NTFS"),
    VENTOY("Ventoy Multiboot"),
    FORMAT("Format Drive"),
    FILE_MANAGER("File Manager"),
    DOWNLOAD_USB("Unduh ISO ke USB")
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
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(78.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
            .drawWithCache {
                val bg = Brush.linearGradient(
                    colors = listOf(surfaceTop, surfaceBottom),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height)
                )
                val glow = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.26f), Color.Transparent),
                    center = Offset(size.width * 0.82f, size.height * 0.25f),
                    radius = size.maxDimension * 0.65f
                )
                onDrawBehind {
                    drawRect(brush = bg)
                    drawRect(brush = glow)

                    val w = size.width
                    val h = size.height
                    when (task) {
                        SektorTaskThumbnail.ISO_DD -> {
                            drawRoundRect(
                                color = accent.copy(alpha = 0.16f),
                                topLeft = Offset(w * 0.12f, h * 0.24f),
                                size = Size(w * 0.48f, h * 0.52f),
                                cornerRadius = CornerRadius(10f, 10f)
                            )
                            drawCircle(
                                color = accent,
                                radius = h * 0.15f,
                                center = Offset(w * 0.28f, h * 0.50f),
                                style = Stroke(width = 3f)
                            )
                            val bolt = Path().apply {
                                moveTo(w * 0.74f, h * 0.22f)
                                lineTo(w * 0.62f, h * 0.54f)
                                lineTo(w * 0.73f, h * 0.54f)
                                lineTo(w * 0.67f, h * 0.78f)
                                lineTo(w * 0.84f, h * 0.45f)
                                lineTo(w * 0.73f, h * 0.45f)
                                close()
                            }
                            drawPath(bolt, color = accent)
                        }
                        SektorTaskThumbnail.WINDOWS_ISO -> {
                            val gap = 5f
                            val left = w * 0.16f
                            val top = h * 0.22f
                            val totalW = w * 0.68f
                            val totalH = h * 0.56f
                            val cw = (totalW - gap) * 0.46f
                            val ch = (totalH - gap) * 0.5f
                            drawRoundRect(accent, Offset(left, top), Size(cw, ch), CornerRadius(4f, 4f))
                            drawRoundRect(accent.copy(alpha = 0.82f), Offset(left + cw + gap, top), Size(totalW - cw - gap, ch), CornerRadius(4f, 4f))
                            drawRoundRect(accent.copy(alpha = 0.82f), Offset(left, top + ch + gap), Size(cw, ch), CornerRadius(4f, 4f))
                            drawRoundRect(accent.copy(alpha = 0.62f), Offset(left + cw + gap, top + ch + gap), Size(totalW - cw - gap, ch), CornerRadius(4f, 4f))
                        }
                        SektorTaskThumbnail.VENTOY -> {
                            for (i in 0..2) {
                                val y = h * (0.20f + i * 0.22f)
                                val alpha = if (i == 0) 0.95f else if (i == 1) 0.55f else 0.30f
                                drawRoundRect(
                                    color = accent.copy(alpha = alpha),
                                    topLeft = Offset(w * 0.16f, y),
                                    size = Size(w * (0.68f - i * 0.08f), h * 0.15f),
                                    cornerRadius = CornerRadius(6f, 6f)
                                )
                            }
                        }
                        SektorTaskThumbnail.FORMAT -> {
                            val cols = 4
                            val rows = 2
                            val padX = w * 0.16f
                            val padY = h * 0.24f
                            val cellW = (w - padX * 2) / cols
                            val cellH = (h - padY * 2) / rows
                            for (r in 0 until rows) {
                                for (c in 0 until cols) {
                                    val a = if ((r + c) % 2 == 0) 0.85f else 0.32f
                                    drawRoundRect(
                                        color = accent.copy(alpha = a),
                                        topLeft = Offset(padX + c * cellW + 3f, padY + r * cellH + 3f),
                                        size = Size((cellW - 6f).coerceAtLeast(4f), (cellH - 6f).coerceAtLeast(4f)),
                                        cornerRadius = CornerRadius(5f, 5f)
                                    )
                                }
                            }
                        }
                        SektorTaskThumbnail.FILE_MANAGER -> {
                            val tab = Path().apply {
                                moveTo(w * 0.18f, h * 0.26f)
                                lineTo(w * 0.42f, h * 0.26f)
                                lineTo(w * 0.49f, h * 0.35f)
                                lineTo(w * 0.82f, h * 0.35f)
                                lineTo(w * 0.82f, h * 0.76f)
                                lineTo(w * 0.18f, h * 0.76f)
                                close()
                            }
                            drawPath(tab, color = accent.copy(alpha = 0.24f))
                            drawPath(tab, color = accent, style = Stroke(width = 2.6f))
                        }
                        SektorTaskThumbnail.DOWNLOAD_USB -> {
                            drawCircle(
                                color = accent.copy(alpha = 0.22f),
                                radius = h * 0.24f,
                                center = Offset(w * 0.38f, h * 0.50f)
                            )
                            drawLine(
                                color = accent,
                                start = Offset(w * 0.38f, h * 0.24f),
                                end = Offset(w * 0.38f, h * 0.68f),
                                strokeWidth = 4f,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = accent,
                                start = Offset(w * 0.26f, h * 0.54f),
                                end = Offset(w * 0.38f, h * 0.68f),
                                strokeWidth = 4f,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = accent,
                                start = Offset(w * 0.50f, h * 0.54f),
                                end = Offset(w * 0.38f, h * 0.68f),
                                strokeWidth = 4f,
                                cap = StrokeCap.Round
                            )
                            drawRoundRect(
                                color = accent,
                                topLeft = Offset(w * 0.64f, h * 0.32f),
                                size = Size(w * 0.20f, h * 0.38f),
                                cornerRadius = CornerRadius(6f, 6f)
                            )
                        }
                    }
                }
            }
    )
}
