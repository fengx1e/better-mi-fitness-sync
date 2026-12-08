package com.bettermifitness.sync.ui.debug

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bettermifitness.sync.diagnostic.DailyDiagnosticSnapshot
import com.bettermifitness.sync.diagnostic.DiagnosticAnalyzer
import com.bettermifitness.sync.diagnostic.DiagnosticSyncReport
import com.bettermifitness.sync.theme.BrandSpacing
import com.bettermifitness.sync.ui.icons.AppIcon
import com.bettermifitness.sync.ui.icons.AppIcons
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugScreen(
    viewModel: DebugViewModel,
    initialDate: String? = null,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    var showLiveSyncConfirm by remember { mutableStateOf(false) }
    var showIdempotencyConfirm by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(initialDate) {
        viewModel.setInitialDateIfNeeded(initialDate)
    }

    if (showLiveSyncConfirm) {
        AlertDialog(
            onDismissRequest = { showLiveSyncConfirm = false },
            title = { Text("确认执行真实写入同步？") },
            text = {
                Text(
                    "将向 Health Connect 真实写入 ${state.selectedDate} 的数据（数据来源包名: ${state.appPackageName}）。\n\n" +
                        "安全提醒：执行前请先暂停原版 Better Mi Fitness Sync 的自动同步，避免两个应用同时写入造成重复来源。",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLiveSyncConfirm = false
                        viewModel.runSingleDaySync(dryRun = false)
                    },
                ) {
                    Text("确认写入")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLiveSyncConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }

    if (showIdempotencyConfirm) {
        AlertDialog(
            onDismissRequest = { showIdempotencyConfirm = false },
            title = { Text("确认执行重复同步幂等实验？") },
            text = {
                Text(
                    "将对 ${state.selectedDate} 连续执行 2 次真实写入同步（步数 + 运动记录），并对比同步前、第1次后、第2次后的 Health Connect 记录数、原始求和与官方聚合值。",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showIdempotencyConfirm = false
                        viewModel.runIdempotencyExperiment()
                    },
                ) {
                    Text("开始实验")
                }
            },
            dismissButton = {
                TextButton(onClick = { showIdempotencyConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("仅清理本调试包写入的测试数据") },
            text = {
                Text(
                    "将仅删除数据来源为 ${state.appPackageName} 在 ${state.selectedDate} 写入的健康记录。\n" +
                        "绝不会影响原版应用、小米运动健康或任何其他应用写入的数据。",
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deleteSelfRecordsForSelectedDate()
                    },
                ) {
                    Text("确认删除本包测试数据")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Debug 同步诊断", fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        AppIcon(AppIcons.ArrowBack, contentDescription = "Back")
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Identity + Dry Run Safety Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "包名: ${state.appPackageName} (${if (state.isDebugBuild) "DEBUG 独立测试包" else "RELEASE"})",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("全局 Dry Run 模式", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (state.dryRunEnabled) "开启：只拉取与解析，不写入 Health Connect" else "关闭：同步将真实写入 Health Connect",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.dryRunEnabled,
                            onCheckedChange = viewModel::toggleDryRun,
                        )
                    }
                    if (state.missingReadPerms.isNotEmpty()) {
                        OutlinedButton(onClick = viewModel::requestAllPermissions) {
                            Text("补全 Health Connect 读写权限 (缺 ${state.missingReadPerms.size} 项)")
                        }
                    }
                }
            }

            // Date & Actions Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(onClick = { viewModel.shiftDate(-1) }, enabled = !state.isBusy) {
                            Text("< -1天")
                        }
                        Text(
                            state.selectedDate,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        OutlinedButton(onClick = { viewModel.shiftDate(1) }, enabled = !state.isBusy) {
                            Text("+1天 >")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = viewModel::runReadOnlyInspection,
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("只读诊断")
                        }
                        OutlinedButton(
                            onClick = { viewModel.runSingleDaySync(dryRun = true) },
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("DryRun同步")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { showLiveSyncConfirm = true },
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("真实写入当日")
                        }
                        OutlinedButton(
                            onClick = { showIdempotencyConfirm = true },
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("连跑2次幂等测试")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = viewModel::exportSnapshotJson,
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("导出 JSON")
                        }
                        OutlinedButton(
                            onClick = viewModel::copyStepsSummary,
                            enabled = !state.isBusy && state.snapshot != null,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("复制摘要")
                        }
                    }

                    if (state.isDebugBuild) {
                        OutlinedButton(
                            onClick = { showDeleteConfirm = true },
                            enabled = !state.isBusy,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Text("清理本调试包在 ${state.selectedDate} 写入的测试数据")
                        }
                    }
                }
            }

            if (state.isBusy) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(state.busyMessage ?: "处理中...", style = MaterialTheme.typography.bodySmall)
                }
            }

            state.statusMessage?.let { msg ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        if (state.lastExport?.success == true) {
                            TextButton(onClick = viewModel::shareLastExport) { Text("分享") }
                        }
                    }
                }
            }

            state.errorMessage?.let { err ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                ) {
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(10.dp))
                }
            }

            state.idempotencyResult?.let { idem ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = if (idem.passed) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "幂等性实验结果 (${idem.date}): ${if (idem.passed) "通过" else "异常"}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "同步前: recs=${idem.beforeRecs}, rawSum=${idem.beforeRawSum}, agg=${idem.beforeAgg ?: "N/A"}\n" +
                                "第1次后: recs=${idem.afterRun1Recs}, rawSum=${idem.afterRun1RawSum}, agg=${idem.afterRun1Agg ?: "N/A"}\n" +
                                "第2次后: recs=${idem.afterRun2Recs}, rawSum=${idem.afterRun2RawSum}, agg=${idem.afterRun2Agg ?: "N/A"}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }

            // Tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DebugTab.entries.forEach { tab ->
                    FilterChip(
                        selected = state.selectedTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        label = { Text(tab.label) },
                    )
                }
            }

            when (state.selectedTab) {
                DebugTab.PIPELINE -> PipelineCompareTab(state.snapshot)
                DebugTab.RAW_API -> RawApiTab(state.snapshot, state.selectedMetricFilter, viewModel::selectMetricFilter)
                DebugTab.WRITES -> WritePlanTab(state.snapshot, state.selectedMetricFilter, viewModel::selectMetricFilter)
                DebugTab.HC_READBACK -> HcReadbackTab(state.snapshot, state.selectedMetricFilter, viewModel::selectMetricFilter)
                DebugTab.HISTORY -> SyncHistoryTab(state.syncHistory, viewModel::retryFailedFromReport)
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PipelineCompareTab(snap: DailyDiagnosticSnapshot?) {
    if (snap == null) {
        Text("暂无诊断快照，请先点击「只读诊断」。", style = MaterialTheme.typography.bodySmall)
        return
    }
    val bd = snap.stepsBreakdown
    val hcSteps = snap.hcReadback?.metrics?.get("steps")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("步数全阶段对照表 (${snap.date})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                MonoLine("Stage 1 小米原始 rows / sum", "${bd.rawValidStepRows}/${bd.rawRowCount} rows | sum=${bd.rawSumSteps}")
                MonoLine("Stage 1b 设备源 sid 数量", "${bd.bySource.size} sids")
                bd.bySource.forEach { s ->
                    MonoLine("   sid=${s.sid}", "sum=${s.totalSteps}, rows=${s.rowCount}, uniqTs=${s.distinctTimestamps}")
                }
                MonoLine("Stage 2 时间戳重叠检测", "overlaps=${bd.overlappingTimestampCount} (跨sid=${bd.crossSidOverlapTimestampCount}, 同sid重复=${bd.sameSidDuplicateTimestampCount})")
                MonoLine("Stage 2b [诊断预览] 同ts取max", "sum=${bd.previewMaxPerTimestampSum} (差值=${bd.rawSumSteps - bd.previewMaxPerTimestampSum})")
                MonoLine("Stage 3 当前小时分桶(扣运动前)", "sum=${bd.hourlySumBeforeWorkoutAdjust} (${bd.hourlyBucketCount}h)")
                MonoLine("Stage 4 扣运动重叠后小时分桶", "sum=${bd.hourlySumAfterWorkoutAdjust}")
                MonoLine("Stage 4b 运动附带步数", "sum=${bd.workoutTotalStepsSum} (${bd.workoutRecordCount} sessions)")
                MonoLine("Stage 5 写入 HC 计划合计", "hourly+workout=${bd.combinedHourlyPlusWorkoutSteps}")
                MonoLine("Stage 6 HC 回读原始直接求和", "sum=${hcSteps?.rawSumValue?.roundToLong() ?: 0} (${hcSteps?.recordCount ?: 0} recs)")
                MonoLine("Stage 7 HC 官方聚合 COUNT_TOTAL", hcSteps?.officialAggregateSummary ?: "N/A")
                hcSteps?.byOrigin?.forEach { o ->
                    MonoLine("   HC来源 ${o.packageName}", "n=${o.recordCount}, raw=${o.rawSumValue?.roundToLong()}, agg=${o.officialAggregateValue?.roundToLong()}")
                }
            }
        }

        if (bd.overlapSamples.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "发现 ${bd.overlappingTimestampCount} 个重叠时间戳样本 (展示前20条)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    bd.overlapSamples.take(20).forEach { ov ->
                        Text(
                            "${ov.timeLocal} | sids=${ov.distinctSids} | values=${ov.stepValues} | sum=${ov.sumSteps} vs max=${ov.maxSteps}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("逐小时分桶对照 (${bd.hourlyBuckets.size}h)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                bd.hourlyBuckets.forEach { h ->
                    Text(
                        "${h.hourStartLocal.substringAfter(" ").take(5)} | id=${h.clientRecordId} | v=${h.clientRecordVersion}\n" +
                            "  raw=${h.rawSumSteps}(n=${h.rawRowCount}) dedupMax=${h.dedupMaxPerMinuteSteps} cur=${h.currentParserSteps} adj=${h.afterWorkoutAdjustSteps} sids=${h.distinctSids}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun RawApiTab(
    snap: DailyDiagnosticSnapshot?,
    selectedMetric: String,
    onSelectMetric: (String) -> Unit,
) {
    if (snap == null) {
        Text("暂无数据，请先执行只读诊断。", style = MaterialTheme.typography.bodySmall)
        return
    }
    val metricKeys = listOf("steps", "active_calories", "heart_rate", "sleep", "spo2", "workouts", "weight", "extra")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            metricKeys.forEach { k ->
                FilterChip(
                    selected = selectedMetric == k,
                    onClick = { onSelectMetric(k) },
                    label = { Text(k) },
                )
            }
        }
        if (selectedMetric == "extra") {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("小米扩展 Key 探测结果 (daily_report / step_daily_report 等)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (snap.extraMiKeysRaw.isEmpty()) {
                        Text("未返回额外探测 key 数据", style = MaterialTheme.typography.bodySmall)
                    } else {
                        snap.extraMiKeysRaw.forEach { (k, rows) ->
                            Text("key=$k (${rows.size} rows)", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                            rows.take(5).forEach { r ->
                                Text(
                                    "t=${r.entryTimeLocal} sid=${r.sid} val=${r.valueJson.take(300)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        } else {
            val rows = snap.rawRowsByMetric[selectedMetric].orEmpty()
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("原始记录 ($selectedMetric: 展示 ${rows.size} 条)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (rows.isEmpty()) {
                        Text("无原始记录", style = MaterialTheme.typography.bodySmall)
                    } else {
                        rows.take(50).forEach { r ->
                            Text(
                                "sid=${r.sid ?: "<null>"} | key=${r.key} | entryT=${r.entryTimeLocal} | innerT=${r.innerTimeLocal ?: "-"} | tzOff=${r.zoneOffset}\n" +
                                    "  value=${r.valueJson.take(360)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WritePlanTab(
    snap: DailyDiagnosticSnapshot?,
    selectedMetric: String,
    onSelectMetric: (String) -> Unit,
) {
    if (snap == null) {
        Text("暂无数据，请先执行只读诊断或同步。", style = MaterialTheme.typography.bodySmall)
        return
    }
    val keys = listOf("steps", "workouts", "distance", "active_calories", "sleep", "heart_rate", "spo2")
    val traceFromLastSync = snap.lastSyncReport?.metricTraces?.get(selectedMetric)
    val records = traceFromLastSync?.plannedRecords?.takeIf { it.isNotEmpty() }
        ?: snap.plannedRecordsByMetric[selectedMetric].orEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            keys.forEach { k ->
                FilterChip(
                    selected = selectedMetric == k,
                    onClick = { onSelectMetric(k) },
                    label = { Text(k) },
                )
            }
        }
        traceFromLastSync?.let { tr ->
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f)) {
                Text(
                    "最近同步执行: dryRun=${tr.dryRun} | raw=${tr.rawCount} | planned=${tr.plannedCount} | upserted=${tr.upsertedCount} | skipped=${tr.skippedCount} | failed=${tr.failedCount} | ${tr.durationMs}ms",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Health Connect 写入计划/结果 (${records.size} 条)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (records.isEmpty()) {
                    Text("无计划写入记录", style = MaterialTheme.typography.bodySmall)
                } else {
                    records.take(60).forEach { rec ->
                        Text(
                            "[${rec.status}] ${rec.recordType} · ${rec.valueSummary}\n" +
                                "  id=${rec.clientRecordId} | v=${rec.clientRecordVersion}\n" +
                                "  ${rec.startLocal} -> ${rec.endLocal} (${rec.zoneOffset})" +
                                (rec.note?.let { "\n  note: $it" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun HcReadbackTab(
    snap: DailyDiagnosticSnapshot?,
    selectedMetric: String,
    onSelectMetric: (String) -> Unit,
) {
    val rb = snap?.hcReadback
    if (rb == null) {
        Text("暂无 Health Connect 回读数据，请先执行只读诊断。", style = MaterialTheme.typography.bodySmall)
        return
    }
    val keys = listOf("steps", "workouts", "distance", "active_calories", "basal_metabolism", "total_calories", "sleep", "heart_rate", "resting_heart_rate", "spo2")
    val m = rb.metrics[selectedMetric]

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            keys.forEach { k ->
                FilterChip(
                    selected = selectedMetric == k,
                    onClick = { onSelectMetric(k) },
                    label = { Text(k) },
                )
            }
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("HC 回读: $selectedMetric (${rb.date})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (m == null) {
                    Text("无此指标回读数据", style = MaterialTheme.typography.bodySmall)
                } else {
                    MonoLine("权限状态", if (m.permissionGranted) "已授权" else "未授权 (${m.error})")
                    MonoLine("记录数 / 原始求和", "${m.recordCount} / ${m.rawSumValue?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "-"} ${m.valueUnit}")
                    MonoLine("HC 官方聚合", m.officialAggregateSummary)
                    HorizontalDivider()
                    Text("分数据来源 (dataOrigin):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    m.byOrigin.forEach { o ->
                        Text(
                            "${o.packageName}: n=${o.recordCount}, raw=${o.rawSumValue?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "-"}, agg=${o.officialAggregateValue?.let { DiagnosticAnalyzer.formatDouble1(it) } ?: "-"} ${o.valueUnit}, methods=${o.recordingMethods}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    HorizontalDivider()
                    Text("明细记录 (展示前60条):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    m.records.take(60).forEach { r ->
                        Text(
                            "${r.startLocal.substringAfter(" ")}~${r.endLocal.substringAfter(" ")} | ${r.valueSummary} | ${r.dataOriginPackage}\n" +
                                "  clientId=${r.clientRecordId ?: "<null>"} | v=${r.clientRecordVersion} | ${r.recordingMethod} | tz=${r.zoneOffset ?: "-"}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncHistoryTab(
    history: List<DiagnosticSyncReport>,
    onRetryFailed: (DiagnosticSyncReport) -> Unit,
) {
    if (history.isEmpty()) {
        Text("本次应用启动后尚无同步历史记录。", style = MaterialTheme.typography.bodySmall)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        history.forEach { rep ->
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "[${rep.mode}] ${rep.trigger} · ${rep.status} · ${rep.durationMs}ms",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "时间: ${rep.startedAtIso}\n范围: ${rep.dateLabel ?: "${rep.fromIso} ~ ${rep.toIso}"}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                    )
                    rep.metricTraces.values.forEach { tr ->
                        Text(
                            "  ${tr.metricKey}: raw=${tr.rawCount} parsed=${tr.parsedCount} upsert=${tr.upsertedCount} skip=${tr.skippedCount} fail=${tr.failedCount} (${tr.durationMs}ms)" +
                                (tr.error?.let { " ERR=$it" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    rep.errorSummary?.let { err ->
                        Text("错误: $err", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (rep.failedMetrics.isNotEmpty()) {
                        OutlinedButton(onClick = { onRetryFailed(rep) }) {
                            Text("重试失败指标 (${rep.failedMetrics.joinToString()})")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonoLine(label: String, value: String) {
    Text(
        "$label: $value",
        style = MaterialTheme.typography.labelSmall,
        fontFamily = FontFamily.Monospace,
    )
}
