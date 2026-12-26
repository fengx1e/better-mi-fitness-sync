package com.bettermifitness.sync.ui.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.bettermifitness.sync.hub.WorkoutHeartTimeline
import com.bettermifitness.sync.ui.components.GlassSectionTitle
import com.bettermifitness.sync.ui.components.HealthPalette
import com.bettermifitness.sync.ui.components.LiquidGlassCard

private fun clockLabel(epoch: Long, seconds: Boolean): String {
    val day = (epoch + 8 * 3600L).mod(86400L)
    fun two(value: Long) = value.toString().padStart(2, '0')
    return "${two(day / 3600)}:${two(day / 60 % 60)}" + if (seconds) ":${two(day % 60)}" else ""
}

@Composable
internal fun WorkoutHeartChart(timeline: WorkoutHeartTimeline) {
    val samples = timeline.samples
    val duration = timeline.end - timeline.start
    val caption = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.labelSmall.copy(color = caption)
    val measure = rememberTextMeasurer()
    val detail = timeline.intervalSec?.let { " · 间隔中位数 ${it.toString().removeSuffix(".0")} 秒" }.orEmpty()
    GlassSectionTitle(title = "全程心率", subtitle = "${samples.size} 个采样点$detail")
    LiquidGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = HealthPalette.HeartRose, contentPadding = 18.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (samples.isEmpty() || duration <= 0) {
                Text("本次训练时段缺少心率数据，请核对训练时间和手表同步状态。", style = style)
                return@Column
            }
            val low = minOf(75, samples.minOf { it.second } - 6)
            val high = maxOf(160, samples.maxOf { it.second } + 8)
            Canvas(Modifier.fillMaxWidth().height(160.dp)) {
                val left = measure.measure("240", style).size.width + 6.dp.toPx()
                val right = size.width - 3.dp.toPx()
                val top = 8.dp.toPx()
                val base = size.height - 24.dp.toPx()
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
                val divisions = if (duration < 240 || size.width < 300.dp.toPx()) 2 else 4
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
                for ((time, bpm) in timeline.markers) {
                    val px = left + (right - left) * ((time - timeline.start) / duration).toFloat()
                    if (bpm == null) {
                        drawCircle(caption, 3.dp.toPx(), Offset(px, base), style = Stroke(1.5.dp.toPx()))
                    } else {
                        val py = top + (high - bpm.toFloat()) * (base - top) / (high - low)
                        drawCircle(HealthPalette.HeartRose, 3.5.dp.toPx(), Offset(px, py))
                    }
                }
            }
            val legend = buildList {
                if (timeline.markers.any { it.second != null }) add("● 完成组")
                val unmatched = timeline.markers.count { it.second == null }
                if (unmatched > 0) add("○ $unmatched 组未匹配到心率")
                val missing = timeline.completedSets.size - timeline.markers.size
                if (missing > 0) add("$missing 组缺少有效完成时间")
            }
            if (legend.isNotEmpty()) Text(legend.joinToString(" · "), style = style)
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
