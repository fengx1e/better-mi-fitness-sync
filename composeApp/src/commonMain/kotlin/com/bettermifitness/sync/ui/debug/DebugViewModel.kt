package com.bettermifitness.sync.ui.debug

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bettermifitness.sync.data.preferences.SyncPreferences
import com.bettermifitness.sync.diagnostic.DailyDiagnosticSnapshot
import com.bettermifitness.sync.diagnostic.DiagnosticExportResult
import com.bettermifitness.sync.diagnostic.DiagnosticHistoryStore
import com.bettermifitness.sync.diagnostic.DiagnosticInspector
import com.bettermifitness.sync.diagnostic.DiagnosticPlatform
import com.bettermifitness.sync.diagnostic.DiagnosticSyncReport
import com.bettermifitness.sync.diagnostic.HealthDiagnosticStore
import com.bettermifitness.sync.sync.SyncCoordinator
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DebugTab(val label: String) {
    PIPELINE("全链路对照"),
    RAW_API("原始 API"),
    WRITES("写入计划"),
    HC_READBACK("HC 回读"),
    HISTORY("同步历史"),
}

data class IdempotencyCheckResult(
    val date: String,
    val beforeRecs: Int,
    val beforeRawSum: Long,
    val beforeAgg: Long?,
    val afterRun1Recs: Int,
    val afterRun1RawSum: Long,
    val afterRun1Agg: Long?,
    val afterRun2Recs: Int,
    val afterRun2RawSum: Long,
    val afterRun2Agg: Long?,
    val passed: Boolean,
)

data class DebugUiState(
    val selectedDate: String = DiagnosticPlatform.shiftLocalDate(DiagnosticPlatform.currentLocalDate(), -1),
    val selectedTab: DebugTab = DebugTab.PIPELINE,
    val selectedMetricFilter: String = "steps",
    val dryRunEnabled: Boolean = DiagnosticPlatform.isDebugBuild(),
    val isBusy: Boolean = false,
    val busyMessage: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val snapshot: DailyDiagnosticSnapshot? = null,
    val syncHistory: List<DiagnosticSyncReport> = emptyList(),
    val idempotencyResult: IdempotencyCheckResult? = null,
    val lastExport: DiagnosticExportResult? = null,
    val appPackageName: String = DiagnosticPlatform.appPackageName(),
    val isDebugBuild: Boolean = DiagnosticPlatform.isDebugBuild(),
    val missingReadPerms: List<String> = emptyList(),
)

class DebugViewModel(
    private val inspector: DiagnosticInspector,
    private val diagnosticStore: HealthDiagnosticStore,
    private val historyStore: DiagnosticHistoryStore,
    private val syncCoordinator: SyncCoordinator,
    private val syncPreferences: SyncPreferences,
) : ViewModel() {

    private val local = MutableStateFlow(DebugUiState())

    val uiState: StateFlow<DebugUiState> = combine(
        local,
        historyStore.syncHistory,
        historyStore.latestDailySnapshot,
        syncPreferences.snapshot,
    ) { loc, history, latestSnap, prefs ->
        loc.copy(
            dryRunEnabled = prefs.dryRunMode,
            syncHistory = history,
            snapshot = loc.snapshot ?: latestSnap,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DebugUiState(),
    )

    init {
        viewModelScope.launch {
            refreshMissingPerms()
        }
    }

    fun setInitialDateIfNeeded(dateStr: String?) {
        if (!dateStr.isNullOrBlank() && dateStr != local.value.selectedDate) {
            local.update { it.copy(selectedDate = dateStr) }
        }
    }

    fun selectTab(tab: DebugTab) {
        local.update { it.copy(selectedTab = tab) }
    }

    fun selectMetricFilter(metricKey: String) {
        local.update { it.copy(selectedMetricFilter = metricKey) }
    }

    fun shiftDate(deltaDays: Int) {
        val next = DiagnosticPlatform.shiftLocalDate(local.value.selectedDate, deltaDays)
        local.update { it.copy(selectedDate = next, statusMessage = null, idempotencyResult = null) }
    }

    fun setDate(dateStr: String) {
        local.update { it.copy(selectedDate = dateStr, statusMessage = null, idempotencyResult = null) }
    }

    fun toggleDryRun(enabled: Boolean) {
        viewModelScope.launch {
            syncPreferences.setDryRunMode(enabled)
        }
    }

    fun requestAllPermissions() {
        viewModelScope.launch {
            diagnosticStore.requestAllDiagnosticPermissions()
            refreshMissingPerms()
            runReadOnlyInspection()
        }
    }

    fun runReadOnlyInspection() {
        val targetDate = local.value.selectedDate
        viewModelScope.launch {
            local.update {
                it.copy(
                    isBusy = true,
                    busyMessage = "正在只读拉取 $targetDate 小米云端 + Health Connect 回读...",
                    errorMessage = null,
                    statusMessage = null,
                )
            }
            try {
                val snap = inspector.inspectDate(targetDate)
                refreshMissingPerms()
                local.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = null,
                        snapshot = snap,
                        statusMessage = "只读诊断完成 ($targetDate)",
                        errorMessage = snap.errors.takeIf { e -> e.isNotEmpty() }?.joinToString("\n"),
                    )
                }
            } catch (e: Exception) {
                local.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = null,
                        errorMessage = e.message ?: "Inspection failed",
                    )
                }
            }
        }
    }

    fun runSingleDaySync(dryRun: Boolean, metricsOverride: Set<String>? = null) {
        val targetDate = local.value.selectedDate
        viewModelScope.launch {
            val modeLabel = if (dryRun) "Dry Run" else "真实写入"
            local.update {
                it.copy(
                    isBusy = true,
                    busyMessage = "正在执行 $targetDate $modeLabel 同步...",
                    errorMessage = null,
                    statusMessage = null,
                )
            }
            try {
                val (startSec, endSec) = DiagnosticPlatform.localDateRangeToEpochSeconds(targetDate, targetDate)
                val outcome = syncCoordinator.run(
                    requestHealthPermissions = !dryRun,
                    resetProgress = true,
                    userInitiated = true,
                    customFromIso = DiagnosticPlatform.formatEpochIsoUtc(startSec),
                    customToIso = DiagnosticPlatform.formatEpochIsoUtc(endSec),
                    enabledMetricsOverride = metricsOverride,
                    dryRunOverride = dryRun,
                    dateLabel = targetDate,
                    trigger = if (dryRun) "DEBUG_DRY_RUN" else "DEBUG_LIVE_DAY",
                )
                val snap = inspector.inspectDate(targetDate)
                local.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = null,
                        snapshot = snap,
                        statusMessage = "$modeLabel 同步完成: ${outcome.toStatusCode()} (已刷新 HC 回读)",
                    )
                }
            } catch (e: Exception) {
                local.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = null,
                        errorMessage = e.message ?: "Sync failed",
                    )
                }
            }
        }
    }

    /**
     * Section 6 experiment: run 2 consecutive live syncs for the selected date and verify
     * Health Connect record count, raw sum, and official aggregate stay identical (idempotent).
     */
    fun runIdempotencyExperiment() {
        val targetDate = local.value.selectedDate
        viewModelScope.launch {
            local.update {
                it.copy(
                    isBusy = true,
                    busyMessage = "正在对 $targetDate 执行幂等验证（基准回读 -> 第1次同步 -> 第2次同步）...",
                    errorMessage = null,
                    statusMessage = null,
                    idempotencyResult = null,
                )
            }
            try {
                val (startSec, endSec) = DiagnosticPlatform.localDateRangeToEpochSeconds(targetDate, targetDate)
                val fromIso = DiagnosticPlatform.formatEpochIsoUtc(startSec)
                val toIso = DiagnosticPlatform.formatEpochIsoUtc(endSec)

                val before = diagnosticStore.readDayDiagnostics(targetDate, startSec, endSec).metrics["steps"]

                syncCoordinator.run(
                    requestHealthPermissions = true,
                    resetProgress = true,
                    userInitiated = true,
                    customFromIso = fromIso,
                    customToIso = toIso,
                    enabledMetricsOverride = setOf("steps", "workouts"),
                    dryRunOverride = false,
                    dateLabel = targetDate,
                    trigger = "IDEMPOTENCY_RUN_1",
                )
                val after1 = diagnosticStore.readDayDiagnostics(targetDate, startSec, endSec).metrics["steps"]

                syncCoordinator.run(
                    requestHealthPermissions = false,
                    resetProgress = true,
                    userInitiated = true,
                    customFromIso = fromIso,
                    customToIso = toIso,
                    enabledMetricsOverride = setOf("steps", "workouts"),
                    dryRunOverride = false,
                    dateLabel = targetDate,
                    trigger = "IDEMPOTENCY_RUN_2",
                )
                val after2 = diagnosticStore.readDayDiagnostics(targetDate, startSec, endSec).metrics["steps"]
                val snap = inspector.inspectDate(targetDate)

                val r1Recs = after1?.recordCount ?: 0
                val r1Sum = after1?.rawSumValue?.roundToLong() ?: 0L
                val r1Agg = after1?.officialAggregateValue?.roundToLong()
                val r2Recs = after2?.recordCount ?: 0
                val r2Sum = after2?.rawSumValue?.roundToLong() ?: 0L
                val r2Agg = after2?.officialAggregateValue?.roundToLong()
                val passed = (r1Recs == r2Recs) && (r1Sum == r2Sum) && (r1Agg == r2Agg)

                val result = IdempotencyCheckResult(
                    date = targetDate,
                    beforeRecs = before?.recordCount ?: 0,
                    beforeRawSum = before?.rawSumValue?.roundToLong() ?: 0L,
                    beforeAgg = before?.officialAggregateValue?.roundToLong(),
                    afterRun1Recs = r1Recs,
                    afterRun1RawSum = r1Sum,
                    afterRun1Agg = r1Agg,
                    afterRun2Recs = r2Recs,
                    afterRun2RawSum = r2Sum,
                    afterRun2Agg = r2Agg,
                    passed = passed,
                )

                DiagnosticPlatform.log(
                    "IDEMPOTENCY_TEST",
                    mapOf(
                        "date" to targetDate,
                        "passed" to passed,
                        "before" to "${result.beforeRecs}/${result.beforeRawSum}/${result.beforeAgg}",
                        "run1" to "$r1Recs/$r1Sum/$r1Agg",
                        "run2" to "$r2Recs/$r2Sum/$r2Agg",
                    ),
                )

                local.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = null,
                        snapshot = snap,
                        idempotencyResult = result,
                        statusMessage = if (passed) {
                            "幂等测试通过: Run1 与 Run2 的 HC 记录数($r2Recs)、原始和($r2Sum)、官方聚合($r2Agg)完全一致"
                        } else {
                            "幂等测试异常: Run1($r1Recs/$r1Sum/$r1Agg) != Run2($r2Recs/$r2Sum/$r2Agg)"
                        },
                    )
                }
            } catch (e: Exception) {
                local.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = null,
                        errorMessage = e.message ?: "Idempotency test failed",
                    )
                }
            }
        }
    }

    fun deleteSelfRecordsForSelectedDate() {
        val targetDate = local.value.selectedDate
        viewModelScope.launch {
            local.update {
                it.copy(
                    isBusy = true,
                    busyMessage = "正在清理本应用 (${DiagnosticPlatform.appPackageName()}) 在 $targetDate 写入的测试数据...",
                    errorMessage = null,
                )
            }
            val (startSec, endSec) = DiagnosticPlatform.localDateRangeToEpochSeconds(targetDate, targetDate)
            val res = diagnosticStore.deleteSelfRecordsForRange(
                metricKeys = SyncPreferences.ALL_METRIC_KEYS,
                startEpochSec = startSec,
                endEpochSec = endSec,
            )
            val snap = try {
                inspector.inspectDate(targetDate)
            } catch (_: Exception) {
                local.value.snapshot
            }
            local.update {
                it.copy(
                    isBusy = false,
                    busyMessage = null,
                    snapshot = snap,
                    statusMessage = res.message,
                )
            }
        }
    }

    fun retryFailedFromReport(report: DiagnosticSyncReport) {
        if (report.failedMetrics.isEmpty()) return
        viewModelScope.launch {
            local.update { it.copy(isBusy = true, busyMessage = "正在重试失败指标: ${report.failedMetrics.joinToString()}") }
            try {
                syncCoordinator.run(
                    requestHealthPermissions = report.mode.name != "DRY_RUN",
                    resetProgress = false,
                    userInitiated = true,
                    customFromIso = report.fromIso,
                    customToIso = report.toIso,
                    enabledMetricsOverride = report.failedMetrics.toSet(),
                    dryRunOverride = report.mode.name == "DRY_RUN",
                    dateLabel = report.dateLabel,
                    trigger = "RETRY_FAILED",
                )
                local.update { it.copy(isBusy = false, busyMessage = null, statusMessage = "重试完成") }
            } catch (e: Exception) {
                local.update { it.copy(isBusy = false, busyMessage = null, errorMessage = e.message) }
            }
        }
    }

    fun exportSnapshotJson() {
        val snap = uiState.value.snapshot
        if (snap == null) {
            local.update { it.copy(statusMessage = "请先执行一次只读诊断再导出 JSON") }
            return
        }
        val res = inspector.exportSnapshotToJsonFile(snap)
        local.update {
            it.copy(
                lastExport = res,
                statusMessage = if (res.success) {
                    "已导出: ${res.filePath}"
                } else {
                    "导出失败: ${res.error}"
                },
            )
        }
    }

    fun shareLastExport() {
        val path = local.value.lastExport?.filePath ?: return
        DiagnosticPlatform.shareExportFile(path)
    }

    fun copyStepsSummary() {
        val snap = uiState.value.snapshot ?: return
        val bd = snap.stepsBreakdown
        val hc = snap.hcReadback?.metrics?.get("steps")
        val summary = buildString {
            appendLine("=== Better Mi Fitness Sync Diagnostic Summary ===")
            appendLine("Date: ${snap.date} (${snap.timeZoneId}) | Pkg: ${snap.appPackageName}")
            appendLine("Mi Region: ${snap.miRegion}")
            appendLine("Mi Raw Rows: ${bd.rawValidStepRows}/${bd.rawRowCount}, Raw Sum: ${bd.rawSumSteps}")
            appendLine("Mi Distinct TS: ${bd.distinctTimestampCount}, Overlaps: ${bd.overlappingTimestampCount} (crossSid=${bd.crossSidOverlapTimestampCount}, sameSidDup=${bd.sameSidDuplicateTimestampCount})")
            appendLine("Mi Preview Max-per-TS: ${bd.previewMaxPerTimestampSum}")
            appendLine("Mi Sources (sid): " + bd.bySource.joinToString { "${it.sid}=${it.totalSteps}(n=${it.rowCount})" })
            appendLine("Hourly Before Workout: ${bd.hourlySumBeforeWorkoutAdjust}, After Workout: ${bd.hourlySumAfterWorkoutAdjust}")
            appendLine("Workouts: ${bd.workoutRecordCount}, Workout Steps: ${bd.workoutTotalStepsSum}, Combined: ${bd.combinedHourlyPlusWorkoutSteps}")
            appendLine("HC Raw Sum: ${hc?.rawSumValue?.roundToLong() ?: 0} (n=${hc?.recordCount ?: 0}), Official Agg: ${hc?.officialAggregateSummary ?: "N/A"}")
            hc?.byOrigin?.forEach {
                appendLine("  HC Origin ${it.packageName}: n=${it.recordCount}, raw=${it.rawSumValue?.roundToLong()}, agg=${it.officialAggregateValue?.roundToLong()}")
            }
        }
        DiagnosticPlatform.copyToClipboard("BMFS Diagnostic Summary", summary)
        local.update { it.copy(statusMessage = "已复制步数诊断摘要到剪贴板") }
    }

    private suspend fun refreshMissingPerms() {
        val missing = try {
            diagnosticStore.missingDiagnosticReadPermissions()
        } catch (_: Exception) {
            emptyList()
        }
        local.update { it.copy(missingReadPerms = missing.map { p -> p.substringAfterLast('.') }) }
    }
}
