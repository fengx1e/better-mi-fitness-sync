package com.bettermifitness.sync.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.bettermifitness.sync.ui.components.ActivityRingsCanvas
import com.bettermifitness.sync.ui.components.GlassMetricBadge
import com.bettermifitness.sync.ui.components.GlassSectionTitle
import com.bettermifitness.sync.ui.components.HealthPalette
import com.bettermifitness.sync.ui.components.HeartRateSparkline
import com.bettermifitness.sync.ui.components.LiquidGlassCard
import com.bettermifitness.sync.ui.components.LiquidGlassPill
import com.bettermifitness.sync.ui.components.ReadinessGaugeArc
import com.bettermifitness.sync.ui.components.SleepStageProportionBar
import com.bettermifitness.sync.ui.icons.AppIcon
import com.bettermifitness.sync.ui.icons.AppIcons
import kotlin.math.roundToInt

@Composable
fun HealthDashboardScreen(
    viewModel: HealthDashboardViewModel,
    onReLogin: (() -> Unit)?,
    bottomPadding: PaddingValues = PaddingValues(bottom = 104.dp),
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
            selectedDate = state.selectedDate,
            isSyncing = state.isSyncing,
            onSyncNow = if (onReLogin == null) viewModel::syncNow else null,
        )

        DateSelectorBar(
            selectedDate = state.selectedDate,
            onPrev = { viewModel.shiftDate(-1) },
            onNext = { viewModel.shiftDate(1) },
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
                        "本地记录仍可查看。请登录原来的小米账号以保留同步设置。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onReLogin,
                        enabled = !state.isSyncing,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = HealthPalette.StepsCoral),
                    ) { Text("重新登录小米账号") }
                }
            }
        } else if (!state.bannerMessage.isNullOrBlank()) {
            LiquidGlassCard(
                cornerRadius = 18.dp,
                accentColor = if (state.bannerIsError) MaterialTheme.colorScheme.error else HealthPalette.HubEmerald,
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
            if (onReLogin == null) {
                EmptyDayGlassCard(
                    selectedDate = state.selectedDate,
                    isSyncing = state.isSyncing,
                    cachedDays = state.localStats.healthDaysCount,
                    onSyncNow = viewModel::syncNow,
                )
            }
        } else {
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
            GlassSectionTitle(title = "体成分与围度", subtitle = "来自「来硬的」")
            BodyCompositionGlassCard(
                measurement = state.latestBodyMeasurement!!,
                onClick = { onOpenDetail(HealthDetailSection.BODY, null) },
            )
        }

        if (state.workoutPreviews.isNotEmpty()) {
            GlassSectionTitle(title = "训练与心率融合", subtitle = "力量明细 × 手表心率")
            WorkoutsFusionGlassCard(
                previews = state.workoutPreviews,
                onSelectWorkout = { id -> onOpenDetail(HealthDetailSection.WORKOUT, id) },
            )
        }

        // Calm single-line hub footer caption (no debug clutter on consumer overview)
        SiteQuickStatusStrip(
            daysCount = state.localStats.healthDaysCount,
            siteEnabled = state.siteStatus.enabled && state.siteStatus.hasUploadKey,
            onOpenSiteHub = onOpenSiteHub,
        )
    }
}

@Composable
private fun DashboardHeader(
    selectedDate: String,
    isSyncing: Boolean,
    onSyncNow: (() -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(
                text = "健康概览",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = formatChineseDateSubtitle(selectedDate),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (onSyncNow == null) return@Row
        LiquidGlassPill(
            selected = isSyncing,
            accentColor = HealthPalette.StepsCoral,
            onClick = if (isSyncing) null else onSyncNow,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isSyncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = HealthPalette.StepsCoral,
                    )
                    Text(
                        text = "同步中",
                        style = MaterialTheme.typography.labelLarge,
                        color = HealthPalette.StepsCoral,
                    )
                } else {
                    AppIcon(
                        icon = AppIcons.Sync,
                        contentDescription = "同步",
                        tint = HealthPalette.StepsCoral,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "同步",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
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
) {
    LiquidGlassCard(
        cornerRadius = 20.dp,
        contentPadding = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onPrev)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    "‹ 前一天",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = dateBadgeLabel(selectedDate),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onNext)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    "后一天 ›",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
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
                colors = ButtonDefaults.buttonColors(containerColor = HealthPalette.StepsCoral),
                modifier = Modifier.fillMaxWidth().height(48.dp),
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
                LiquidGlassPill(selected = true, accentColor = HealthPalette.StepsCoral) {
                    Text(
                        text = "$pct%",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = HealthPalette.StepsCoral,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                ActivityRingsCanvas(
                    stepsProgress = steps / 8000f,
                    caloriesProgress = (kcal / 500.0).toFloat(),
                    distanceProgress = (distKm / 5.0).toFloat(),
                    modifier = Modifier.size(116.dp),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RingLegendStat(
                        dotColor = HealthPalette.StepsCoral,
                        label = "步数",
                        value = formatSteps(steps),
                        unit = "步",
                        highlight = true,
                    )
                    RingLegendStat(
                        dotColor = HealthPalette.CaloriesAmber,
                        label = "活动热量",
                        value = DiagnosticAnalyzer.formatDouble1(kcal),
                        unit = "kcal",
                    )
                    RingLegendStat(
                        dotColor = HealthPalette.DistanceMint,
                        label = "步行距离",
                        value = DiagnosticAnalyzer.formatDouble2(distKm),
                        unit = "km",
                    )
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
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
                        color = HealthPalette.SleepIndigo,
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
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
    val values = hr?.samples?.mapNotNull { it.getOrNull(1)?.toInt() }.orEmpty()

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = HealthPalette.HeartRose,
        onClick = onClick,
        contentPadding = 18.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GlassMetricBadge(icon = AppIcons.MonitorHeart, color = HealthPalette.HeartRose)
                    Column {
                        Text("全天心率", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            if (hr != null && hr.count > 0) "共 ${hr.count} 个采样点" else "暂无心率采样",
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
                            color = HealthPalette.HeartRose,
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

            if (values.size >= 2) {
                HeartRateSparkline(
                    values = values,
                    modifier = Modifier.fillMaxWidth().height(68.dp),
                )
            }

            if (hr != null && hr.min != null && hr.max != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("最低 ${hr.min} bpm", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("均值 ${hr.avg ?: "--"} bpm", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text("峰值 ${hr.max} bpm", style = MaterialTheme.typography.labelMedium, color = HealthPalette.HeartRose)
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
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MiniVitalGlassCard(
                modifier = Modifier.weight(1f),
                icon = AppIcons.Favorite,
                color = HealthPalette.HeartSoft,
                title = "静息心率",
                value = day.restingHeartRateBpm?.toString() ?: "--",
                unit = "bpm",
                footnote = avgRhr7d?.let { "7日均值 $it bpm" } ?: "晨起静息评估",
                onClick = onOpenVitals,
            )
            MiniVitalGlassCard(
                modifier = Modifier.weight(1f),
                icon = AppIcons.Bloodtype,
                color = HealthPalette.Spo2Cyan,
                title = "血氧饱和度",
                value = day.spo2Avg?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "--",
                unit = "%",
                footnote = day.spo2Min?.let { "最低 $it% · ${day.spo2Samples ?: 0}次" } ?: "全天监测",
                onClick = onOpenVitals,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MiniVitalGlassCard(
                modifier = Modifier.weight(1f),
                icon = AppIcons.MonitorWeight,
                color = HealthPalette.WeightViolet,
                title = "体重",
                value = day.weightKg?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "--",
                unit = "kg",
                footnote = "公制记录",
                onClick = onOpenBody,
            )
            MiniVitalGlassCard(
                modifier = Modifier.weight(1f),
                icon = AppIcons.MonitorHeart,
                color = HealthPalette.HubEmerald,
                title = "夜间 HRV",
                value = day.hrvAvgMs?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "--",
                unit = "ms",
                footnote = "自主神经恢复",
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
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    ReadinessGaugeArc(
                        score = readiness.score,
                        accentColor = accent,
                        modifier = Modifier.size(92.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "今日状态",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            LiquidGlassPill(selected = true, accentColor = accent) {
                                Text(
                                    text = readiness.label,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = accent,
                                )
                            }
                        }
                        Text(
                            text = readiness.advice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                AppIcon(
                    icon = AppIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReadinessMiniChip("睡眠", readiness.sleepScore, HealthPalette.SleepIndigo, Modifier.weight(1f))
                ReadinessMiniChip("静息心率", readiness.rhrScore, HealthPalette.HeartRose, Modifier.weight(1f))
                ReadinessMiniChip("恢复", readiness.recoveryScore, HealthPalette.Spo2Cyan, Modifier.weight(1f))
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
                                append("今日排程 · ${scheduledPlan.name}")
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
                            color = HealthPalette.HubEmerald,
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
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.08f))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = "$score 分",
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = color,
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
                        color = HealthPalette.HubEmerald,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassMetricBadge(icon = AppIcons.MonitorWeight, color = HealthPalette.WeightViolet)
                    Column {
                        Text("身体成分与围度", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "最近记录 ${measurement.date}",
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
                        color = HealthPalette.WeightViolet,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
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
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color)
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
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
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
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "${w.avgHr} bpm",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = HealthPalette.HeartRose,
                                )
                                Text(
                                    text = "峰值 ${w.maxHr ?: "--"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            Text("暂无运动心率", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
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
                            color = HealthPalette.HubEmerald,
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
                    text = if (siteEnabled) "私有健康中枢已连接" else "连接私有健康中枢",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (siteEnabled) HealthPalette.HubEmerald else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "本地主库已缓存 $daysCount 天 · 点击管理双向同步",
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
    return if (h > 0) "${h}小时${m}分" else "${m}分钟"
}

private fun dateBadgeLabel(dateStr: String): String {
    val today = DiagnosticPlatform.currentLocalDate()
    val yesterday = DiagnosticPlatform.shiftLocalDate(today, -1)
    return when (dateStr) {
        today -> "$dateStr · 今天"
        yesterday -> "$dateStr · 昨天"
        else -> dateStr
    }
}

private fun formatChineseDateSubtitle(dateStr: String): String = dateStr
