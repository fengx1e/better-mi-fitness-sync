package com.bettermifitness.sync.ui.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bettermifitness.sync.data.preferences.SyncPreferences
import com.bettermifitness.sync.data.repository.HealthRepository
import com.bettermifitness.sync.data.repository.SyncProgress
import com.bettermifitness.sync.data.repository.SyncState
import com.bettermifitness.sync.diagnostic.DiagnosticHistoryStore
import com.bettermifitness.sync.diagnostic.DiagnosticPlatform
import com.bettermifitness.sync.diagnostic.DiagnosticSyncReport
import com.bettermifitness.sync.health.HealthAvailability
import com.bettermifitness.sync.health.HealthPermissionRequester
import com.bettermifitness.sync.i18n.L10n
import com.bettermifitness.sync.sync.SyncCoordinator
import com.bettermifitness.sync.sync.SyncOutcome
import com.bettermifitness.sync.ui.SyncMetric
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SyncRangeMode(val label: String) {
    ROLLING_DAYS("最近 N 天"),
    SINGLE_DATE("指定单日"),
    DATE_RANGE("日期范围"),
}

data class SyncUiState(
    val isSyncing: Boolean = false,
    val healthAvailable: Boolean = true,
    val availabilityHint: String? = null,
    val permissionError: String? = null,
    /** Non-fatal banner after a run (success / partial). */
    val outcomeMessage: String? = null,
    val outcomeIsWarning: Boolean = false,
    val healthServiceName: String = "",
    val rangeDays: Int = 7,
    val dryRunMode: Boolean = DiagnosticPlatform.isDebugBuild(),
    val rangeMode: SyncRangeMode = SyncRangeMode.ROLLING_DAYS,
    val fromDate: String = DiagnosticPlatform.shiftLocalDate(DiagnosticPlatform.currentLocalDate(), -1),
    val toDate: String = DiagnosticPlatform.shiftLocalDate(DiagnosticPlatform.currentLocalDate(), -1),
    /** Empty until prefs load — rows render only once. */
    val enabledMetrics: Set<String> = emptySet(),
    /** False until the first hot-snapshot emission — screens hold skeleton. */
    val prefsReady: Boolean = false,
    val progress: SyncProgress = SyncProgress(),
    val readinessChecked: Boolean = false,
    val recentHistory: List<DiagnosticSyncReport> = emptyList(),
) {
    val visibleMetrics: List<SyncMetric>
        get() = SyncMetric.entries.filter { it.key in enabledMetrics }

    val latestFailedMetrics: List<String>
        get() = recentHistory.firstOrNull()?.failedMetrics.orEmpty()
}

/**
 * Foreground sync UI: observes shared [SyncCoordinator] + repository progress.
 * Does **not** own single-flight — [SyncCoordinator.run] is the only gate.
 */
class SyncViewModel(
    private val repository: HealthRepository,
    private val healthAvailability: HealthAvailability,
    private val healthPermissions: HealthPermissionRequester,
    private val syncPreferences: SyncPreferences,
    private val syncCoordinator: SyncCoordinator,
    private val diagnosticHistory: DiagnosticHistoryStore,
) : ViewModel() {

    private val local = MutableStateFlow(
        LocalSyncState(healthServiceName = healthAvailability.healthServiceName()),
    )

    val uiState: StateFlow<SyncUiState> = combine(
        local,
        repository.syncProgress,
        syncPreferences.snapshot,
        syncCoordinator.isRunning,
        diagnosticHistory.syncHistory,
    ) { local, progress, snap, running, history ->
        SyncUiState(
            // App-wide: still true after leaving and re-entering Sync.
            isSyncing = running,
            healthAvailable = local.healthAvailable,
            availabilityHint = local.availabilityHint,
            permissionError = local.permissionError,
            outcomeMessage = local.outcomeMessage,
            outcomeIsWarning = local.outcomeIsWarning,
            healthServiceName = local.healthServiceName,
            rangeDays = snap.syncRangeDays,
            dryRunMode = snap.dryRunMode,
            rangeMode = local.rangeMode,
            fromDate = local.fromDate,
            toDate = local.toDate,
            enabledMetrics = snap.enabledMetrics,
            prefsReady = snap.ready,
            progress = progress,
            readinessChecked = local.readinessChecked,
            recentHistory = history.take(10),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SyncUiState(
            healthServiceName = healthAvailability.healthServiceName(),
            isSyncing = syncCoordinator.isRunning.value,
        ),
    )

    init {
        viewModelScope.launch {
            checkHealthReadiness()
        }
    }

    fun startSync() {
        viewModelScope.launch {
            // Fast path — coordinator still enforces single-flight.
            if (syncCoordinator.isRunning.value) return@launch
            runSync()
        }
    }

    fun retryFailedMetrics() {
        val failed = uiState.value.latestFailedMetrics
        if (failed.isEmpty()) return
        viewModelScope.launch {
            if (syncCoordinator.isRunning.value) return@launch
            runSync(metricsOverride = failed.toSet(), trigger = "RETRY_FAILED")
        }
    }

    fun setDryRun(enabled: Boolean) {
        viewModelScope.launch {
            syncPreferences.setDryRunMode(enabled)
        }
    }

    fun setRangeMode(mode: SyncRangeMode) {
        local.update { it.copy(rangeMode = mode) }
    }

    fun shiftFromDate(deltaDays: Int) {
        local.update {
            val next = DiagnosticPlatform.shiftLocalDate(it.fromDate, deltaDays)
            it.copy(
                fromDate = next,
                toDate = if (it.rangeMode == SyncRangeMode.SINGLE_DATE) next else it.toDate,
            )
        }
    }

    fun shiftToDate(deltaDays: Int) {
        local.update { it.copy(toDate = DiagnosticPlatform.shiftLocalDate(it.toDate, deltaDays)) }
    }

    fun toggleMetric(key: String, enabled: Boolean) {
        viewModelScope.launch {
            syncPreferences.setMetricEnabled(key, enabled)
        }
    }

    fun openHealthService() {
        viewModelScope.launch {
            try {
                healthPermissions.requestPermissions()
            } catch (_: Exception) {
                // Denied / failed — open Settings or Health Connect below.
            }
            if (!healthAvailability.hasWritePermissions()) {
                healthAvailability.openHealthService()
            }
            checkHealthReadiness()
        }
    }

    fun stateFor(progress: SyncProgress, key: String): SyncState = when (key) {
        "heart_rate" -> progress.heartRate
        "resting_heart_rate" -> progress.restingHeartRate
        "sleep" -> progress.sleep
        "hrv" -> progress.hrv
        "steps" -> progress.steps
        "distance" -> progress.distance
        "active_calories" -> progress.activeCalories
        "spo2" -> progress.spo2
        "weight" -> progress.weight
        "workouts" -> progress.workouts
        "blood_pressure" -> progress.bloodPressure
        "temperature" -> progress.temperature
        "vo2_max" -> progress.vo2Max
        else -> SyncState.Idle
    }

    /** Health check only — never auto-starts sync on screen enter (spam-safe). */
    private suspend fun checkHealthReadiness() {
        try {
            val available = healthAvailability.isAvailable()
            val hint = healthAvailability.availabilityHint()
            val perms = if (available) {
                try {
                    healthAvailability.hasWritePermissions()
                } catch (_: Exception) {
                    true
                }
            } else {
                false
            }
            local.update {
                it.copy(
                    healthAvailable = available,
                    availabilityHint = when {
                        !available -> hint
                        !perms -> hint
                            ?: L10n.text(L10n.healthPermissionsIncomplete)
                        else -> null
                    },
                    readinessChecked = true,
                )
            }
        } catch (_: Exception) {
            local.update {
                it.copy(
                    healthAvailable = false,
                    availabilityHint = L10n.text(L10n.healthNotAvailable),
                    readinessChecked = true,
                )
            }
        }
    }

    private suspend fun runSync(
        metricsOverride: Set<String>? = null,
        trigger: String = "MANUAL",
    ) {
        local.update {
            it.copy(
                permissionError = null,
                outcomeMessage = null,
                outcomeIsWarning = false,
            )
        }
        val loc = local.value
        val (customFromIso, customToIso, dateLabel) = when (loc.rangeMode) {
            SyncRangeMode.ROLLING_DAYS -> Triple(null, null, null)
            SyncRangeMode.SINGLE_DATE -> {
                val (s, e) = DiagnosticPlatform.localDateRangeToEpochSeconds(loc.fromDate, loc.fromDate)
                Triple(
                    DiagnosticPlatform.formatEpochIsoUtc(s),
                    DiagnosticPlatform.formatEpochIsoUtc(e),
                    loc.fromDate,
                )
            }
            SyncRangeMode.DATE_RANGE -> {
                val (s, e) = DiagnosticPlatform.localDateRangeToEpochSeconds(loc.fromDate, loc.toDate)
                Triple(
                    DiagnosticPlatform.formatEpochIsoUtc(s),
                    DiagnosticPlatform.formatEpochIsoUtc(e),
                    "${loc.fromDate}..${loc.toDate}",
                )
            }
        }
        try {
            when (
                val outcome = syncCoordinator.run(
                    requestHealthPermissions = !uiState.value.dryRunMode,
                    resetProgress = metricsOverride == null,
                    userInitiated = true,
                    customFromIso = customFromIso,
                    customToIso = customToIso,
                    enabledMetricsOverride = metricsOverride,
                    dateLabel = dateLabel,
                    trigger = trigger,
                )
            ) {
                SyncOutcome.AlreadyRunning -> {
                    // Another caller owns the run; UI already shows isSyncing via coordinator.
                }
                is SyncOutcome.Failed ->
                    local.update {
                        it.copy(
                            permissionError = outcome.message ?: L10n.text(L10n.syncFailed),
                            outcomeMessage = null,
                        )
                    }
                SyncOutcome.HealthUnavailable ->
                    local.update {
                        it.copy(
                            healthAvailable = false,
                            permissionError = L10n.textFmt(L10n.syncHealthUnavailable, it.healthServiceName),
                        )
                    }
                SyncOutcome.NotLoggedIn ->
                    local.update { it.copy(permissionError = L10n.text(L10n.syncNotLoggedIn)) }
                SyncOutcome.Skipped ->
                    local.update {
                        it.copy(outcomeMessage = L10n.text(L10n.syncNothingToSync))
                    }
                SyncOutcome.Success ->
                    local.update {
                        it.copy(
                            outcomeMessage = L10n.text(L10n.syncAllMetricsSynced),
                            outcomeIsWarning = false,
                        )
                    }
                is SyncOutcome.PartialSuccess ->
                    local.update {
                        it.copy(
                            outcomeMessage = outcome.summary,
                            outcomeIsWarning = true,
                        )
                    }
            }
        } finally {
            // Refresh Health Connect / HealthKit readiness after a permission prompt.
            try {
                val available = healthAvailability.isAvailable()
                val hint = healthAvailability.availabilityHint()
                val perms = healthAvailability.hasWritePermissions()
                local.update {
                    it.copy(
                        healthAvailable = available,
                        availabilityHint = when {
                            !available -> hint
                            !perms -> hint
                                ?: L10n.text(L10n.healthPermissionsIncomplete)
                            else -> null
                        },
                    )
                }
            } catch (_: Exception) {
                // Keep previous readiness.
            }
        }
    }

    private data class LocalSyncState(
        val healthAvailable: Boolean = true,
        val availabilityHint: String? = null,
        val permissionError: String? = null,
        val outcomeMessage: String? = null,
        val outcomeIsWarning: Boolean = false,
        val healthServiceName: String = "",
        val readinessChecked: Boolean = false,
        val rangeMode: SyncRangeMode = SyncRangeMode.ROLLING_DAYS,
        val fromDate: String = DiagnosticPlatform.shiftLocalDate(DiagnosticPlatform.currentLocalDate(), -1),
        val toDate: String = DiagnosticPlatform.shiftLocalDate(DiagnosticPlatform.currentLocalDate(), -1),
    )
}
