package com.bettermifitness.sync.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bettermifitness.sync.ui.icons.AppIcon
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
    val baseColor = if (dark) Color(0xFF0A0F1A) else Color(0xFFEEF3FA)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseColor),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Top-left warm coral/amber atmospheric glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        HealthPalette.StepsCoral.copy(alpha = if (dark) 0.16f else 0.13f),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.12f, h * 0.08f),
                    radius = w * 0.78f,
                ),
                radius = w * 0.78f,
                center = Offset(w * 0.12f, h * 0.08f),
            )
            // Top-right cool sky/cyan bloom
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        HealthPalette.Spo2Cyan.copy(alpha = if (dark) 0.17f else 0.14f),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.90f, h * 0.16f),
                    radius = w * 0.80f,
                ),
                radius = w * 0.80f,
                center = Offset(w * 0.90f, h * 0.16f),
            )
            // Mid-left indigo sleep bloom
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        HealthPalette.SleepIndigo.copy(alpha = if (dark) 0.18f else 0.11f),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.18f, h * 0.56f),
                    radius = w * 0.85f,
                ),
                radius = w * 0.85f,
                center = Offset(w * 0.18f, h * 0.56f),
            )
            // Bottom-right emerald bloom
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        HealthPalette.HubEmerald.copy(alpha = if (dark) 0.14f else 0.10f),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.85f, h * 0.88f),
                    radius = w * 0.75f,
                ),
                radius = w * 0.75f,
                center = Offset(w * 0.85f, h * 0.88f),
            )
        }
        content()
    }
}

/**
 * Translucent Liquid Glass card with specular rim highlight and optional accent tint.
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
                Color(0xFF1F293B).copy(alpha = 0.76f),
                Color(0xFF141C2B).copy(alpha = 0.62f),
            ),
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.82f),
                Color(0xFFF8FAFE).copy(alpha = 0.62f),
            ),
        )
    }
    val rimBrush = if (dark) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.30f),
                Color.White.copy(alpha = 0.10f),
                Color.White.copy(alpha = 0.05f),
            ),
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.96f),
                Color.White.copy(alpha = 0.52f),
                Color(0xFF94A3B8).copy(alpha = 0.22f),
            ),
        )
    }

    val clickableMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Box(
        modifier = modifier
            .shadow(
                elevation = if (dark) 4.dp else 10.dp,
                shape = shape,
                ambientColor = (accentColor ?: Color(0xFF334155)).copy(alpha = if (dark) 0.24f else 0.12f),
                spotColor = (accentColor ?: Color(0xFF334155)).copy(alpha = if (dark) 0.28f else 0.14f),
            )
            .clip(shape)
            .background(fillBrush)
            .then(
                if (accentColor != null) {
                    Modifier.background(
                        Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(alpha = if (dark) 0.14f else 0.09f),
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
    val dark = isSystemInDarkTheme()
    val dockShape = RoundedCornerShape(32.dp)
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
                Color(0xFFF1F5F9).copy(alpha = 0.82f),
            ),
        )
    }
    val dockBorder = if (dark) {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.08f)))
    } else {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.98f), Color(0xFF94A3B8).copy(alpha = 0.28f)))
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .shadow(
                    elevation = if (dark) 12.dp else 18.dp,
                    shape = dockShape,
                    ambientColor = Color(0xFF0F172A).copy(alpha = if (dark) 0.45f else 0.16f),
                    spotColor = Color(0xFF0F172A).copy(alpha = if (dark) 0.50f else 0.18f),
                )
                .clip(dockShape)
                .background(dockFill)
                .border(1.dp, dockBorder, dockShape)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                val isSelected = item.id == selectedId
                val pillShape = RoundedCornerShape(24.dp)
                val activeBg = if (dark) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                } else {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                }
                val activeTint = MaterialTheme.colorScheme.primary
                val inactiveTint = MaterialTheme.colorScheme.onSurfaceVariant

                Row(
                    modifier = Modifier
                        .clip(pillShape)
                        .background(if (isSelected) activeBg else Color.Transparent)
                        .clickable { onSelect(item.id) }
                        .padding(horizontal = if (isSelected) 20.dp else 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AppIcon(
                        icon = item.icon,
                        contentDescription = item.label,
                        tint = if (isSelected) activeTint else inactiveTint,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) activeTint else inactiveTint,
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
    val total = (deepMinutes + lightMinutes + remMinutes + awakeMinutes).coerceAtLeast(1)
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
            val weight = (mins.toFloat() / total.toFloat()).coerceAtLeast(0.03f)
            Box(
                modifier = Modifier
                    .weight(weight)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(4.dp))
                    .background(color),
            )
        }
    }
}

/**
 * Mini heart rate sparkline curve with translucent rose area gradient.
 */
@Composable
fun HeartRateSparkline(
    values: List<Int>,
    modifier: Modifier = Modifier,
    lineColor: Color = HealthPalette.HeartRose,
) {
    if (values.size < 2) return
    val minVal = (values.minOrNull() ?: 50).toFloat()
    val maxVal = (values.maxOrNull() ?: 120).toFloat()
    val span = (maxVal - minVal).coerceAtLeast(10f)
    // Downsample to <= 48 smooth points for crisp rendering
    val pts = if (values.size > 48) {
        val step = (values.size - 1).toFloat() / 47f
        List(48) { i -> values[(i * step).toInt().coerceIn(values.indices)] }
    } else {
        values
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val padY = h * 0.14f
        val drawH = h - padY * 2f
        val stepX = w / (pts.size - 1).coerceAtLeast(1)

        val linePath = Path()
        val fillPath = Path()
        pts.forEachIndexed { i, v ->
            val x = i * stepX
            val y = padY + drawH * (1f - ((v - minVal) / span))
            if (i == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(w, h)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.28f), Color.Transparent),
            ),
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun GlassSectionTitle(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
