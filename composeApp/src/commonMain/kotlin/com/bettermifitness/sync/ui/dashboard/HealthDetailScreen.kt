package com.bettermifitness.sync.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bettermifitness.sync.diagnostic.DiagnosticAnalyzer
import com.bettermifitness.sync.diagnostic.DiagnosticPlatform
import com.bettermifitness.sync.hub.HubExerciseSet
import com.bettermifitness.sync.hub.HubFitnessWorkout
import com.bettermifitness.sync.hub.HubSetHeartRate
import com.bettermifitness.sync.hub.HubWorkoutHrPreview
import com.bettermifitness.sync.ui.components.ActivityRingsCanvas
import com.bettermifitness.sync.ui.components.GlassMetricBadge
import com.bettermifitness.sync.ui.components.GlassPair
import com.bettermifitness.sync.ui.components.GlassSectionTitle
import com.bettermifitness.sync.ui.components.HealthPalette
import com.bettermifitness.sync.ui.components.HeartRateSparkline
import com.bettermifitness.sync.ui.components.LiquidGlassBackdrop
import com.bettermifitness.sync.ui.components.LiquidGlassCard
import com.bettermifitness.sync.ui.components.LiquidGlassPill
import com.bettermifitness.sync.ui.components.LiquidGlassSegmentedTrack
import com.bettermifitness.sync.ui.components.ReadinessGaugeArc
import com.bettermifitness.sync.ui.components.SleepStageProportionBar
import com.bettermifitness.sync.ui.components.metricInk
import com.bettermifitness.sync.ui.icons.AppIcon
import com.bettermifitness.sync.ui.icons.AppIcons
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthDetailScreen(
    section: String,
    itemId: String?,
    viewModel: HealthDashboardViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val title = when (section) {
        HealthDetailSection.READINESS -> "恢复参考"
        HealthDetailSection.ACTIVITY -> "日常活动详情"
        HealthDetailSection.SLEEP -> "睡眠详情"
        HealthDetailSection.VITALS -> "心率与体征"
        HealthDetailSection.BODY -> "体成分与围度"
        HealthDetailSection.WORKOUT -> "训练详情"
        else -> "健康详情"
    }

    LiquidGlassBackdrop {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = { Text(title, fontWeight = FontWeight.SemiBold) },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            AppIcon(AppIcons.ArrowBack, contentDescription = "返回")
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (section) {
                    HealthDetailSection.READINESS -> ReadinessDetailContent(state)
                    HealthDetailSection.ACTIVITY -> ActivityDetailContent(state)
                    HealthDetailSection.SLEEP -> SleepDetailContent(state)
                    HealthDetailSection.VITALS -> VitalsDetailContent(state)
                    HealthDetailSection.BODY -> BodyDetailContent(state)
                    HealthDetailSection.WORKOUT -> WorkoutDetailContent(state, itemId)
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun ReadinessDetailContent(state: HealthDashboardUiState) {
    val r = state.readiness
    if (r == null) {
        LiquidGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 20.dp) {
            Text("暂无当日恢复评分，请先同步小米健康数据。", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    val accent = when {
        r.score >= 80 -> HealthPalette.HubEmerald
        r.score >= 65 -> HealthPalette.CaloriesAmber
        else -> HealthPalette.HeartRose
    }

    LiquidGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = accent, contentPadding = 20.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(state.selectedDate, style = MaterialTheme.typography.labelMedium)
            ReadinessGaugeArc(score = r.score, accentColor = accent, modifier = Modifier.size(132.dp))
            LiquidGlassPill(selected = true, accentColor = accent) {
                Text(
                    text = r.label,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = accent.metricInk(),
                )
            }
            Text(
                text = r.advice,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    GlassSectionTitle(title = "评分构成", subtitle = "仅计入有记录的项目")
    LiquidGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 18.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val colors = listOf(
                HealthPalette.SleepIndigo,
                HealthPalette.HeartRose,
                HealthPalette.Spo2Cyan,
                HealthPalette.HubEmerald,
            )
            r.factors.forEachIndexed { idx, factor ->
                val color = colors.getOrElse(idx) { HealthPalette.HubEmerald }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    GlassPair {
                        Column {
                            Text(factor.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(factor.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            "${factor.score} 分",
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                            color = color.metricInk(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(color.copy(alpha = 0.14f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((factor.score / 100f).coerceIn(0.05f, 1f))
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(999.dp))
                                .background(color),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityDetailContent(state: HealthDashboardUiState) {
    var windowDays by rememberSaveable { mutableIntStateOf(7) }
    val day = state.dayRecord
    val steps = day?.steps ?: 0
    val kcal = day?.activeCaloriesKcal ?: 0.0
    val distKm = (day?.distanceMeters ?: 0.0) / 1000.0
    val recent = state.recentDays.daysThrough(state.selectedDate, windowDays)
    val periodAvg = recent.mapNotNull { it.steps }.takeIf { it.isNotEmpty() }?.average()?.roundToInt()

    LiquidGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = HealthPalette.StepsCoral, contentPadding = 20.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            GlassPair {
                Column {
                    Text(state.selectedDate, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        day?.steps?.let { "${formatStepsDetail(it)} 步" } ?: "暂无步数",
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                    )
                }
                ActivityRingsCanvas(
                    stepsProgress = steps / 8000f,
                    caloriesProgress = (kcal / 500.0).toFloat(),
                    distanceProgress = (distKm / 5.0).toFloat(),
                    modifier = Modifier.size(88.dp),
                )
            }
            GlassPair {
                DetailStatBlock("活动热量", day?.activeCaloriesKcal?.let { "${DiagnosticAnalyzer.formatDouble1(it)} kcal" } ?: "—", HealthPalette.CaloriesAmber)
                DetailStatBlock("步行距离", day?.distanceMeters?.let { "${DiagnosticAnalyzer.formatDouble2(it / 1000)} km" } ?: "—", HealthPalette.DistanceMint)
                DetailStatBlock("${windowDays}日均值", "${periodAvg?.let { formatStepsDetail(it) } ?: "--"} 步", HealthPalette.StepsCoral)
            }
        }
    }

    LiquidGlassSegmentedTrack(
        options = listOf(7, 14, 30),
        selected = windowDays,
        labelFor = { "${it}天" },
        onSelect = { windowDays = it },
    )

    if (recent.isNotEmpty()) {
        GlassSectionTitle(title = "近 $windowDays 日步数趋势")
        TrendBarGlassCard(
            bars = recent.map { d ->
                TrendBarItem(
                    label = if (windowDays <= 7) d.date.takeLast(5) else d.date.takeLast(2),
                    value = (d.steps ?: 0).toFloat(),
                    valueText = if (windowDays <= 7) (d.steps?.let { formatShortNumber(it) } ?: "--") else "",
                    highlighted = d.date == state.selectedDate,
                )
            },
            barColor = HealthPalette.StepsCoral,
        )

        GlassSectionTitle(title = "每日明细")
        LiquidGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                recent.reversed().forEachIndexed { idx, d ->
                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    GlassPair {
                        Column {
                            Text(d.date, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                listOfNotNull(
                                    d.activeCaloriesKcal?.let { "${DiagnosticAnalyzer.formatDouble1(it)} kcal" },
                                    d.distanceMeters?.let { "${DiagnosticAnalyzer.formatDouble2(it / 1000)} km" },
                                ).joinToString(" · ").ifBlank { "暂无热量或距离记录" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            d.steps?.let { "${formatStepsDetail(it)} 步" } ?: "—",
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                            color = if (d.date == state.selectedDate) HealthPalette.StepsCoral else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SleepDetailContent(state: HealthDashboardUiState) {
    var windowDays by rememberSaveable { mutableIntStateOf(7) }
    val sleep = state.dayRecord?.sleep
    val recent = state.recentDays.daysThrough(state.selectedDate, windowDays)

    LiquidGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = HealthPalette.SleepIndigo, contentPadding = 20.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            GlassPair {
                Column {
                    Text(state.selectedDate, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        sleep?.let { formatDurDetail(it.totalMinutes) } ?: "暂无记录",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = HealthPalette.SleepIndigo.metricInk(),
                    )
                }
                if (sleep != null) {
                    Text(
                        "${DiagnosticPlatform.formatEpochTimeOnly(sleep.startEpochSec).take(5)} → ${DiagnosticPlatform.formatEpochTimeOnly(sleep.endEpochSec).take(5)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (sleep != null) {
                SleepStageProportionBar(
                    deepMinutes = sleep.deepMinutes,
                    lightMinutes = sleep.lightMinutes,
                    remMinutes = sleep.remMinutes,
                    awakeMinutes = sleep.awakeMinutes,
                )
                val total = sleep.totalMinutes.coerceAtLeast(1)
                GlassPair {
                    DetailStatBlock("深睡", "${sleep.deepMinutes}分 · ${(sleep.deepMinutes * 100 / total)}%", HealthPalette.SleepDeep)
                    DetailStatBlock("浅睡", "${sleep.lightMinutes}分", HealthPalette.SleepLight)
                    DetailStatBlock("REM", "${sleep.remMinutes}分", HealthPalette.SleepRem)
                    DetailStatBlock("清醒", "${sleep.awakeMinutes}分", HealthPalette.SleepAwake)
                }
            }
        }
    }

    LiquidGlassSegmentedTrack(
        options = listOf(7, 14, 30),
        selected = windowDays,
        labelFor = { "${it}天" },
        onSelect = { windowDays = it },
    )

    if (recent.any { it.sleep != null }) {
        GlassSectionTitle(title = "近 $windowDays 日睡眠时长")
        TrendBarGlassCard(
            bars = recent.map { d ->
                val mins = d.sleep?.totalMinutes ?: 0
                TrendBarItem(
                    label = if (windowDays <= 7) d.date.takeLast(5) else d.date.takeLast(2),
                    value = mins.toFloat(),
                    valueText = if (windowDays <= 7 && mins > 0) "${DiagnosticAnalyzer.formatDouble1(mins / 60.0)}h" else "",
                    highlighted = d.date == state.selectedDate,
                )
            },
            barColor = HealthPalette.SleepIndigo,
        )
    }

    if (sleep != null && sleep.stages.isNotEmpty()) {
        GlassSectionTitle(title = "分期时间轴", subtitle = "${sleep.stages.size} 段")
        LiquidGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                sleep.stages.take(24).forEachIndexed { idx, st ->
                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                    val (stageLabel, stageColor) = when (st.stage) {
                        "deep" -> "深睡" to HealthPalette.SleepDeep
                        "rem" -> "快速眼动" to HealthPalette.SleepRem
                        "awake" -> "清醒" to HealthPalette.SleepAwake
                        else -> "浅睡" to HealthPalette.SleepLight
                    }
                    val mins = ((st.end - st.start) / 60L).coerceAtLeast(1L)
                    GlassPair {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(stageColor))
                            Text(stageLabel, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        }
                        Text(
                            "${DiagnosticPlatform.formatEpochTimeOnly(st.start).take(5)} – ${DiagnosticPlatform.formatEpochTimeOnly(st.end).take(5)} · ${mins}分",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VitalsDetailContent(state: HealthDashboardUiState) {
    var windowDays by rememberSaveable { mutableIntStateOf(7) }
    val day = state.dayRecord
    val hr = day?.heartRate
    val timeline = remember(hr) { hr.dailyTimeline() }
    val recent = state.recentDays.daysThrough(state.selectedDate, windowDays)

    LiquidGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = HealthPalette.HeartRose, contentPadding = 20.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            GlassPair {
                Column {
                    Text("全天心率曲线", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("${state.selectedDate} · ${hr?.count ?: 0} 个采样点", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    "${hr?.avg ?: "--"} bpm",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = HealthPalette.HeartRose.metricInk(),
                )
            }
            if (timeline != null) {
                HeartRateSparkline(timeline, Modifier.fillMaxWidth().height(110.dp))
                GlassPair {
                    Text(DiagnosticPlatform.formatEpochTimeOnly(timeline.start), style = MaterialTheme.typography.labelSmall)
                    if (timeline.gaps.isNotEmpty()) Text("空白为缺测", style = MaterialTheme.typography.labelSmall)
                    if (timeline.end != timeline.start) {
                        Text(DiagnosticPlatform.formatEpochTimeOnly(timeline.end), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            GlassPair {
                DetailStatBlock("最低心率", "${hr?.min ?: "--"} bpm", MaterialTheme.colorScheme.onSurface)
                DetailStatBlock("静息心率", "${day?.restingHeartRateBpm ?: "--"} bpm", HealthPalette.HeartSoft)
                DetailStatBlock("峰值心率", "${hr?.max ?: "--"} bpm", HealthPalette.HeartRose)
            }
        }
    }

    if (timeline != null) {
        val total = timeline.samples.size
        val counts = remember(timeline) { dailyZoneCounts(timeline.samples) }
        val zones = listOf(
            Triple("< 90 bpm", counts[0], HealthPalette.Spo2Cyan),
            Triple("90–119 bpm", counts[1], HealthPalette.DistanceMint),
            Triple("120–149 bpm", counts[2], HealthPalette.CaloriesAmber),
            Triple("150–179 bpm", counts[3], HealthPalette.StepsCoral),
            Triple("≥ 180 bpm", counts[4], HealthPalette.HeartRose),
        )
        GlassSectionTitle(title = "心率区间", subtitle = "按采样点统计")
        LiquidGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                zones.forEach { (label, count, color) ->
                    val ratio = count.toFloat() / total.toFloat()
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        GlassPair {
                            Text(label, style = MaterialTheme.typography.labelMedium)
                            Text("${count} 点 · ${(ratio * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(color.copy(alpha = 0.14f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(ratio.coerceIn(0f, 1f))
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(color),
                            )
                        }
                    }
                }
            }
        }
    }

    LiquidGlassSegmentedTrack(
        options = listOf(7, 14, 30),
        selected = windowDays,
        labelFor = { "${it}天" },
        onSelect = { windowDays = it },
    )

    if (recent.any { it.restingHeartRateBpm != null }) {
        GlassSectionTitle(title = "近 $windowDays 日静息心率")
        TrendBarGlassCard(
            bars = recent.map { d ->
                val v = d.restingHeartRateBpm ?: 0
                TrendBarItem(
                    label = if (windowDays <= 7) d.date.takeLast(5) else d.date.takeLast(2),
                    value = v.toFloat(),
                    valueText = if (windowDays <= 7 && v > 0) "$v" else "",
                    highlighted = d.date == state.selectedDate,
                )
            },
            barColor = HealthPalette.HeartSoft,
        )
    }

    GlassSectionTitle(title = "血氧与 HRV")
    LiquidGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = HealthPalette.Spo2Cyan, contentPadding = 16.dp) {
        GlassPair {
            DetailStatBlock("平均血氧", day?.spo2Avg?.let { "${DiagnosticAnalyzer.formatDouble1(it)}%" } ?: "--", HealthPalette.Spo2Cyan)
            DetailStatBlock("最低血氧", day?.spo2Min?.let { "$it%" } ?: "--", HealthPalette.Spo2Cyan)
            DetailStatBlock("HRV 均值", day?.hrvAvgMs?.let { "${DiagnosticAnalyzer.formatDouble1(it)} ms" } ?: "--", HealthPalette.HubEmerald)
        }
    }
}

@Composable
private fun BodyDetailContent(state: HealthDashboardUiState) {
    val latest = state.latestBodyMeasurement
    state.dayRecord?.weightKg?.let { kg ->
        LiquidGlassCard(Modifier.fillMaxWidth(), accentColor = HealthPalette.WeightViolet) {
            GlassPair {
                Text("小米健康 · ${state.selectedDate}", style = MaterialTheme.typography.bodyMedium)
                Text("${DiagnosticAnalyzer.formatDouble1(kg)} kg", fontWeight = FontWeight.Bold)
            }
        }
    }
    if (latest == null) {
        LiquidGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 20.dp) {
            Text("暂无体成分记录，请在「同步」页拉取「来硬的」数据。", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }

    LiquidGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = HealthPalette.WeightViolet, contentPadding = 18.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            GlassPair {
                Text("来硬的 · 身体指标", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(latest.date, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val metrics = listOf(
                Triple("体重", latest.weightKg?.let { "${DiagnosticAnalyzer.formatDouble1(it)} kg" } ?: "--", HealthPalette.WeightViolet),
                Triple("体脂率", latest.bodyFatPct?.let { "${DiagnosticAnalyzer.formatDouble1(it)}%" } ?: "--", HealthPalette.CaloriesAmber),
                Triple("骨骼肌", latest.skeletalMuscleKg?.let { "${DiagnosticAnalyzer.formatDouble1(it)} kg" } ?: "--", HealthPalette.HubEmerald),
                Triple("身高", latest.heightCm?.let { "${DiagnosticAnalyzer.formatDouble1(it)} cm" } ?: "--", HealthPalette.Spo2Cyan),
                Triple("胸围", latest.chestCm?.let { "${DiagnosticAnalyzer.formatDouble1(it)} cm" } ?: "--", HealthPalette.StepsCoral),
                Triple("腰围", latest.waistCm?.let { "${DiagnosticAnalyzer.formatDouble1(it)} cm" } ?: "--", HealthPalette.Spo2Cyan),
                Triple("臀围", latest.hipCm?.let { "${DiagnosticAnalyzer.formatDouble1(it)} cm" } ?: "--", HealthPalette.SleepIndigo),
                Triple("臂围", latest.armCm?.let { "${DiagnosticAnalyzer.formatDouble1(it)} cm" } ?: "--", HealthPalette.DistanceMint),
                Triple("大腿围", latest.thighCm?.let { "${DiagnosticAnalyzer.formatDouble1(it)} cm" } ?: "--", HealthPalette.HeartSoft),
            )
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cell = 96.dp * LocalDensity.current.fontScale
                val columns = when {
                    maxWidth >= cell * 3 -> 3
                    maxWidth >= cell * 2 -> 2
                    else -> 1
                }
                metrics.chunked(columns).let { rows ->
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        rows.forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { (label, value, color) ->
                                    Box(modifier = Modifier.weight(1f)) { DetailStatBlock(label, value, color) }
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (state.allBodyMeasurements.isNotEmpty()) {
        GlassSectionTitle(title = "历史记录", subtitle = "${state.allBodyMeasurements.size} 次")
        LiquidGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                state.allBodyMeasurements.reversed().take(15).forEachIndexed { idx, m ->
                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    GlassPair {
                        Text(m.date, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        val line = listOfNotNull(
                            m.weightKg?.let { "${DiagnosticAnalyzer.formatDouble1(it)}kg" },
                            m.bodyFatPct?.let { "体脂 ${DiagnosticAnalyzer.formatDouble1(it)}%" },
                            m.waistCm?.let { "腰围 ${DiagnosticAnalyzer.formatDouble1(it)}cm" },
                        ).joinToString(" · ")
                        Text(line, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkoutDetailContent(state: HealthDashboardUiState, workoutId: String?) {
    val workout: HubFitnessWorkout? = state.allWorkouts.find { it.id == workoutId } ?: state.allWorkouts.firstOrNull()?.takeIf { workoutId == null }
    val preview = state.workoutPreviews.find { it.workoutId == (workout?.id ?: workoutId) } ?: state.workoutPreviews.firstOrNull()?.takeIf { workout == null && workoutId == null }

    if (workout == null && preview == null) {
        LiquidGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 20.dp) {
            Text("暂无训练明细记录。", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }

    WorkoutSummaryCard(workout, preview)
    preview?.timeline?.let { WorkoutHeartChart(it) }

    if (workout != null && workout.exercises.isNotEmpty()) {
        val hasSetTimestamps = workout.exercises.any { ex ->
            ex.sets.any { it.done && ((it.completedAtMs ?: 0L) > 0L || (it.endedAtSec ?: 0L) > 0L) }
        }
        val hasSetReadings = preview?.setHeartRates?.values?.any { it.peakHr != null } == true
        val chart = preview?.timeline?.takeIf { it.samples.isNotEmpty() }
        GlassSectionTitle(
            title = "动作与组明细",
            subtitle = if (hasSetReadings) "${workout.exercises.size} 个动作 · 含单组心率" else "${workout.exercises.size} 个动作",
        )
        workout.exercises.forEach { ex ->
            LiquidGlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp, contentPadding = 16.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassPair {
                        Text(ex.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "${ex.sets.count { it.done }}/${ex.sets.size} 组",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val slices = remember(chart, ex) { chart?.slicesFor(ex).orEmpty() }
                    slices.forEach { WorkoutHeartChart(it, exercise = true) }
                    if (chart != null && hasSetTimestamps && slices.isEmpty() && ex.sets.any { it.done }) {
                        Text("该动作未记录组完成时间", style = MaterialTheme.typography.labelSmall)
                    }
                    ex.sets.forEachIndexed { setIndex, s ->
                        if (setIndex > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        WorkoutSetRow(s, hasSetTimestamps, preview?.setHeartRates?.get(s.setId)?.takeIf { chart != null })
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkoutSummaryCard(workout: HubFitnessWorkout?, preview: HubWorkoutHrPreview?) {
    LiquidGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = HealthPalette.HubEmerald, contentPadding = 20.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassMetricBadge(icon = AppIcons.FitnessCenter, color = HealthPalette.HubEmerald, size = 40.dp)
                Column {
                    Text(workout?.name ?: preview?.name ?: "训练记录", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "${workout?.date ?: preview?.date ?: ""} · 净时 ${preview?.durationMinutes ?: 0} 分钟",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cells = buildList {
                    val kg = workout?.totalVolumeKg ?: preview?.totalVolumeKg
                    add(Triple("总容量", kg?.let { "${DiagnosticAnalyzer.formatDouble1(it)} kg" } ?: "—", HealthPalette.HubEmerald))
                    add(Triple("正式组", "${preview?.workingSets ?: workout?.workingSets ?: 0} 组", HealthPalette.Spo2Cyan))
                    if (preview?.avgHr != null || preview?.maxHr != null) {
                        add(Triple("平均心率", "${preview.avgHr ?: "—"} bpm", HealthPalette.HeartRose))
                        add(Triple("峰值心率", "${preview.maxHr ?: "—"} bpm", HealthPalette.HeartRose))
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    maxItemsInEachRow = if (maxWidth < 180.dp * LocalDensity.current.fontScale) 1 else 2,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    cells.forEach { (label, value, color) ->
                        Box(Modifier.weight(1f)) { DetailStatBlock(label, value, color) }
                    }
                }
            }
            val note = workout?.sessionNote ?: preview?.sessionNote
            if (!note.isNullOrBlank()) {
                Text(note, style = MaterialTheme.typography.bodySmall, color = HealthPalette.HubEmerald.metricInk())
            }
        }
    }
}

@Composable
private fun WorkoutSetRow(s: HubExerciseSet, hasSetTimestamps: Boolean, heartRate: HubSetHeartRate?) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        GlassPair {
            Row(
                modifier = Modifier.padding(end = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("第 ${s.setNumber} 组", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.setType != "normal") {
                    val tag = when (s.setType) {
                        "warmup" -> "热身"
                        "drop" -> "递减"
                        "failure" -> "力竭"
                        else -> s.setType
                    }
                    LiquidGlassPill(selected = true, accentColor = HealthPalette.CaloriesAmber) {
                        Text(
                            tag,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = HealthPalette.CaloriesAmber.metricInk(),
                        )
                    }
                }
            }
            val metricStr = buildString {
                if (s.weightKg > 0) append("${DiagnosticAnalyzer.formatDouble1(s.weightKg)}\u00a0kg × ")
                if (s.durationSec != null) append("${s.durationSec}\u00a0秒")
                else append("${s.reps ?: 0}\u00a0次")
                s.rpe?.let { append(" · RPE\u00a0${DiagnosticAnalyzer.formatDouble1(it)}") }
            }
            Text(
                metricStr,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = if (s.done) FontWeight.SemiBold else FontWeight.Normal,
                color = if (s.done) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (s.done && hasSetTimestamps) {
            val at = s.completedAtMs?.div(1000L) ?: s.endedAtSec
            Text(at?.let { clockLabel(it,true) + " 完成" } ?: "完成时间缺失",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        heartRate?.let { hr ->
            val active = listOfNotNull(
                hr.avgHr?.let { "平均 ${DiagnosticAnalyzer.formatDouble1(it)}" },
                hr.peakHr?.let { "峰值 $it" },
            )
            val rest = listOfNotNull(
                hr.postRest60sHr?.let { "休息约 60 秒 $it" },
                hr.hrRecoveryDropBpm?.let { if (it >= 0) "回落 $it" else "上升 ${-it}" },
            )
            if (hr.peakHr == null) {
                Text("执行时段心率缺失", style = MaterialTheme.typography.labelSmall)
            }
            if (active.isNotEmpty()) Text(
                active.joinToString(" · ", postfix = "\u00a0bpm"),
                style = MaterialTheme.typography.labelMedium,
                color = HealthPalette.HeartRose.metricInk(),
            )
            if (rest.isNotEmpty()) {
                Text(
                    rest.joinToString(" · ", postfix = "\u00a0bpm"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (hr.peakHr != null) {
                Text("休息时段心率缺失", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private data class TrendBarItem(
    val label: String,
    val value: Float,
    val valueText: String,
    val highlighted: Boolean,
)

@Composable
private fun TrendBarGlassCard(
    bars: List<TrendBarItem>,
    barColor: Color,
) {
    val maxVal = (bars.maxOfOrNull { it.value } ?: 1f).coerceAtLeast(1f)
    val labelStep = when {
        bars.size > 20 -> 5
        bars.size > 10 -> 2
        else -> 1
    }
    LiquidGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = barColor, contentPadding = 16.dp) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val unit = if (bars.size <= 7) 47.dp else 24.dp
            val chartWidth = maxOf(maxWidth, unit * bars.size * LocalDensity.current.fontScale)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState(initial = Int.MAX_VALUE))
                    .width(chartWidth).height(148.dp),
                horizontalArrangement = Arrangement.spacedBy(if (bars.size > 14) 3.dp else 7.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                bars.forEachIndexed { idx, b ->
                    val frac = (b.value / maxVal).coerceIn(0f, 1f)
                    val showLabel = idx % labelStep == 0 || idx == bars.lastIndex || b.highlighted
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        if (b.valueText.isNotBlank()) {
                            Text(
                                text = b.valueText,
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = if (b.highlighted) barColor.metricInk() else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Clip,
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(if (bars.size > 14) 0.78f else 0.62f)
                                    .fillMaxHeight(frac)
                                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 3.dp, bottomEnd = 3.dp))
                                    .background(if (b.highlighted) barColor else barColor.copy(alpha = 0.34f)),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (showLabel) b.label else "",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (b.highlighted) FontWeight.Bold else FontWeight.Normal,
                            color = if (b.highlighted) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailStatBlock(label: String, value: String, color: Color) {
    Column(modifier = Modifier.padding(end = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = color.metricInk(),
        )
    }
}

private fun formatStepsDetail(steps: Int): String {
    val s = steps.toString()
    if (s.length <= 3) return s
    val sb = StringBuilder()
    var count = 0
    for (i in s.lastIndex downTo 0) {
        if (count > 0 && count % 3 == 0) sb.append(',')
        sb.append(s[i])
        count++
    }
    return sb.reverse().toString()
}

private fun formatShortNumber(n: Int): String =
    if (n >= 1000) "${DiagnosticAnalyzer.formatDouble1(n / 1000.0)}k" else n.toString()

private fun formatDurDetail(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return if (h > 0) "${h}小时${m}分" else "${m}分钟"
}
