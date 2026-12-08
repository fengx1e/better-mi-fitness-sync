package com.bettermifitness.sync.ui.viewer

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bettermifitness.sync.diagnostic.DailyDiagnosticSnapshot
import com.bettermifitness.sync.diagnostic.DiagnosticAnalyzer
import com.bettermifitness.sync.diagnostic.DiagnosticPlatform
import com.bettermifitness.sync.diagnostic.HcMetricReadback
import com.bettermifitness.sync.diagnostic.MetricComparisonRow
import com.bettermifitness.sync.theme.BrandSpacing
import com.bettermifitness.sync.ui.icons.AppIcon
import com.bettermifitness.sync.ui.icons.AppIcons
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthDataViewerScreen(
    viewModel: HealthDataViewerViewModel,
    onBack: () -> Unit,
    onOpenDebug: (String) -> Unit,
) {
    val state by viewModel.uiState.collectAsState()

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("健康数据查看", fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        AppIcon(AppIcons.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = { onOpenDebug(state.selectedDate) }) {
                        Text("Debug")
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
                .padding(horizontal = BrandSpacing.ScreenHorizontal, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Date Selector Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(onClick = { viewModel.shiftDate(-1) }, enabled = !state.isLoading) {
                            Text("< 前一天")
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                state.selectedDate,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                DiagnosticPlatform.localTimeZoneId(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(onClick = { viewModel.shiftDate(1) }, enabled = !state.isLoading) {
                            Text("后一天 >")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val today = DiagnosticPlatform.currentLocalDate()
                        val yesterday = DiagnosticPlatform.shiftLocalDate(today, -1)
                        val twoDaysAgo = DiagnosticPlatform.shiftLocalDate(today, -2)
                        FilterChip(
                            selected = state.selectedDate == twoDaysAgo,
                            onClick = { viewModel.selectDate(twoDaysAgo) },
                            label = { Text("前天") },
                        )
                        FilterChip(
                            selected = state.selectedDate == yesterday,
                            onClick = { viewModel.selectDate(yesterday) },
                            label = { Text("昨天(推荐)") },
                        )
                        FilterChip(
                            selected = state.selectedDate == today,
                            onClick = { viewModel.selectDate(today) },
                            label = { Text("今天") },
                        )
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = viewModel::loadSelectedDate,
                            enabled = !state.isLoading,
                        ) {
                            if (state.isLoading) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Text("查询")
                            }
                        }
                    }
                }
            }

            if (state.missingReadPerms.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            "缺少 ${state.missingReadPerms.size} 项 Health Connect 读取权限，回读数据可能不完整",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Button(onClick = viewModel::requestReadPermissions) {
                            Text("授权 Health Connect 读取/写入权限")
                        }
                    }
                }
            }

            state.statusBanner?.let { msg ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            msg,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.exportResult?.success == true) {
                            TextButton(onClick = viewModel::shareLastExport) {
                                Text("分享")
                            }
                        }
                    }
                }
            }

            state.error?.let { err ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                ) {
                    Text(
                        err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            // Category Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ViewerCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = state.selectedCategory == cat,
                        onClick = { viewModel.selectCategory(cat) },
                        label = { Text(cat.label) },
                    )
                }
            }

            val snap = state.snapshot
            if (snap == null && !state.isLoading) {
                Text(
                    "点击「查询」读取小米云端原始数据与 Health Connect 回读结果（只读，不写入）。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else if (snap != null) {
                // Export + Action Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = viewModel::exportJson,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("导出当日 JSON")
                    }
                    OutlinedButton(
                        onClick = { onOpenDebug(snap.date) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("进入 Debug 诊断")
                    }
                }

                when (state.selectedCategory) {
                    ViewerCategory.OVERVIEW -> OverviewSection(snap)
                    ViewerCategory.STEPS -> StepsDetailSection(snap)
                    ViewerCategory.SLEEP -> SleepDetailSection(snap)
                    ViewerCategory.HEART_RATE -> HeartRateDetailSection(snap)
                    ViewerCategory.SPO2 -> SimpleMetricDetailSection(
                        title = "血氧 / SpO2",
                        miSummary = snap.spo2Summary,
                        hc = snap.hcReadback?.metrics?.get("spo2"),
                    )
                    ViewerCategory.CALORIES -> CaloriesDetailSection(snap)
                    ViewerCategory.WORKOUTS -> WorkoutsDetailSection(snap)
                    ViewerCategory.OTHER -> OtherMetricsSection(snap)
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun OverviewSection(snap: DailyDiagnosticSnapshot) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "查询窗口: ${snap.rangeStartLocal} ~ ${snap.rangeEndLocal} · 区域: ${snap.miRegion}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        snap.comparisons.forEach { row ->
            ComparisonCard(row)
        }
    }
}

@Composable
private fun ComparisonCard(row: MetricComparisonRow) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (row.hasAnomalyWarning) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                row.displayTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            KeyValueLine("小米云端读取", row.miRawSummary)
            KeyValueLine("应用转换结果", row.transformedSummary)
            KeyValueLine("HC 回读原始", row.hcReadbackSummary)
            KeyValueLine("HC 官方聚合", row.hcAggregateSummary)
            row.deltaNote?.let { note ->
                Text(
                    "差异/异常提示: $note",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun StepsDetailSection(snap: DailyDiagnosticSnapshot) {
    val bd = snap.stepsBreakdown
    val hc = snap.hcReadback?.metrics?.get("steps")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("步数全链路汇总 (${snap.date})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                KeyValueLine("1. 小米原始记录条数 / 原始求和", "${bd.rawValidStepRows} 条 / ${bd.rawSumSteps} 步")
                KeyValueLine("   不同时间戳 / 重叠时间戳", "${bd.distinctTimestampCount} / ${bd.overlappingTimestampCount} (跨sid:${bd.crossSidOverlapTimestampCount}, 同sid重复:${bd.sameSidDuplicateTimestampCount})")
                KeyValueLine("   [诊断参考] 按时间戳取最大值求和", "${bd.previewMaxPerTimestampSum} 步")
                KeyValueLine("2. 当前按小时聚合(扣运动前)", "${bd.hourlySumBeforeWorkoutAdjust} 步 (${bd.hourlyBucketCount}h)")
                KeyValueLine("3. 扣除运动重叠后小时步数", "${bd.hourlySumAfterWorkoutAdjust} 步")
                KeyValueLine("4. 运动记录附带步数", "${bd.workoutTotalStepsSum} 步 (${bd.workoutRecordCount} 场)")
                KeyValueLine("5. 小时 + 运动写入总计", "${bd.combinedHourlyPlusWorkoutSteps} 步")
                KeyValueLine("6. HC 回读原始记录直接求和", "${hc?.rawSumValue?.roundToLong() ?: 0} 步 (${hc?.recordCount ?: 0} 条)")
                KeyValueLine("7. HC 官方聚合 COUNT_TOTAL", hc?.officialAggregateSummary ?: "N/A")
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("小米云端按设备源 (sid) 统计", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (bd.bySource.isEmpty()) {
                    Text("无步数原始记录", style = MaterialTheme.typography.bodySmall)
                } else {
                    bd.bySource.forEach { src ->
                        Text(
                            "sid=${src.sid} · ${src.totalSteps} 步 · ${src.rowCount} 条 (唯一时间戳 ${src.distinctTimestamps})",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }

        HcOriginCard("Health Connect 分来源 (dataOrigin) 统计", hc)

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("按小时分桶明细 (${bd.hourlyBuckets.size}h)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                bd.hourlyBuckets.forEach { b ->
                    val hourLabel = b.hourStartLocal.substringAfter(" ").take(5)
                    Text(
                        "$hourLabel | raw=${b.rawSumSteps} (${b.rawRowCount}条, sids=${b.distinctSids.size}) | dedupMax=${b.dedupMaxPerMinuteSteps} | final=${b.afterWorkoutAdjustSteps}${if (b.workoutAdjusted) "*" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

@Composable
private fun SleepDetailSection(snap: DailyDiagnosticSnapshot) {
    val hc = snap.hcReadback?.metrics?.get("sleep")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("小米云端睡眠记录 (${snap.sleepDetails.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (snap.sleepDetails.isEmpty()) {
                    Text("当日无匹配睡眠段", style = MaterialTheme.typography.bodySmall)
                } else {
                    snap.sleepDetails.forEach { s ->
                        Text(
                            "${s.startLocal} -> ${s.endLocal} (${s.totalMinutes} 分钟)",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "深睡 ${s.deepMinutes}m · 浅睡 ${s.lightMinutes}m · REM ${s.remMinutes}m · 清醒 ${s.awakeMinutes}m · 分期数 ${s.stageCount}" +
                                (s.avgHrvMs?.let { " · HRV ${it}ms" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
        HcOriginCard("Health Connect 睡眠回读", hc)
    }
}

@Composable
private fun HeartRateDetailSection(snap: DailyDiagnosticSnapshot) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SimpleMetricDetailSection("连续/单次心率", snap.heartRateSummary, snap.hcReadback?.metrics?.get("heart_rate"))
        SimpleMetricDetailSection("静息心率", snap.restingHeartRateSummary, snap.hcReadback?.metrics?.get("resting_heart_rate"))
    }
}

@Composable
private fun CaloriesDetailSection(snap: DailyDiagnosticSnapshot) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SimpleMetricDetailSection("活动热量 / Active Calories", snap.activeCaloriesSummary, snap.hcReadback?.metrics?.get("active_calories"))
        SimpleMetricDetailSection("基础代谢 / Basal Metabolism", snap.basalMetabolismSummary, snap.hcReadback?.metrics?.get("basal_metabolism"))
        SimpleMetricDetailSection("总热量 / Total Calories (HC)", "上游未单独写入 TotalCaloriesBurnedRecord", snap.hcReadback?.metrics?.get("total_calories"))
    }
}

@Composable
private fun WorkoutsDetailSection(snap: DailyDiagnosticSnapshot) {
    val hc = snap.hcReadback?.metrics?.get("workouts")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("小米云端运动记录 (${snap.workoutDetails.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (snap.workoutDetails.isEmpty()) {
                    Text("当日无运动记录", style = MaterialTheme.typography.bodySmall)
                } else {
                    snap.workoutDetails.forEach { w ->
                        Text(
                            "${w.activityType} · ${w.startLocal} -> ${w.endLocal} (${w.durationMinutes}m)",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "步数=${w.totalSteps ?: 0} · 距离=${w.distanceMeters?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "-"}m · 热量=${w.caloriesKcal?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "-"}kcal · 平均心率=${w.avgHeartRate ?: "-"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
        HcOriginCard("Health Connect 运动记录回读", hc)
    }
}

@Composable
private fun OtherMetricsSection(snap: DailyDiagnosticSnapshot) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SimpleMetricDetailSection("距离 / Distance", snap.distanceSummary, snap.hcReadback?.metrics?.get("distance"))
        SimpleMetricDetailSection("体重 / Weight", snap.weightSummary, snap.hcReadback?.metrics?.get("weight"))
        SimpleMetricDetailSection("夜间 HRV", "随睡眠载荷解析", snap.hcReadback?.metrics?.get("hrv"))
    }
}

@Composable
private fun SimpleMetricDetailSection(
    title: String,
    miSummary: String,
    hc: HcMetricReadback?,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            KeyValueLine("小米云端", miSummary)
            KeyValueLine("HC 记录数 / 官方聚合", "${hc?.recordCount ?: 0} 条 · ${hc?.officialAggregateSummary ?: "N/A"}")
            hc?.error?.let {
                Text("HC 提示: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
            hc?.byOrigin?.forEach { origin ->
                Text(
                    "来源 ${origin.packageName}: ${origin.recordCount} 条, sum=${origin.rawSumValue?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "-"} ${origin.valueUnit}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

@Composable
private fun HcOriginCard(title: String, hc: HcMetricReadback?) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (hc == null) {
                Text("Health Connect 不可用", style = MaterialTheme.typography.bodySmall)
            } else if (!hc.permissionGranted) {
                Text(hc.error ?: "未授予读取权限", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } else {
                KeyValueLine("总记录数 / 原始求和", "${hc.recordCount} 条 / ${hc.rawSumValue?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "-"} ${hc.valueUnit}")
                KeyValueLine("HC 官方聚合", hc.officialAggregateSummary)
                if (hc.byOrigin.isEmpty()) {
                    Text("当日无 Health Connect 记录", style = MaterialTheme.typography.bodySmall)
                } else {
                    hc.byOrigin.forEach { o ->
                        Text(
                            "${o.packageName}\n  count=${o.recordCount}, rawSum=${o.rawSumValue?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "-"}, officialAgg=${o.officialAggregateValue?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "-"} ${o.valueUnit}, methods=${o.recordingMethods}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyValueLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "$label:",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Medium,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
    }
}
