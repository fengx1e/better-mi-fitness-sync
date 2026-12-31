package com.bettermifitness.sync.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bettermifitness.sync.hub.WorkoutHeartTimeline
import com.bettermifitness.sync.ui.icons.AppIcon
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.DrawableResource

/**
 * Apple Health / Google Fit inspired semantic metric palette.
 */
object HealthPalette {
    val StepsCoral = Color(0xFFFF5E3A)
    val StepsGlow = Color(0xFFFF9671)
    val CaloriesAmber = Color(0xFFFF9F0A)
    val DistanceMint = Color(0xFF30D158)
    val SleepIndigo = Color(0xFF5E5CE6)
    val SleepDeep = Color(0xFF4338CA)
    val SleepLight = Color(0xFF60A5FA)
    val SleepRem = Color(0xFF2DD4BF)
    val SleepAwake = Color(0xFFFBBF24)
    val HeartRose = Color(0xFFFF2D55)
    val HeartSoft = Color(0xFFFF6B8A)
    val Spo2Cyan = Color(0xFF0EA5E9)
    val WeightViolet = Color(0xFFA855F7)
    val HubEmerald = Color(0xFF10A37F)
}

/** High-contrast text variants keep categorical colors for rings, curves and badges. */
@Composable
fun Color.metricInk(): Color {
    val dark = isSystemInDarkTheme()
    return when (this) {
        HealthPalette.StepsCoral -> if (dark) Color(0xFFFF997E) else Color(0xFFAB3115)
        HealthPalette.CaloriesAmber -> if (dark) Color(0xFFFFCA75) else Color(0xFF844600)
        HealthPalette.SleepIndigo, HealthPalette.SleepDeep ->
            if (dark) Color(0xFFB4B2FF) else Color(0xFF4742B6)
        HealthPalette.HeartRose, HealthPalette.HeartSoft ->
            if (dark) Color(0xFFFF90A6) else Color(0xFFB31542)
        HealthPalette.DistanceMint, HealthPalette.HubEmerald ->
            if (dark) Color(0xFF62E0BE) else Color(0xFF006951)
        HealthPalette.Spo2Cyan -> if (dark) Color(0xFF7AD8FF) else Color(0xFF006699)
        HealthPalette.WeightViolet -> if (dark) Color(0xFFD2ACFF) else Color(0xFF7729AD)
        else -> this
    }
}

/**
 * Ambient luminous backdrop behind frosted Liquid Glass cards.
 * Renders soft multi-point radial gradients so translucent glass cards show depth & refraction.
 */
@Composable
fun LiquidGlassBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val baseColor = if (dark) Color(0xFF090C12) else Color(0xFFF2F5FA)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseColor),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Apple iOS 26 / Samsung Health restrained upper atmospheric light bloom
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        HealthPalette.StepsCoral.copy(alpha = if (dark) 0.11f else 0.075f),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.10f, h * 0.06f),
                    radius = w * 0.72f,
                ),
                radius = w * 0.72f,
                center = Offset(w * 0.10f, h * 0.06f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        HealthPalette.Spo2Cyan.copy(alpha = if (dark) 0.12f else 0.085f),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.92f, h * 0.14f),
                    radius = w * 0.74f,
                ),
                radius = w * 0.74f,
                center = Offset(w * 0.92f, h * 0.14f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        HealthPalette.SleepIndigo.copy(alpha = if (dark) 0.11f else 0.06f),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.16f, h * 0.56f),
                    radius = w * 0.76f,
                ),
                radius = w * 0.76f,
                center = Offset(w * 0.16f, h * 0.56f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        HealthPalette.HubEmerald.copy(alpha = if (dark) 0.10f else 0.06f),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.86f, h * 0.88f),
                    radius = w * 0.70f,
                ),
                radius = w * 0.70f,
                center = Offset(w * 0.86f, h * 0.88f),
            )
        }
        content()
    }
}

/**
 * Calm frosted content card (Apple iOS 26 principle: crisp high-contrast surface for data,
 * reserving heavier Liquid Glass translucency for navigation & floating controls).
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    accentColor: Color? = null,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 18.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(cornerRadius)
    val fillBrush = if (dark) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF1A2233).copy(alpha = 0.86f),
                Color(0xFF121826).copy(alpha = 0.78f),
            ),
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.92f),
                Color(0xFFFAFCFF).copy(alpha = 0.82f),
            ),
        )
    }
    val rimBrush = if (dark) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.22f),
                Color.White.copy(alpha = 0.08f),
                Color.White.copy(alpha = 0.04f),
            ),
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.98f),
                Color(0xFFE2E8F0).copy(alpha = 0.65f),
                Color(0xFFCBD5E1).copy(alpha = 0.35f),
            ),
        )
    }

    val clickableMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Box(
        modifier = modifier
            .shadow(
                elevation = if (dark) 3.dp else 8.dp,
                shape = shape,
                ambientColor = Color(0xFF0F172A).copy(alpha = if (dark) 0.30f else 0.08f),
                spotColor = Color(0xFF0F172A).copy(alpha = if (dark) 0.34f else 0.10f),
            )
            .clip(shape)
            .background(fillBrush)
            .then(
                if (accentColor != null) {
                    Modifier.background(
                        Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(alpha = if (dark) 0.10f else 0.055f),
                                Color.Transparent,
                            ),
                            radius = 520f,
                        ),
                    )
                } else {
                    Modifier
                },
            )
            .border(width = 1.dp, brush = rimBrush, shape = shape)
            .then(clickableMod)
            .padding(contentPadding),
        content = content,
    )
}

/**
 * Frosted glass capsule pill for date pickers, status chips, and floating action controls.
 */
@Composable
fun LiquidGlassPill(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(999.dp)
    val bgBrush = when {
        selected -> Brush.linearGradient(
            colors = listOf(
                accentColor.copy(alpha = if (dark) 0.36f else 0.18f),
                accentColor.copy(alpha = if (dark) 0.22f else 0.11f),
            ),
        )
        dark -> Brush.verticalGradient(
            colors = listOf(
                Color(0xFF222D40).copy(alpha = 0.78f),
                Color(0xFF172031).copy(alpha = 0.64f),
            ),
        )
        else -> Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.86f),
                Color(0xFFF3F6FB).copy(alpha = 0.68f),
            ),
        )
    }
    val borderBrush = if (selected) {
        Brush.linearGradient(listOf(accentColor.copy(alpha = 0.65f), accentColor.copy(alpha = 0.28f)))
    } else if (dark) {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.06f)))
    } else {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.95f), Color(0xFFCBD5E1).copy(alpha = 0.45f)))
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(bgBrush)
            .border(1.dp, borderBrush, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/**
 * Floating iOS-26-style Liquid Glass bottom dock.
 */
data class GlassDockItem(
    val id: String,
    val label: String,
    val icon: DrawableResource,
)

@Composable
fun LiquidGlassDock(
    items: List<GlassDockItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val dark = isSystemInDarkTheme()
    val density = LocalDensity.current
    val dockShape = RoundedCornerShape(999.dp)
    val lensShape = RoundedCornerShape(999.dp)
    val dockFill = if (dark) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF1E293B).copy(alpha = 0.88f),
                Color(0xFF0F172A).copy(alpha = 0.84f),
            ),
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.90f),
                Color(0xFFF3F6FB).copy(alpha = 0.84f),
            ),
        )
    }
    val dockBorder = if (dark) {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.08f)))
    } else {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.98f), Color(0xFF94A3B8).copy(alpha = 0.28f)))
    }
    val selectedIndex = items.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
    var isDragging by remember { mutableStateOf(false) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp + with(density) { 16.sp.toDp() })
                .shadow(
                    elevation = if (dark) 12.dp else 16.dp,
                    shape = dockShape,
                    ambientColor = Color(0xFF0F172A).copy(alpha = if (dark) 0.45f else 0.14f),
                    spotColor = Color(0xFF0F172A).copy(alpha = if (dark) 0.50f else 0.16f),
                )
                .clip(dockShape)
                .background(dockFill)
                .border(1.dp, dockBorder, dockShape)
                .padding(5.dp),
        ) {
            val slotWidth = maxWidth / items.size
            val slotWidthPx = with(density) { slotWidth.toPx() }
            val maxLensPx = (slotWidthPx * (items.size - 1)).coerceAtLeast(0f)

            val animatedOffsetDp by animateDpAsState(
                targetValue = slotWidth * selectedIndex,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                label = "glass_dock_lens",
            )
            val lensOffsetPx = if (isDragging) {
                dragOffsetPx.coerceIn(0f, maxLensPx)
            } else {
                with(density) { animatedOffsetDp.toPx() }
            }
            val hoveredIndex = if (isDragging && slotWidthPx > 0f) {
                ((lensOffsetPx + slotWidthPx / 2f) / slotWidthPx).toInt().coerceIn(0, items.lastIndex)
            } else {
                selectedIndex
            }

            val lensFill = if (dark) {
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = if (isDragging) 0.34f else 0.25f),
                        MaterialTheme.colorScheme.primary.copy(alpha = if (isDragging) 0.22f else 0.14f),
                    ),
                )
            } else {
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = if (isDragging) 0.22f else 0.16f),
                        Color.White.copy(alpha = 0.72f),
                    ),
                )
            }
            val lensBorder = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (dark) 0.36f else 0.96f),
                    MaterialTheme.colorScheme.primary.copy(alpha = if (dark) 0.28f else 0.22f),
                ),
            )

            // Sliding Liquid Glass Lens (inspired by LaiYingDe glass.css / glass.js)
            Box(
                modifier = Modifier
                    .offset { IntOffset(lensOffsetPx.roundToInt(), 0) }
                    .width(slotWidth)
                    .fillMaxHeight()
                    .clip(lensShape)
                    .background(lensFill)
                    .border(1.dp, lensBorder, lensShape),
            )

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(items, selectedIndex, slotWidthPx) {
                        detectHorizontalDragGestures(
                            onDragStart = { start ->
                                isDragging = true
                                dragOffsetPx = (start.x - slotWidthPx / 2f).coerceIn(0f, maxLensPx)
                            },
                            onDragEnd = {
                                val target = ((dragOffsetPx + slotWidthPx / 2f) / slotWidthPx)
                                    .toInt()
                                    .coerceIn(0, items.lastIndex)
                                isDragging = false
                                onSelect(items[target].id)
                            },
                            onDragCancel = { isDragging = false },
                            onHorizontalDrag = { _, dragAmount ->
                                dragOffsetPx = (dragOffsetPx + dragAmount).coerceIn(0f, maxLensPx)
                            },
                        )
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { idx, item ->
                    val isActive = idx == hoveredIndex
                    val tint = if (isActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(lensShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onSelect(item.id) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        AppIcon(
                            icon = item.icon,
                            contentDescription = item.label,
                            tint = tint,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Medium,
                            color = tint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Full-width frosted segmented selector with a sliding Liquid Glass lens (matching LaiYingDe `.glass-track`).
 */
@Composable
fun <T> LiquidGlassSegmentedTrack(
    options: List<T>,
    selected: T,
    labelFor: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (options.isEmpty()) return
    val dark = isSystemInDarkTheme()
    val trackShape = RoundedCornerShape(999.dp)
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)
    val trackBg = if (dark) Color(0xFF0F172A).copy(alpha = 0.55f) else Color(0xFFE2E8F0).copy(alpha = 0.55f)
    val lensBg = if (dark) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
    } else {
        Color.White.copy(alpha = 0.94f)
    }
    val lensBorder = if (dark) {
        Color.White.copy(alpha = 0.24f)
    } else {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(32.dp + with(LocalDensity.current) { 16.sp.toDp() })
            .clip(trackShape)
            .background(trackBg)
            .padding(3.dp),
    ) {
        val slotWidth = maxWidth / options.size
        val lensOffset by animateDpAsState(
            targetValue = slotWidth * selectedIndex,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "glass_seg_lens",
        )
        Box(
            modifier = Modifier
                .offset(x = lensOffset)
                .width(slotWidth)
                .fillMaxHeight()
                .shadow(elevation = if (dark) 2.dp else 4.dp, shape = trackShape)
                .clip(trackShape)
                .background(lensBg)
                .border(1.dp, lensBorder, trackShape),
        )
        Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            options.forEachIndexed { idx, opt ->
                val active = idx == selectedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(trackShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(opt) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = labelFor(opt),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * Soft glowing circular icon badge used at the top of health metric cards.
 */
@Composable
fun GlassMetricBadge(
    icon: DrawableResource,
    color: Color,
    size: Dp = 36.dp,
) {
    val dark = isSystemInDarkTheme()
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        color.copy(alpha = if (dark) 0.30f else 0.18f),
                        color.copy(alpha = if (dark) 0.14f else 0.08f),
                    ),
                ),
            )
            .border(1.dp, color.copy(alpha = if (dark) 0.42f else 0.26f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(
            icon = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(size * 0.54f),
        )
    }
}

/**
 * Apple Fitness-inspired concentric 3-ring gauge (Steps / Active Calories / Distance).
 */
@Composable
fun ActivityRingsCanvas(
    stepsProgress: Float,
    caloriesProgress: Float,
    distanceProgress: Float,
    modifier: Modifier = Modifier,
) {
    val dark = isSystemInDarkTheme()
    Canvas(modifier = modifier) {
        val strokeOuter = size.minDimension * 0.105f
        val gap = strokeOuter * 0.35f
        val rings = listOf(
            Triple(stepsProgress.coerceIn(0f, 1.2f), HealthPalette.StepsCoral, 0f),
            Triple(caloriesProgress.coerceIn(0f, 1.2f), HealthPalette.CaloriesAmber, strokeOuter + gap),
            Triple(distanceProgress.coerceIn(0f, 1.2f), HealthPalette.DistanceMint, (strokeOuter + gap) * 2f),
        )
        rings.forEach { (progress, color, inset) ->
            val diameter = (size.minDimension - strokeOuter - inset * 2f).coerceAtLeast(8f)
            val topLeft = Offset(
                (size.width - diameter) / 2f,
                (size.height - diameter) / 2f,
            )
            val arcSize = Size(diameter, diameter)
            // Track
            drawArc(
                color = color.copy(alpha = if (dark) 0.20f else 0.14f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeOuter, cap = StrokeCap.Round),
            )
            // Value arc
            val sweep = (progress.coerceAtMost(1f) * 360f).coerceAtLeast(if (progress > 0f) 6f else 0f)
            if (sweep > 0f) {
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(color.copy(alpha = 0.85f), color, color.copy(alpha = 0.95f)),
                    ),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeOuter, cap = StrokeCap.Round),
                )
            }
        }
    }
}

/**
 * Apple Health-style horizontal proportional sleep stage bar (Deep / Light / REM / Awake).
 */
@Composable
fun SleepStageProportionBar(
    deepMinutes: Int,
    lightMinutes: Int,
    remMinutes: Int,
    awakeMinutes: Int,
    modifier: Modifier = Modifier,
) {
    val segments = listOf(
        deepMinutes to HealthPalette.SleepDeep,
        lightMinutes to HealthPalette.SleepLight,
        remMinutes to HealthPalette.SleepRem,
        awakeMinutes to HealthPalette.SleepAwake,
    ).filter { it.first > 0 }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(12.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(HealthPalette.SleepIndigo.copy(alpha = 0.12f)),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        segments.forEach { (mins, color) ->
            Box(
                modifier = Modifier
                    .weight(mins.toFloat())
                    .fillMaxSize()
                    .clip(RoundedCornerShape(4.dp))
                    .background(color),
            )
        }
    }
}

/** The horizontal axis is elapsed time. Preserve single observations, peaks and missing intervals. */
@Composable
internal fun HeartRateSparkline(
    timeline: WorkoutHeartTimeline,
    modifier: Modifier = Modifier,
    lineColor: Color = HealthPalette.HeartRose,
) {
    val points = timeline.samples
    if (points.isEmpty()) return
    val min = points.minOf { it.second }
    val max = points.maxOf { it.second }
    val span = (max - min).coerceAtLeast(10)
    val mid = (min + max) / 2f
    val duration = timeline.end - timeline.start
    Canvas(modifier = modifier) {
        val path = Path()
        val dot = 1.8.dp.toPx()
        val plotWidth = (size.width - 2f * dot).coerceAtLeast(1f)
        val gap = timeline.gapLimitSec
        points.forEachIndexed { i, (time, bpm) ->
            val x = if (duration <= 0) size.width / 2 else dot + plotWidth * (time - timeline.start) / duration
            val y = size.height * (0.5f - 0.78f * (bpm - mid) / span)
            if (i == 0 || time - points[i - 1].first > gap) {
                path.moveTo(x, y)
                if (i == points.lastIndex || points[i + 1].first - time > gap) {
                    drawCircle(lineColor, dot, Offset(x, y))
                }
            } else {
                path.lineTo(x, y)
            }
        }
        drawPath(path, lineColor, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/**
 * Samsung Health Energy Score / Oura Readiness inspired 240-degree sweep arc gauge.
 */
@Composable
fun ReadinessGaugeArc(
    score: Int,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val dark = isSystemInDarkTheme()
    val progress = (score.coerceIn(0, 100) / 100f)
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = size.minDimension * 0.115f
            val inset = stroke / 2f + 2f
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = accentColor.copy(alpha = if (dark) 0.20f else 0.14f),
                startAngle = 150f,
                sweepAngle = 240f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            val sweep = (240f * progress).coerceAtLeast(if (score > 0) 8f else 0f)
            if (sweep > 0f) {
                drawArc(
                    brush = Brush.linearGradient(
                        colors = listOf(accentColor.copy(alpha = 0.72f), accentColor),
                    ),
                    startAngle = 150f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = score.toString(),
                style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "分",
                style = MaterialTheme.typography.labelSmall,
                color = accentColor.metricInk(),
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
fun GlassSectionTitle(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
) {
    GlassPair(modifier.padding(horizontal = 2.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Move a trailing value or badge intact onto the next line when space runs out. */
@Composable
fun GlassPair(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
        content = { content() },
    )
}

@Composable
fun HubHeading(title: String, trailing: @Composable () -> Unit = {}) {
    GlassPair {
        Text(
            title,
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        trailing()
    }
}

/** Equal-width buttons with an entire extra row for large text, not a clipped label. */
@Composable
fun GlassActions(content: @Composable FlowRowScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            maxItemsInEachRow = if (maxWidth < 236.dp * LocalDensity.current.fontScale) 1 else 2,
            content = content,
        )
    }
}
