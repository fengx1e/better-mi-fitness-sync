package com.bettermifitness.sync.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import com.bettermifitness.sync.ui.components.SleepStageProportionBar
import com.bettermifitness.sync.ui.icons.AppIcon
import com.bettermifitness.sync.ui.icons.AppIcons
import kotlin.math.roundToInt

@Composable
fun HealthDashboardScreen(
    viewModel: HealthDashboardViewModel,
    bottomPadding: PaddingValues = PaddingValues(bottom = 104.dp),
    onOpenSiteHub: () -> Unit,
    onOpenDetailedCompare: () -> Unit,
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
            onSyncNow = viewModel::syncNow,
        )

        DateSelectorBar(
            selectedDate = state.selectedDate,
            availableDates = state.availableDates,
            onPrev = { viewModel.shiftDate(-1) },
            onNext = { viewModel.shiftDate(1) },
            onSelect = viewModel::selectDate,
        )

        if (!state.bannerMessage.isNullOrBlank()) {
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

        if (state.scheduledPlan != null) {
            ScheduledPlanGlassCard(
                plan = state.scheduledPlan!!,
                gymName = state.activeGymName,
                onOpenSiteHub = onOpenSiteHub,
            )
        }

        val day = state.dayRecord
        if (day == null) {
            EmptyDayGlassCard(
                selectedDate = state.selectedDate,
                isSyncing = state.isSyncing,
                cachedDays = state.localStats.healthDaysCount,
                onSyncNow = viewModel::syncNow,
            )
        } else {
            ActivityHeroGlassCard(
                day = day,
                avgSteps7d = state.avgSteps7d,
            )

            SleepGlassCard(
                day = day,
                avgSleepMin7d = state.avgSleepMin7d,
            )

            GlassSectionTitle(title = "体征与恢复", subtitle = "小米手表 · UTC+8")

            HeartRateHeroGlassCard(day = day)

            VitalSignsGrid(
                day = day,
                avgRhr7d = state.avgRhr7d,
            )
        }

        if (state.latestBodyMeasurement != null) {
            GlassSectionTitle(title = "体成分与围度", subtitle = "来自「来硬的」同步")
            BodyCompositionGlassCard(measurement = state.latestBodyMeasurement!!)
        }

        if (state.workoutPreviews.isNotEmpty()) {
            GlassSectionTitle(title = "训练与心率融合", subtitle = "来硬的力量明细 × 小米手表心率")
            WorkoutsFusionGlassCard(
                previews = state.workoutPreviews,
                onOpenSiteHub = onOpenSiteHub,
            )
        }

        // Subtle footer pill for deep comparison / site status
        SiteQuickStatusStrip(
            daysCount = state.localStats.healthDaysCount,
            siteEnabled = state.siteStatus.enabled && state.siteStatus.hasUploadKey,
            onOpenSiteHub = onOpenSiteHub,
            onOpenDetailedCompare = onOpenDetailedCompare,
        )
    }
}

@Composable
private fun DashboardHeader(
    selectedDate: String,
    isSyncing: Boolean,
    onSyncNow: () -> Unit,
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
    availableDates: List<String>,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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

        if (availableDates.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                availableDates.take(7).forEach { date ->
                    val active = date == selectedDate
                    LiquidGlassPill(
                        selected = active,
                        accentColor = MaterialTheme.colorScheme.primary,
                        onClick = { onSelect(date) },
                    ) {
                        Text(
                            text = date.removePrefix("2026-").removePrefix("2025-"),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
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
                text = "点击下方按钮从小米运动健康云端同步最新数据，将自动融合多设备步数、睡眠分期与逐分钟心率。",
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
) {
    val steps = day.steps ?: 0
    val kcal = day.activeCaloriesKcal ?: 0.0
    val distMeters = day.distanceMeters ?: 0.0
    val distKm = distMeters / 1000.0

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = HealthPalette.StepsCoral,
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
) {
    val sleep = day.sleep
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = HealthPalette.SleepIndigo,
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
private fun HeartRateHeroGlassCard(day: HubDayRecord) {
    val hr = day.heartRate
    val values = hr?.samples?.mapNotNull { it.getOrNull(1)?.toInt() }.orEmpty()

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = HealthPalette.HeartRose,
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
            )
            MiniVitalGlassCard(
                modifier = Modifier.weight(1f),
                icon = AppIcons.Bloodtype,
                color = HealthPalette.Spo2Cyan,
                title = "血氧饱和度",
                value = day.spo2Avg?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "--",
                unit = "%",
                footnote = day.spo2Min?.let { "最低 $it% · ${day.spo2Samples ?: 0}次" } ?: "全天监测",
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
            )
            MiniVitalGlassCard(
                modifier = Modifier.weight(1f),
                icon = AppIcons.MonitorHeart,
                color = HealthPalette.HubEmerald,
                title = "夜间 HRV",
                value = day.hrvAvgMs?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "--",
                unit = "ms",
                footnote = "自主神经恢复",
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
) {
    LiquidGlassCard(
        modifier = modifier,
        cornerRadius = 22.dp,
        accentColor = color,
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
private fun BodyCompositionGlassCard(measurement: HubBodyMeasurement) {
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = HealthPalette.WeightViolet,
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
    onOpenSiteHub: () -> Unit,
) {
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = HealthPalette.HubEmerald,
        onClick = onOpenSiteHub,
        contentPadding = 18.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            previews.take(4).forEachIndexed { idx, w ->
                if (idx > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
    onOpenDetailedCompare: () -> Unit,
) {
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        contentPadding = 14.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).clickable(onClick = onOpenSiteHub)) {
                Text(
                    text = if (siteEnabled) "ChatGPT 私有健康中枢已连接" else "配置 ChatGPT 私有健康中枢",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (siteEnabled) HealthPalette.HubEmerald else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "本地主库已缓存 $daysCount 天 · 点击管理同步与融合",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            LiquidGlassPill(onClick = onOpenDetailedCompare) {
                Text(
                    text = "云端对照",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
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

private fun formatChineseDateSubtitle(dateStr: String): String =
    "北京时间 (UTC+8) · $dateStr"
