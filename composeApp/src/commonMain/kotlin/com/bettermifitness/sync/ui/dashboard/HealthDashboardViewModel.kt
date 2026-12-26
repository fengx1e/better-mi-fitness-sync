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
    val recoveryScore: Int,
    val activityScore: Int,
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
        viewModelScope.launch {
            val allDays = localStore.loadDays()
            cachedDays = allDays
            val stats = localStore.stats()
            val site = siteSync.loadStatus()
            val meta = localStore.loadGangjiMeta()
            cachedMeta = meta
            val allWorkouts = localStore.loadWorkouts(limit = 30)
            val previews = aggregator.buildLocalWorkoutHrPreviews(limit = 30)
            val dates = allDays.map { it.date }.sortedDescending()
            val currentSel = _uiState.value.selectedDate
            val effectiveDate = when {
                keepSelectedIfAvailable && allDays.any { it.date == currentSel } -> currentSel
                allDays.any { it.date == DiagnosticPlatform.currentLocalDate() } -> DiagnosticPlatform.currentLocalDate()
                dates.isNotEmpty() -> dates.first()
                else -> currentSel
            }
            val recent7 = allDays.takeLast(7)
            val rhrVals = recent7.mapNotNull { it.restingHeartRateBpm }
            val stepVals = recent7.mapNotNull { it.steps }
            val sleepVals = recent7.mapNotNull { it.sleep?.totalMinutes }
            val avgRhr = rhrVals.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
            val dayRecord = allDays.find { d -> d.date == effectiveDate }
            val scheduled = aggregator.resolveScheduledPlan(effectiveDate, meta)
            _uiState.update {
                it.copy(
                    selectedDate = effectiveDate,
                    availableDates = dates.take(30),
                    dayRecord = dayRecord,
                    recentDays = allDays.takeLast(30),
                    readiness = computeReadiness(dayRecord, allDays, avgRhr, scheduled),
                    avgRhr7d = avgRhr,
                    avgSteps7d = stepVals.takeIf { l -> l.isNotEmpty() }?.average()?.roundToInt(),
                    avgSleepMin7d = sleepVals.takeIf { l -> l.isNotEmpty() }?.average()?.roundToInt(),
                    workoutPreviews = previews,
                    allWorkouts = allWorkouts,
                    scheduledPlan = scheduled,
                    activeGymName = meta?.activeGymName,
                    latestBodyMeasurement = resolveBodyMeasurement(effectiveDate, meta),
                    allBodyMeasurements = meta?.bodyMeasurements.orEmpty(),
                    localStats = stats,
                    siteStatus = site,
                )
            }
        }
    }

    fun selectDate(date: String) {
        viewModelScope.launch {
            val allDays = cachedDays.ifEmpty { localStore.loadDays().also { cachedDays = it } }
            val meta = cachedMeta ?: localStore.loadGangjiMeta().also { cachedMeta = it }
            val dayRecord = allDays.find { d -> d.date == date }
            val scheduled = aggregator.resolveScheduledPlan(date, meta)
            val avgRhr = _uiState.value.avgRhr7d
            _uiState.update {
                it.copy(
                    selectedDate = date,
                    dayRecord = dayRecord,
                    readiness = computeReadiness(dayRecord, allDays, avgRhr, scheduled),
                    scheduledPlan = scheduled,
                    latestBodyMeasurement = resolveBodyMeasurement(date, meta),
                )
            }
        }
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

    private fun resolveBodyMeasurement(date: String, meta: HubGangjiMeta?): HubBodyMeasurement? {
        val list = meta?.bodyMeasurements.orEmpty()
        if (list.isEmpty()) return null
        return list.lastOrNull { it.date <= date } ?: list.lastOrNull()
    }

    /**
     * Computes a 0-100 Energy / Readiness Score modeled after Samsung Health Energy Score & Oura Readiness:
     * 40% Sleep quality + 25% Resting HR baseline + 15% HRV / SpO2 recovery + 20% Activity balance.
     */
    private fun computeReadiness(
        day: HubDayRecord?,
        allDays: List<HubDayRecord>,
        avgRhr7d: Int?,
        scheduledPlan: HubTrainingPlan?,
    ): ReadinessSummary? {
        if (day == null) return null
        val sleep = day.sleep
        val sleepScore = if (sleep != null) {
            val durScore = ((sleep.totalMinutes / 450.0).coerceIn(0.45, 1.0) * 75.0)
            val deepRemRatio = (sleep.deepMinutes + sleep.remMinutes).toDouble() / sleep.totalMinutes.coerceAtLeast(1)
            val stageScore = ((deepRemRatio / 0.42).coerceIn(0.4, 1.0) * 25.0)
            (durScore + stageScore).roundToInt().coerceIn(35, 100)
        } else {
            72
        }

        val rhr = day.restingHeartRateBpm
        val rhrDelta = if (rhr != null && avgRhr7d != null) rhr - avgRhr7d else null
        val rhrScore = when {
            rhrDelta == null -> 82
            rhrDelta <= 0 -> (92 + (-rhrDelta).coerceAtMost(4) * 2).coerceAtMost(100)
            else -> (90 - rhrDelta * 6).coerceIn(45, 90)
        }

        val hrv = day.hrvAvgMs
        val spo2 = day.spo2Avg
        val recoveryScore = when {
            hrv != null -> (55.0 + (hrv / 80.0).coerceIn(0.3, 1.0) * 45.0).roundToInt().coerceIn(50, 100)
            spo2 != null -> (60.0 + ((spo2 - 93.0) / 6.0).coerceIn(0.0, 1.0) * 40.0).roundToInt().coerceIn(50, 100)
            else -> 80
        }

        val prevDate = DiagnosticPlatform.shiftLocalDate(day.date, -1)
        val prevSteps = allDays.find { it.date == prevDate }?.steps ?: day.steps ?: 6000
        val activityScore = when {
            prevSteps in 5000..13000 -> 90
            prevSteps in 3000..16000 -> 80
            prevSteps > 16000 -> 72
            else -> 74
        }

        val total = (sleepScore * 0.40 + rhrScore * 0.25 + recoveryScore * 0.15 + activityScore * 0.20)
            .roundToInt()
            .coerceIn(30, 100)

        val label = when {
            total >= 85 -> "状态极佳"
            total >= 74 -> "恢复良好"
            total >= 60 -> "状态平稳"
            else -> "注意休息"
        }

        val sleepDetail = sleep?.let {
            val hrs = DiagnosticAnalyzer.formatDouble1(it.totalMinutes / 60.0)
            val deepPct = (it.deepMinutes * 100 / it.totalMinutes.coerceAtLeast(1))
            "${hrs}小时 · 深睡 $deepPct%"
        } ?: "暂无昨夜睡眠记录"

        val rhrDetail = when {
            rhr == null -> "暂无静息心率"
            rhrDelta == null -> "$rhr bpm"
            rhrDelta == 0 -> "$rhr bpm · 与7日均值持平"
            rhrDelta < 0 -> "$rhr bpm · 较7日均值低 ${abs(rhrDelta)}"
            else -> "$rhr bpm · 较7日均值高 $rhrDelta"
        }

        val recDetail = when {
            hrv != null -> "HRV ${DiagnosticAnalyzer.formatDouble1(hrv)} ms"
            spo2 != null -> "平均血氧 ${DiagnosticAnalyzer.formatDouble1(spo2)}%"
            else -> "体征稳定"
        }

        val actDetail = "昨日步数 $prevSteps 步"

        val advice = when {
            total >= 84 && scheduledPlan != null ->
                "睡眠与静息心率恢复充分，适合高质量完成今日「${scheduledPlan.name}」。"
            total >= 84 ->
                "睡眠充足且静息心率平稳，体能储备在线，适合安排高强度训练。"
            rhrDelta != null && rhrDelta >= 3 ->
                "晨起静息心率偏高 $rhrDelta bpm，建议适当控制训练容量并延长组间休息。"
            sleep != null && sleep.totalMinutes < 390 ->
                "昨夜睡眠偏短，建议今天以中等强度或恢复性训练为主，今晚提前入睡。"
            else ->
                "整体体征平稳，可按既定节奏推进训练与日常活动。"
        }

        return ReadinessSummary(
            score = total,
            label = label,
            advice = advice,
            sleepScore = sleepScore,
            rhrScore = rhrScore,
            recoveryScore = recoveryScore,
            activityScore = activityScore,
            rhrDeltaBpm = rhrDelta,
            factors = listOf(
                ReadinessFactor("睡眠质量", sleepScore, sleepDetail),
                ReadinessFactor("静息心率", rhrScore, rhrDetail),
                ReadinessFactor("夜间恢复", recoveryScore, recDetail),
                ReadinessFactor("活动平衡", activityScore, actDetail),
            ),
        )
    }
}
