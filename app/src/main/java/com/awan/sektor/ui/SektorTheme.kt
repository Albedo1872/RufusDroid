package com.awan.sektor.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class ThemeMode(val label: String) {
    SYSTEM("Sistem"),
    LIGHT("Terang"),
    DARK("Gelap")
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
@Composable
fun SektorBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val glass = LocalSektorGlass.current
    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(glass.backdropTop, glass.backdropMid, glass.backdropBottom)
                )
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(glass.orbPrimary, Color.Transparent),
                    center = Offset(size.width * 0.14f, size.height * 0.08f),
                    radius = size.maxDimension * 0.48f
                ),
                center = Offset(size.width * 0.14f, size.height * 0.08f),
                radius = size.maxDimension * 0.48f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(glass.orbSecondary, Color.Transparent),
                    center = Offset(size.width * 0.90f, size.height * 0.34f),
                    radius = size.maxDimension * 0.42f
                ),
                center = Offset(size.width * 0.90f, size.height * 0.34f),
                radius = size.maxDimension * 0.42f
            )
        }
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
    val fillBrush = when {
        elevated -> Brush.verticalGradient(listOf(glass.cardElevatedTop, glass.cardElevatedBottom))
        subtle -> Brush.verticalGradient(listOf(glass.cardSubtleTop, glass.cardSubtleBottom))
        else -> Brush.verticalGradient(listOf(glass.cardFillTop, glass.cardFillBottom))
    }
    val borderBrush = borderBrushOverride ?: Brush.verticalGradient(
        listOf(glass.cardBorderTop, glass.cardBorderBottom)
    )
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
    modifier: Modifier = Modifier
) {
    val glass = LocalSektorGlass.current
    val trackShape = RoundedCornerShape(16.dp)
    val pillShape = RoundedCornerShape(12.dp)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(trackShape)
            .background(glass.tabTrackFill)
            .border(1.dp, glass.tabTrackBorder, trackShape)
            .padding(4.dp)
    ) {
        val count = maxOf(1, titles.size)
        val itemWidth = maxWidth / count
        val indicatorOffset by animateDpAsState(
            targetValue = itemWidth * selectedIndex.coerceIn(0, count - 1),
            animationSpec = spring(
                dampingRatio = 0.78f,
                stiffness = Spring.StiffnessMedium
            ),
            label = "tabPillOffset"
        )

        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(itemWidth)
                .fillMaxHeight()
                .clip(pillShape)
                .background(Brush.verticalGradient(listOf(glass.tabIndicatorTop, glass.tabIndicatorBottom)))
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
                        ) { onSelect(index) },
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
