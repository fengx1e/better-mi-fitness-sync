package com.bettermifitness.sync.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bettermifitness.sync.diagnostic.DiagnosticAnalyzer
import com.bettermifitness.sync.diagnostic.DiagnosticPlatform
import com.bettermifitness.sync.hub.HubBodyMeasurement
import com.bettermifitness.sync.hub.HubDayRecord
import com.bettermifitness.sync.hub.HubTrainingPlan
import com.bettermifitness.sync.hub.HubWorkoutHrPreview
import com.bettermifitness.sync.hub.configured
import com.bettermifitness.sync.ui.components.ActivityRingsCanvas
import com.bettermifitness.sync.ui.components.GlassMetricBadge
import com.bettermifitness.sync.ui.components.GlassPair
import com.bettermifitness.sync.ui.components.GlassSectionTitle
import com.bettermifitness.sync.ui.components.HealthPalette
import com.bettermifitness.sync.ui.components.HeartRateSparkline
import com.bettermifitness.sync.ui.components.HubHeading
import com.bettermifitness.sync.ui.components.LiquidGlassCard
import com.bettermifitness.sync.ui.components.LiquidGlassPill
import com.bettermifitness.sync.ui.components.ReadinessGaugeArc
import com.bettermifitness.sync.ui.components.SleepStageProportionBar
import com.bettermifitness.sync.ui.components.metricInk
import com.bettermifitness.sync.ui.icons.AppIcon
import com.bettermifitness.sync.ui.icons.AppIcons
import kotlin.math.roundToInt

@Composable
fun HealthDashboardScreen(
    viewModel: HealthDashboardViewModel,
    onReLogin: (() -> Unit)?,
    bottomPadding: PaddingValues = PaddingValues(bottom = 12.dp),
    onOpenSiteHub: () -> Unit,
    onOpenDetailedCompare: () -> Unit,
    onOpenDetail: (section: String, itemId: String?) -> Unit = { _, _ -> },
) {
    val state by viewModel.uiState.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.reloadFromLocalStore(keepSelectedIfAvailable = true)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = 12.dp)
            .padding(bottomPadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        DashboardHeader(
            isSyncing = state.isSyncing,
            onSyncNow = if (onReLogin == null) viewModel::syncNow else null,
        )

        DateSelectorBar(
            selectedDate = state.selectedDate,
            onPrev = { viewModel.shiftDate(-1) },
            onNext = { viewModel.shiftDate(1) },
            latest = state.availableDates.firstOrNull(),
            onJump = viewModel::selectDate,
        )

        if (onReLogin != null) {
            LiquidGlassCard(
                modifier = Modifier.fillMaxWidth(),
                accentColor = HealthPalette.StepsCoral,
                cornerRadius = 18.dp,
                contentPadding = 16.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("小米账号需要重新登录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "本地记录仍可查看。用原账号登录可保留同步设置。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onReLogin,
                        enabled = !state.isSyncing,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("重新登录小米账号") }
                }
            }
        } else if (!state.bannerMessage.isNullOrBlank()) {
            LiquidGlassCard(
                cornerRadius = 18.dp,
                accentColor = if (state.bannerIsError) MaterialTheme.colorScheme.error else HealthPalette.HubEmerald.metricInk(),
                contentPadding = 12.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = state.bannerMessage!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.bannerIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        val day = state.dayRecord
        if (day == null) {
            if (state.scheduledPlan != null) {
                ScheduledPlanGlassCard(
                    plan = state.scheduledPlan!!,
                    gymName = state.activeGymName,
                    onOpenSiteHub = onOpenSiteHub,
                )
            }
            if (onReLogin != null) {
                Text("所选日期暂无小米健康记录", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium)
            } else {
                EmptyDayGlassCard(
                    selectedDate = state.selectedDate,
                    isSyncing = state.isSyncing,
                    cachedDays = state.localStats.healthDaysCount,
                    onSyncNow = viewModel::syncNow,
                )
            }
        } else {
            if (state.readiness == null) {
                state.scheduledPlan?.let { ScheduledPlanGlassCard(it, state.activeGymName, onOpenSiteHub) }
            }
            state.readiness?.let { readiness ->
                ReadinessHeroGlassCard(
                    readiness = readiness,
                    scheduledPlan = state.scheduledPlan,
                    gymName = state.activeGymName,
                    onClick = { onOpenDetail(HealthDetailSection.READINESS, null) },
                )
            }

            ActivityHeroGlassCard(
                day = day,
                avgSteps7d = state.avgSteps7d,
                onClick = { onOpenDetail(HealthDetailSection.ACTIVITY, null) },
            )

            SleepGlassCard(
                day = day,
                avgSleepMin7d = state.avgSleepMin7d,
                onClick = { onOpenDetail(HealthDetailSection.SLEEP, null) },
            )

            GlassSectionTitle(title = "体征与恢复", subtitle = "小米手表")

            HeartRateHeroGlassCard(
                day = day,
                onClick = { onOpenDetail(HealthDetailSection.VITALS, null) },
            )

            VitalSignsGrid(
                day = day,
                avgRhr7d = state.avgRhr7d,
                onOpenVitals = { onOpenDetail(HealthDetailSection.VITALS, null) },
                onOpenBody = { onOpenDetail(HealthDetailSection.BODY, null) },
            )
        }

        if (state.latestBodyMeasurement != null) {
            BodyCompositionGlassCard(
                measurement = state.latestBodyMeasurement!!,
                onClick = { onOpenDetail(HealthDetailSection.BODY, null) },
            )
        }

        val workouts = state.workoutPreviews.filter { it.date <= state.selectedDate }
        if (workouts.isNotEmpty()) {
            GlassSectionTitle(title = "最近训练", subtitle = "来自「来硬的」")
            WorkoutsFusionGlassCard(
                previews = workouts,
                onSelectWorkout = { id -> onOpenDetail(HealthDetailSection.WORKOUT, id) },
            )
        }

        // Calm single-line hub footer caption (no debug clutter on consumer overview)
        SiteQuickStatusStrip(
            daysCount = state.localStats.healthDaysCount,
            siteEnabled = state.siteStatus.configured,
            onOpenSiteHub = onOpenSiteHub,
        )
    }
}

@Composable
private fun DashboardHeader(isSyncing: Boolean, onSyncNow: (() -> Unit)?) {
    HubHeading("健康概览") {
        if (onSyncNow != null) {
            LiquidGlassPill(
                selected = isSyncing,
                accentColor = HealthPalette.StepsCoral,
                onClick = if (isSyncing) null else onSyncNow,
            ) {
                Row(
                    modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isSyncing) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        AppIcon(AppIcons.Sync, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp))
                    }
                    Text(if (isSyncing) "同步中" else "同步", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun DateSelectorBar(
    selectedDate: String,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    latest: String?,
    onJump: (String) -> Unit,
) {
    val today = DiagnosticPlatform.currentLocalDate()
    val isToday = selectedDate == today
    val target = if (isToday) latest?.takeIf { it != today } else today
    LiquidGlassCard(cornerRadius = 20.dp, contentPadding = 4.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onPrev) {
                AppIcon(AppIcons.ChevronRight, contentDescription = "前一天", modifier = Modifier.rotate(180f))
            }
            Column(
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .clickable(enabled = target != null) { target?.let(onJump) }.padding(vertical = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    selectedDate,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    when {
                        !isToday -> "回到今天"
                        target != null -> "查看最近记录"
                        else -> "今天"
                    },
                    color = if (target != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            IconButton(onClick = onNext) {
                AppIcon(AppIcons.ChevronRight, contentDescription = "后一天")
            }
        }
    }
}

@Composable
private fun EmptyDayGlassCard(
    selectedDate: String,
    isSyncing: Boolean,
    cachedDays: Int,
    onSyncNow: () -> Unit,
) {
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = HealthPalette.StepsCoral,
        contentPadding = 22.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassMetricBadge(icon = AppIcons.DirectionsWalk, color = HealthPalette.StepsCoral, size = 52.dp)
            Text(
                text = if (cachedDays == 0) "开始同步您的健康数据" else "$selectedDate 暂无缓存记录",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "点击下方按钮从小米运动健康云端同步最新数据，将自动融合多设备步数、睡眠分期与心率采样。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onSyncNow,
                enabled = !isSyncing,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(if (isSyncing) "正在同步小米云端..." else "立即同步健康数据", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ActivityHeroGlassCard(
    day: HubDayRecord,
    avgSteps7d: Int?,
    onClick: () -> Unit,
) {
    val steps = day.steps ?: 0
    val kcal = day.activeCaloriesKcal ?: 0.0
    val distMeters = day.distanceMeters ?: 0.0
    val distKm = distMeters / 1000.0

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = HealthPalette.StepsCoral,
        onClick = onClick,
        contentPadding = 20.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            GlassPair {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GlassMetricBadge(icon = AppIcons.DirectionsWalk, color = HealthPalette.StepsCoral)
                    Column {
                        Text("日常活动", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            if (avgSteps7d != null) "7日均值 ${formatSteps(avgSteps7d)} 步" else "手表与手机融合步数",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val pct = ((steps / 8000f) * 100f).roundToInt().coerceAtLeast(0)
                if (day.steps != null) LiquidGlassPill(selected = true, accentColor = HealthPalette.StepsCoral) {
                    Text(
                        text = "$pct%",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = HealthPalette.StepsCoral.metricInk(),
                    )
                }
            }

            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stacked = maxWidth < 305.dp * LocalDensity.current.fontScale
                val rings: @Composable () -> Unit = {
                    ActivityRingsCanvas(
                        stepsProgress = steps / 8000f,
                        caloriesProgress = (kcal / 500.0).toFloat(),
                        distanceProgress = (distKm / 5.0).toFloat(),
                        modifier = Modifier.size(116.dp),
                    )
                }
                val legend: @Composable () -> Unit = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RingLegendStat(
                            dotColor = HealthPalette.StepsCoral,
                            label = "步数",
                            value = day.steps?.let { formatSteps(it) } ?: "—",
                            unit = "步",
                            highlight = true,
                        )
                        RingLegendStat(
                            dotColor = HealthPalette.CaloriesAmber,
                            label = "活动热量",
                            value = day.activeCaloriesKcal?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "—",
                            unit = "kcal",
                        )
                        RingLegendStat(
                            dotColor = HealthPalette.DistanceMint,
                            label = "步行距离",
                            value = day.distanceMeters?.let { DiagnosticAnalyzer.formatDouble2(it / 1000) } ?: "—",
                            unit = "km",
                        )
                    }
                }
                if (stacked) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rings()
                        legend()
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        rings()
                        Box(Modifier.weight(1f)) { legend() }
                    }
                }
            }
        }
    }
}

@Composable
private fun RingLegendStat(
    dotColor: Color,
    label: String,
    value: String,
    unit: String,
    highlight: Boolean = false,
) {
    GlassPair {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = value,
                fontSize = if (highlight) 22.sp else 17.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = unit,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
    }
}

@Composable
private fun SleepGlassCard(
    day: HubDayRecord,
    avgSleepMin7d: Int?,
    onClick: () -> Unit,
) {
    val sleep = day.sleep
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = HealthPalette.SleepIndigo,
        onClick = onClick,
        contentPadding = 20.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            GlassPair {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GlassMetricBadge(icon = AppIcons.Bedtime, color = HealthPalette.SleepIndigo)
                    Column {
                        Text("睡眠分期", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            if (sleep != null) {
                                "${DiagnosticPlatform.formatEpochTimeOnly(sleep.startEpochSec).take(5)} → " +
                                    DiagnosticPlatform.formatEpochTimeOnly(sleep.endEpochSec).take(5)
                            } else {
                                "暂无当日睡眠记录"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (sleep != null) {
                    Text(
                        text = formatDurationZh(sleep.totalMinutes),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = HealthPalette.SleepIndigo.metricInk(),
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

                GlassPair {
                    SleepStageStat("深睡", sleep.deepMinutes, HealthPalette.SleepDeep)
                    SleepStageStat("浅睡", sleep.lightMinutes, HealthPalette.SleepLight)
                    SleepStageStat("REM", sleep.remMinutes, HealthPalette.SleepRem)
                    SleepStageStat("清醒", sleep.awakeMinutes, HealthPalette.SleepAwake)
                }

                if (avgSleepMin7d != null) {
                    Text(
                        text = "近 7 日平均睡眠 ${formatDurationZh(avgSleepMin7d)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SleepStageStat(label: String, minutes: Int, color: Color) {
    Column(horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(color))
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            text = "${minutes}分",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun HeartRateHeroGlassCard(
    day: HubDayRecord,
    onClick: () -> Unit,
) {
    val hr = day.heartRate
    val timeline = remember(hr) { hr.dailyTimeline() }

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = HealthPalette.HeartRose,
        onClick = onClick,
        contentPadding = 18.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassPair {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GlassMetricBadge(icon = AppIcons.MonitorHeart, color = HealthPalette.HeartRose)
                    Column {
                        Text("全天平均心率", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            if (hr != null && hr.count > 0) "${hr.count} 个采样点" else "暂无心率采样",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (hr?.avg != null) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "${hr.avg}",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = HealthPalette.HeartRose.metricInk(),
                        )
                        Text(
                            "bpm",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }
                }
            }

            if (timeline != null) {
                HeartRateSparkline(
                    timeline = timeline,
                    modifier = Modifier.fillMaxWidth().height(68.dp),
                )
            }

            if (hr != null && hr.min != null && hr.max != null) {
                GlassPair {
                    Text("最低 ${hr.min} bpm", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("峰值 ${hr.max} bpm", style = MaterialTheme.typography.labelMedium, color = HealthPalette.HeartRose.metricInk())
                }
            }
        }
    }
}

@Composable
private fun VitalSignsGrid(
    day: HubDayRecord,
    avgRhr7d: Int?,
    onOpenVitals: () -> Unit,
    onOpenBody: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 330.dp * LocalDensity.current.fontScale) 1 else 2
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            maxItemsInEachRow = columns,
        ) {
            MiniVitalGlassCard(
                modifier = Modifier.weight(1f),
                icon = AppIcons.Favorite,
                color = HealthPalette.HeartSoft,
                title = "静息心率",
                value = day.restingHeartRateBpm?.toString() ?: "--",
                unit = "bpm",
                footnote = avgRhr7d?.let { "7日均值 $it bpm" } ?: "近 7 日记录不足",
                onClick = onOpenVitals,
            )
            MiniVitalGlassCard(
                modifier = Modifier.weight(1f),
                icon = AppIcons.Bloodtype,
                color = HealthPalette.Spo2Cyan,
                title = "血氧饱和度",
                value = day.spo2Avg?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "--",
                unit = "%",
                footnote = day.spo2Min?.let { "最低 $it%" + (day.spo2Samples?.takeIf { n -> n > 0 }?.let { n -> " · ${n}次" } ?: "") } ?: "全天监测",
                onClick = onOpenVitals,
            )
            MiniVitalGlassCard(
                modifier = Modifier.weight(1f),
                icon = AppIcons.MonitorWeight,
                color = HealthPalette.WeightViolet,
                title = "体重",
                value = day.weightKg?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "--",
                unit = "kg",
                footnote = "小米运动健康",
                onClick = onOpenBody,
            )
            MiniVitalGlassCard(
                modifier = Modifier.weight(1f),
                icon = AppIcons.MonitorHeart,
                color = HealthPalette.HubEmerald,
                title = "心率变异性",
                value = day.hrvAvgMs?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "--",
                unit = "ms",
                footnote = "HRV 均值",
                onClick = onOpenVitals,
            )
        }
    }
}

@Composable
private fun MiniVitalGlassCard(
    modifier: Modifier = Modifier,
    icon: org.jetbrains.compose.resources.DrawableResource,
    color: Color,
    title: String,
    value: String,
    unit: String,
    footnote: String,
    onClick: () -> Unit = {},
) {
    LiquidGlassCard(
        modifier = modifier,
        cornerRadius = 22.dp,
        accentColor = color,
        onClick = onClick,
        contentPadding = 16.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassMetricBadge(icon = icon, color = color, size = 30.dp)
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = value,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = unit,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
            Text(
                text = footnote,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ReadinessHeroGlassCard(
    readiness: ReadinessSummary,
    scheduledPlan: HubTrainingPlan?,
    gymName: String?,
    onClick: () -> Unit,
) {
    val accent = when {
        readiness.score >= 80 -> HealthPalette.HubEmerald
        readiness.score >= 65 -> HealthPalette.CaloriesAmber
        else -> HealthPalette.HeartRose
    }
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = accent,
        onClick = onClick,
        contentPadding = 20.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val largeText = LocalDensity.current.fontScale > 1.5f
                ReadinessGaugeArc(
                    score = readiness.score, accentColor = accent,
                    modifier = Modifier.size(if (largeText) 110.dp else 86.dp),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("恢复参考", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(readiness.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
                if (!largeText) AppIcon(AppIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Text(
                text = readiness.advice,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact = maxWidth < 300.dp * LocalDensity.current.fontScale
                val colors = listOfNotNull(
                    HealthPalette.SleepIndigo, HealthPalette.HeartRose,
                    HealthPalette.Spo2Cyan.takeIf { readiness.recoveryScore != null },
                    HealthPalette.HubEmerald.takeIf { readiness.activityScore != null },
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    maxItemsInEachRow = if (compact) 2 else 4,
                ) {
                    readiness.factors.forEachIndexed { i, factor ->
                        ReadinessMiniChip(factor.title, factor.score, colors[i], Modifier.weight(1f))
                    }
                }
            }

            if (scheduledPlan != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GlassMetricBadge(icon = AppIcons.FitnessCenter, color = HealthPalette.HubEmerald, size = 26.dp)
                        Text(
                            text = buildString {
                                append("当日排程 · ${scheduledPlan.name}")
                                if (scheduledPlan.moveCount > 0) append(" · ${scheduledPlan.moveCount} 个动作")
                                if (!gymName.isNullOrBlank()) append(" · $gymName")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (scheduledPlan.hasCycle) {
                        Text(
                            text = "周期",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = HealthPalette.HubEmerald.metricInk(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadinessMiniChip(
    label: String,
    score: Int,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .widthIn(min = 64.dp * LocalDensity.current.fontScale)
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.08f))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = "$score 分",
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = color.metricInk(),
        )
    }
}

@Composable
private fun ScheduledPlanGlassCard(
    plan: HubTrainingPlan,
    gymName: String?,
    onOpenSiteHub: () -> Unit,
) {
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 22.dp,
        accentColor = HealthPalette.HubEmerald,
        onClick = onOpenSiteHub,
        contentPadding = 16.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassMetricBadge(icon = AppIcons.FitnessCenter, color = HealthPalette.HubEmerald, size = 38.dp)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "当日排程 · ${plan.name}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val movePreview = plan.moveNames.take(3).joinToString(" · ")
                    val subtitle = buildString {
                        append("${plan.moveCount} 个动作")
                        if (!gymName.isNullOrBlank()) append(" · $gymName")
                        if (movePreview.isNotBlank()) append(" · $movePreview")
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (plan.hasCycle) {
                LiquidGlassPill(selected = true, accentColor = HealthPalette.HubEmerald) {
                    Text(
                        text = "周期",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = HealthPalette.HubEmerald.metricInk(),
                    )
                }
            }
        }
    }
}

@Composable
private fun BodyCompositionGlassCard(
    measurement: HubBodyMeasurement,
    onClick: () -> Unit,
) {
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = HealthPalette.WeightViolet,
        onClick = onClick,
        contentPadding = 18.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassPair {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassMetricBadge(icon = AppIcons.MonitorWeight, color = HealthPalette.WeightViolet)
                    Column {
                        Text("身体成分与围度", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "${measurement.date} · 来硬的",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                measurement.weightKg?.let { w ->
                    Text(
                        text = "${DiagnosticAnalyzer.formatDouble1(w)} kg",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = HealthPalette.WeightViolet.metricInk(),
                    )
                }
            }

            GlassPair {
                BodyMetricPill("体脂率", measurement.bodyFatPct?.let { "${DiagnosticAnalyzer.formatDouble1(it)}%" } ?: "--", HealthPalette.CaloriesAmber)
                BodyMetricPill("骨骼肌", measurement.skeletalMuscleKg?.let { "${DiagnosticAnalyzer.formatDouble1(it)}kg" } ?: "--", HealthPalette.HubEmerald)
                BodyMetricPill("腰围", measurement.waistCm?.let { "${DiagnosticAnalyzer.formatDouble1(it)}cm" } ?: "--", HealthPalette.Spo2Cyan)
            }

            val circumferences = listOfNotNull(
                measurement.chestCm?.let { "胸围 ${DiagnosticAnalyzer.formatDouble1(it)}" },
                measurement.hipCm?.let { "臀围 ${DiagnosticAnalyzer.formatDouble1(it)}" },
                measurement.armCm?.let { "臂围 ${DiagnosticAnalyzer.formatDouble1(it)}" },
                measurement.thighCm?.let { "大腿 ${DiagnosticAnalyzer.formatDouble1(it)}" },
            )
            if (circumferences.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                Text(
                    text = circumferences.joinToString(" cm · ") + " cm",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BodyMetricPill(label: String, value: String, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color.metricInk())
    }
}

@Composable
private fun WorkoutsFusionGlassCard(
    previews: List<HubWorkoutHrPreview>,
    onSelectWorkout: (String) -> Unit,
) {
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = HealthPalette.HubEmerald,
        contentPadding = 18.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            previews.take(4).forEachIndexed { idx, w ->
                if (idx > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectWorkout(w.workoutId) },
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        GlassMetricBadge(icon = AppIcons.FitnessCenter, color = HealthPalette.HubEmerald, size = 34.dp)
                        Column {
                            Text(
                                text = w.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val meta = buildString {
                                append("${w.date} · ${w.durationMinutes}分钟")
                                if (w.workingSets > 0) append(" · ${w.workingSets}组")
                                if (w.totalVolumeKg > 0) append(" · ${DiagnosticAnalyzer.formatDouble1(w.totalVolumeKg)}kg")
                            }
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (w.avgHr != null) {
                        GlassPair {
                            Text(
                                "均值 ${w.avgHr}\u00a0bpm", style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold, color = HealthPalette.HeartRose.metricInk(),
                            )
                            w.maxHr?.let {
                                Text("峰值 $it\u00a0bpm", style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        Text("暂无运动心率", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (w.exerciseSummaries.isNotEmpty()) {
                        Text(
                            text = w.exerciseSummaries.take(3).joinToString("  |  "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!w.sessionNote.isNullOrBlank()) {
                        Text(
                            text = "备注：${w.sessionNote}",
                            style = MaterialTheme.typography.labelSmall,
                            color = HealthPalette.HubEmerald.metricInk(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SiteQuickStatusStrip(
    daysCount: Int,
    siteEnabled: Boolean,
    onOpenSiteHub: () -> Unit,
) {
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        onClick = onOpenSiteHub,
        contentPadding = 14.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (siteEnabled) "私有站点已配置" else "导入备份与站点设置",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (siteEnabled) HealthPalette.HubEmerald else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "本地已有 $daysCount 天健康记录",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AppIcon(
                icon = AppIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

private fun formatSteps(steps: Int): String {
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

private fun formatDurationZh(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "${m}分钟"
        m == 0 -> "${h}小时"
        else -> "${h}小时${m}分"
    }
}
