package com.bettermifitness.sync.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

object HealthDetailSection {
    const val ACTIVITY = "activity"
    const val SLEEP = "sleep"
    const val VITALS = "vitals"
    const val BODY = "body"
    const val WORKOUT = "workout"
}

data class HealthDashboardUiState(
    val selectedDate: String = DiagnosticPlatform.currentLocalDate(),
    val availableDates: List<String> = emptyList(),
    val dayRecord: HubDayRecord? = null,
    val recentDays: List<HubDayRecord> = emptyList(),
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
            val stats = localStore.stats()
            val site = siteSync.loadStatus()
            val meta = localStore.loadGangjiMeta()
            cachedMeta = meta
            val allWorkouts = localStore.loadWorkouts(limit = 30)
            val previews = aggregator.buildLocalWorkoutHrPreviews(limit = 6)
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
            _uiState.update {
                it.copy(
                    selectedDate = effectiveDate,
                    availableDates = dates.take(14),
                    dayRecord = allDays.find { d -> d.date == effectiveDate },
                    recentDays = allDays.takeLast(14),
                    avgRhr7d = rhrVals.takeIf { l -> l.isNotEmpty() }?.average()?.roundToInt(),
                    avgSteps7d = stepVals.takeIf { l -> l.isNotEmpty() }?.average()?.roundToInt(),
                    avgSleepMin7d = sleepVals.takeIf { l -> l.isNotEmpty() }?.average()?.roundToInt(),
                    workoutPreviews = previews,
                    allWorkouts = allWorkouts,
                    scheduledPlan = aggregator.resolveScheduledPlan(effectiveDate, meta),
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
            val allDays = localStore.loadDays()
            val meta = cachedMeta ?: localStore.loadGangjiMeta().also { cachedMeta = it }
            _uiState.update {
                it.copy(
                    selectedDate = date,
                    dayRecord = allDays.find { d -> d.date == date },
                    scheduledPlan = aggregator.resolveScheduledPlan(date, meta),
                    latestBodyMeasurement = resolveBodyMeasurement(date, meta),
                )
            }
        }
    }

    fun shiftDate(deltaDays: Int) {
        selectDate(DiagnosticPlatform.shiftLocalDate(_uiState.value.selectedDate, deltaDays))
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
                is SyncOutcome.PartialSuccess -> "同步部分完成（成功 ${outcome.succeeded} 项，失败 ${outcome.failed} 项）" to true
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
}
