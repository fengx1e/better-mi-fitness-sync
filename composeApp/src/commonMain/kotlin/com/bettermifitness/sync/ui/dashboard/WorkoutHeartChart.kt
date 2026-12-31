package com.bettermifitness.sync.ui.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.bettermifitness.sync.hub.WorkoutHeartTimeline
import com.bettermifitness.sync.ui.components.GlassSectionTitle
import com.bettermifitness.sync.ui.components.HealthPalette
import com.bettermifitness.sync.ui.components.LiquidGlassCard
import com.bettermifitness.sync.ui.components.LiquidGlassPill
import com.bettermifitness.sync.ui.components.metricInk

internal fun clockLabel(epoch: Long, seconds: Boolean): String {
    val day = (epoch + 8 * 3600L).mod(86400L)
    fun two(value: Long) = value.toString().padStart(2, '0')
    return "${two(day / 3600)}:${two(day / 60 % 60)}" + if (seconds) ":${two(day % 60)}" else ""
}

@Composable
internal fun WorkoutHeartChart(timeline: WorkoutHeartTimeline, exercise: Boolean = false) {
    val samples = timeline.samples
    val duration = timeline.end - timeline.start
    val caption = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.labelSmall.copy(color = caption)
    val measure = rememberTextMeasurer()
    val detail = timeline.intervalSec?.let { " · 间隔中位数 ${it.toString().removeSuffix(".0")} 秒" }.orEmpty()
    var selected by remember(timeline) { mutableIntStateOf(0) }
    val points = if (exercise) timeline.points else emptyList()
    val active = points.getOrNull(selected)
    if (!exercise) GlassSectionTitle(title = "全程心率", subtitle = if (timeline.fromSportRecord) "小米运动明细" else "全天心率")
    LiquidGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = HealthPalette.HeartRose, contentPadding = if (exercise) 10.dp else 18.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (exercise) {
                Text("动作心率  ·  ${clockLabel(timeline.start,true)}–${clockLabel(timeline.end,true)}", style = style)
                active?.let {
                    Text(
                        "第 ${it.set.setNumber} 组 · ${clockLabel(it.timeSec.toLong(), true)} 完成",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Text(
                        it.bpm?.let { bpm -> "完成心率 $bpm\u00a0bpm" } ?: "完成时心率缺失",
                        style = MaterialTheme.typography.labelMedium,
                        color = HealthPalette.HeartRose.metricInk(),
                    )
                }
            } else if (samples.isNotEmpty()) Text("${samples.size} 个采样点$detail", style = style)
            if ((samples.isEmpty() && !exercise) || duration <= 0) {
                Text("该时段没有匹配的运动心率。", style = style)
                return@Column
            }
            val low = minOf(75, (samples.minOfOrNull { it.second } ?: 90) - 6)
            val high = maxOf(160, (samples.maxOfOrNull { it.second } ?: 150) + 8)
            val touch = if (exercise) Modifier.pointerInput(timeline) {
                val left = measure.measure("240", style).size.width + 6.dp.toPx()
                detectTapGestures { p ->
                    selected = timeline.closestPointIndex((p.x - left) / (size.width - left - 3.dp.toPx()))
                }
            } else Modifier
            Canvas(Modifier.fillMaxWidth().height(if (exercise) 138.dp else 160.dp).then(touch)) {
                val left = measure.measure("240", style).size.width + 6.dp.toPx()
                val right = size.width - 3.dp.toPx()
                val tick = measure.measure(if (duration < 240) "00:00:00" else "00:00", style).size
                val top = maxOf(8.dp.toPx(), tick.height / 2f)
                val base = size.height - tick.height - 6.dp.toPx()
                fun x(ts: Long) = left + (right - left) * (ts - timeline.start) / duration
                fun y(bpm: Int) = top + (high - bpm) * (base - top) / (high - low)
                val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                for ((a, b) in timeline.gaps) {
                    drawRect(caption.copy(alpha = 0.12f), Offset(x(a), top), Size(x(b) - x(a), base - top))
                }
                for (bpm in 30..240 step 30) {
                    if (bpm <= low || bpm > high) continue
                    val label = measure.measure(bpm.toString(), style)
                    drawText(label, topLeft = Offset(left - 6.dp.toPx() - label.size.width, y(bpm) - label.size.height / 2f))
                    drawLine(caption.copy(alpha = 0.45f), Offset(left, y(bpm)), Offset(right, y(bpm)), 1.dp.toPx(), pathEffect = dash)
                }
                drawLine(caption.copy(alpha = 0.3f), Offset(left, base), Offset(right, base))
                val divisions = when {
                    right - left >= 6 * (tick.width + 4.dp.toPx()) && duration >= 240 -> 4
                    right - left >= 3 * (tick.width + 4.dp.toPx()) -> 2
                    else -> 1
                }
                for (i in 0..divisions) {
                    val t = timeline.start + duration * i / divisions
                    val label = measure.measure(clockLabel(t, duration < 240), style)
                    val pos = (x(t) - label.size.width / 2f).coerceIn(left, maxOf(left, right - label.size.width))
                    drawText(label, topLeft = Offset(pos, base + 4.dp.toPx()))
                }
                val path = Path()
                samples.forEachIndexed { i, (ts, bpm) ->
                    val isolated = i == 0 || ts - samples[i - 1].first > timeline.gapLimitSec
                    if (isolated) {
                        path.moveTo(x(ts), y(bpm))
                        if (i == samples.lastIndex || samples[i + 1].first - ts > timeline.gapLimitSec) {
                            drawCircle(HealthPalette.HeartRose, 2.dp.toPx(), Offset(x(ts), y(bpm)))
                        }
                    } else path.lineTo(x(ts), y(bpm))
                }
                drawPath(path, HealthPalette.HeartRose, style = Stroke(width = 1.8.dp.toPx()))
                for (point in points) {
                    val time = point.timeSec
                    val bpm = point.bpm
                    val px = left + (right - left) * ((time - timeline.start) / duration).toFloat()
                    val tint = if (active == point) HealthPalette.HubEmerald else caption
                    drawLine(tint.copy(alpha = if (active == point) 0.95f else 0.45f),
                        Offset(px, top), Offset(px, base), 1.4.dp.toPx(), pathEffect = dash)
                    if (bpm == null) {
                        drawCircle(tint, 4.dp.toPx(), Offset(px, base), style = Stroke(1.5.dp.toPx()))
                    } else {
                        val py = top + (high - bpm.toFloat()) * (base - top) / (high - low)
                        drawCircle(tint, if (active == point) 5.dp.toPx() else 3.5.dp.toPx(), Offset(px, py))
                    }
                }
            }
            if (exercise) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                points.forEachIndexed { index, p ->
                    LiquidGlassPill(modifier = Modifier.heightIn(min = 48.dp), selected = selected == index, accentColor = HealthPalette.HubEmerald, onClick = { selected = index }) {
                        Text("#${p.set.setNumber}  ${clockLabel(p.timeSec.toLong(), true)}",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            val missing = timeline.completedSets.size - timeline.points.size
            if (!exercise && missing > 0) Text("$missing 组缺少有效完成时间，无法定位到动作。", style = style)
            if (timeline.gaps.isNotEmpty()) {
                val ranges = timeline.gaps.take(2).joinToString(" / ") { (a, b) ->
                    val seconds = a % 60L != 0L || b % 60L != 0L
                    "${clockLabel(a, seconds)}–${clockLabel(b, seconds)}"
                }
                val more = if (timeline.gaps.size > 2) " 等 ${timeline.gaps.size} 段" else ""
                Text("心率缺失 · $ranges$more", style = style)
            }
        }
    }
}
