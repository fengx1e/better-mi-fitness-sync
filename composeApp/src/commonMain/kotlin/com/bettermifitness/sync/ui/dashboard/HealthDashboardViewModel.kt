package com.bettermifitness.sync.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bettermifitness.sync.diagnostic.DiagnosticAnalyzer
import com.bettermifitness.sync.diagnostic.DiagnosticPlatform
import com.bettermifitness.sync.hub.HubAggregator
import com.bettermifitness.sync.hub.HubBodyMeasurement
import com.bettermifitness.sync.hub.HubDayRecord
import com.bettermifitness.sync.hub.HubFitnessWorkout
import com.bettermifitness.sync.hub.HubGangjiMeta
import com.bettermifitness.sync.hub.HubLocalStats
import com.bettermifitness.sync.hub.HubLocalStore
import com.bettermifitness.sync.hub.HubSiteConfigStatus
import com.bettermifitness.sync.hub.HubTrainingPlan
import com.bettermifitness.sync.hub.HubWorkoutHrPreview
import com.bettermifitness.sync.hub.SiteSyncBridge
import com.bettermifitness.sync.sync.SyncCoordinator
import com.bettermifitness.sync.sync.SyncOutcome
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

object HealthDetailSection {
    const val READINESS = "readiness"
    const val ACTIVITY = "activity"
    const val SLEEP = "sleep"
    const val VITALS = "vitals"
    const val BODY = "body"
    const val WORKOUT = "workout"
}

data class ReadinessFactor(
    val title: String,
    val score: Int,
    val detail: String,
)

data class ReadinessSummary(
    val score: Int,
    val label: String,
    val advice: String,
    val sleepScore: Int,
    val rhrScore: Int,
    val recoveryScore: Int?,
    val activityScore: Int?,
    val rhrDeltaBpm: Int?,
    val factors: List<ReadinessFactor>,
)

data class HealthDashboardUiState(
    val selectedDate: String = DiagnosticPlatform.currentLocalDate(),
    val availableDates: List<String> = emptyList(),
    val dayRecord: HubDayRecord? = null,
    val recentDays: List<HubDayRecord> = emptyList(),
    val readiness: ReadinessSummary? = null,
    val avgRhr7d: Int? = null,
    val avgSteps7d: Int? = null,
    val avgSleepMin7d: Int? = null,
    val workoutPreviews: List<HubWorkoutHrPreview> = emptyList(),
    val allWorkouts: List<HubFitnessWorkout> = emptyList(),
    val scheduledPlan: HubTrainingPlan? = null,
    val activeGymName: String? = null,
    val latestBodyMeasurement: HubBodyMeasurement? = null,
    val allBodyMeasurements: List<HubBodyMeasurement> = emptyList(),
    val localStats: HubLocalStats = HubLocalStats(),
    val siteStatus: HubSiteConfigStatus = HubSiteConfigStatus(),
    val isSyncing: Boolean = false,
    val bannerMessage: String? = null,
    val bannerIsError: Boolean = false,
)

class HealthDashboardViewModel(
    private val localStore: HubLocalStore,
    private val siteSync: SiteSyncBridge,
    private val aggregator: HubAggregator,
    private val syncCoordinator: SyncCoordinator,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HealthDashboardUiState())
    val uiState: StateFlow<HealthDashboardUiState> = _uiState

    private var cachedMeta: HubGangjiMeta? = null
    private var cachedDays: List<HubDayRecord> = emptyList()
    private var selectedByUser = false
    private var loadId = 0

    init {
        viewModelScope.launch {
            syncCoordinator.isRunning.collect { running ->
                _uiState.update { it.copy(isSyncing = running) }
                if (!running) {
                    reloadFromLocalStore(keepSelectedIfAvailable = true)
                }
            }
        }
        reloadFromLocalStore(keepSelectedIfAvailable = false)
    }

    fun reloadFromLocalStore(keepSelectedIfAvailable: Boolean = true) {
        val request = ++loadId
        viewModelScope.launch {
            val allDays = localStore.loadDays()
            val stats = localStore.stats()
            val site = siteSync.loadStatus()
            val meta = localStore.loadGangjiMeta()
            val allWorkouts = localStore.loadWorkouts(limit = 30)
            val previews = aggregator.buildLocalWorkoutHrPreviews(limit = 30)
            if (request != loadId) return@launch
            cachedMeta = meta
            cachedDays = allDays
            val dates = allDays.map { it.date }.sortedDescending()
            val currentSel = _uiState.value.selectedDate
            val effectiveDate = when {
                keepSelectedIfAvailable && selectedByUser -> currentSel
                allDays.any { it.date == DiagnosticPlatform.currentLocalDate() } -> DiagnosticPlatform.currentLocalDate()
                dates.isNotEmpty() -> dates.first()
                else -> currentSel
            }
            _uiState.update {
                it.copy(
                    availableDates = dates.take(30),
                    workoutPreviews = previews,
                    allWorkouts = allWorkouts,
                    activeGymName = meta?.activeGymName,
                    localStats = stats,
                    siteStatus = site,
                ).forDate(effectiveDate)
            }
        }
    }

    // Navigation changes a single snapshot. Only reloading the store performs I/O.
    private fun HealthDashboardUiState.forDate(date: String) = withDateRecords(
        date, cachedDays, cachedMeta?.bodyMeasurements.orEmpty(),
    ).copy(scheduledPlan = aggregator.resolveScheduledPlan(date, cachedMeta))

    fun selectDate(date: String) {
        selectedByUser = true
        _uiState.update { it.forDate(date) }
    }

    fun shiftDate(deltaDays: Int) {
        selectDate(DiagnosticPlatform.shiftLocalDate(_uiState.value.selectedDate, deltaDays))
    }

    fun onLoginRestored() {
        _uiState.update { it.copy(bannerMessage = "已重新登录，点「同步」更新小米健康数据。", bannerIsError = false) }
    }

    fun syncNow() {
        viewModelScope.launch {
            if (syncCoordinator.isRunning.value) return@launch
            _uiState.update { it.copy(bannerMessage = null) }
            val outcome = syncCoordinator.run(
                requestHealthPermissions = true,
                resetProgress = true,
                userInitiated = true,
                trigger = "DASHBOARD_SYNC",
            )
            reloadFromLocalStore(keepSelectedIfAvailable = true)
            val (msg, err) = when (outcome) {
                SyncOutcome.Success -> "已同步最新小米健康数据并更新本地主库" to false
                is SyncOutcome.PartialSuccess -> "同步部分完成，成功 ${outcome.succeeded} 项，失败 ${outcome.failed} 项" to true
                SyncOutcome.NotLoggedIn -> "小米账号登录已失效，请重新登录" to true
                SyncOutcome.HealthUnavailable -> "Health Connect 暂不可用" to true
                is SyncOutcome.Failed -> (outcome.message ?: "同步失败") to true
                SyncOutcome.Skipped -> "未启用任何同步指标" to false
                SyncOutcome.AlreadyRunning -> return@launch
            }
            _uiState.update { it.copy(bannerMessage = msg, bannerIsError = err) }
        }
    }

}

internal fun List<HubDayRecord>.daysThrough(date: String, count: Int): List<HubDayRecord> {
    val from = DiagnosticPlatform.shiftLocalDate(date, 1 - count)
    return filter { it.date in from..date }.sortedBy { it.date }
}

internal fun HealthDashboardUiState.withDateRecords(
    date: String,
    days: List<HubDayRecord>,
    measurements: List<HubBodyMeasurement>,
): HealthDashboardUiState {
    val recent = days.daysThrough(date, 30)
    val week = recent.daysThrough(date, 7)
    val bodies = measurements.filter { it.date <= date }.sortedBy { it.date }
    val day = week.lastOrNull { it.date == date }
    val rhr = week.mapNotNull { it.restingHeartRateBpm?.takeIf { bpm -> bpm > 0 } }
    val baseline = rhr.takeIf { it.size >= 2 }?.average()?.roundToInt()
    return copy(
        selectedDate = date,
        dayRecord = day,
        recentDays = recent,
        avgRhr7d = baseline,
        avgSteps7d = week.mapNotNull { it.steps }.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
        avgSleepMin7d = week.mapNotNull { it.sleep?.totalMinutes?.takeIf { min -> min > 0 } }
            .takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
        latestBodyMeasurement = bodies.lastOrNull(),
        allBodyMeasurements = bodies,
        readiness = computeReadiness(day, week, baseline),
    )
}

/** Keep the original weighting for complete days. Never substitute a made-up measurement. */
private fun computeReadiness(
    day: HubDayRecord?,
    allDays: List<HubDayRecord>,
    avgRhr7d: Int?,
): ReadinessSummary? {
    val sleep = day?.sleep?.takeIf { it.totalMinutes > 0 } ?: return null
    val rhr = day.restingHeartRateBpm?.takeIf { it > 0 } ?: return null
    val rhrDelta = rhr - (avgRhr7d ?: return null)
    val durScore = (sleep.totalMinutes / 450.0).coerceIn(0.45, 1.0) * 75.0
    val deepRemRatio = (sleep.deepMinutes + sleep.remMinutes).toDouble() / sleep.totalMinutes
    val stageScore = (deepRemRatio / 0.42).coerceIn(0.4, 1.0) * 25.0
    val sleepScore = (durScore + stageScore).roundToInt().coerceIn(35, 100)
    val rhrScore = if (rhrDelta <= 0) (92 + (-rhrDelta).coerceAtMost(4) * 2).coerceAtMost(100)
        else (90 - rhrDelta * 6).coerceIn(45, 90)
    val hrv = day.hrvAvgMs?.takeIf { it > 0 }
    val spo2 = day.spo2Avg?.takeIf { it > 0 }
    val recoveryScore = when {
        hrv != null -> (55.0 + (hrv / 80.0).coerceIn(0.3, 1.0) * 45.0).roundToInt()
        spo2 != null -> (60.0 + ((spo2 - 93.0) / 6.0).coerceIn(0.0, 1.0) * 40.0).roundToInt()
        else -> null
    }
    val prevDate = DiagnosticPlatform.shiftLocalDate(day.date, -1)
    val prevSteps = allDays.find { it.date == prevDate }?.steps
    val activityScore = when {
        prevSteps == null -> null
        prevSteps in 5000..13000 -> 90
        prevSteps in 3000..16000 -> 80
        prevSteps > 16000 -> 72
        else -> 74
    }
    val scores = listOfNotNull(
        sleepScore to 40, rhrScore to 25, recoveryScore?.let { it to 15 }, activityScore?.let { it to 20 },
    )
    val total = (scores.sumOf { it.first * it.second }.toDouble() / scores.sumOf { it.second }).roundToInt()
    val label = when {
        total >= 85 -> "恢复良好"
        total >= 74 -> "状态平稳"
        total >= 60 -> "恢复一般"
        else -> "恢复偏低"
    }
    val sleepHours = DiagnosticAnalyzer.formatDouble1(sleep.totalMinutes / 60.0)
    val sleepDetail = "${sleepHours}小时 · 深睡 ${sleep.deepMinutes * 100 / sleep.totalMinutes}%"
    val delta = when {
        rhrDelta == 0 -> "与近 7 日均值持平"
        rhrDelta < 0 -> "比近 7 日均值低 ${abs(rhrDelta)}\u00a0bpm"
        else -> "比近 7 日均值高 $rhrDelta\u00a0bpm"
    }
    return ReadinessSummary(
        score = total, label = label,
        advice = "睡眠 $sleepHours 小时 · 静息心率 $rhr\u00a0bpm\n$delta",
        sleepScore = sleepScore, rhrScore = rhrScore, recoveryScore = recoveryScore,
        activityScore = activityScore, rhrDeltaBpm = rhrDelta,
        factors = buildList {
            add(ReadinessFactor("睡眠", sleepScore, sleepDetail))
            add(ReadinessFactor("静息心率", rhrScore, "$rhr bpm · $delta"))
            if (recoveryScore != null) {
                val detail = if (hrv != null) "HRV ${DiagnosticAnalyzer.formatDouble1(hrv)} ms"
                    else "平均血氧 ${DiagnosticAnalyzer.formatDouble1(requireNotNull(spo2))}%"
                add(ReadinessFactor("恢复", recoveryScore, detail))
            }
            if (activityScore != null) add(ReadinessFactor("活动", activityScore, "前一天 $prevSteps 步"))
        },
    )
}
