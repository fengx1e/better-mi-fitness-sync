package com.bettermifitness.sync.data.repository

import com.bettermifitness.sync.data.MiSessionManager
import com.bettermifitness.sync.data.SessionRefreshResult
import com.bettermifitness.sync.data.api.ActiveCaloriesSample
import com.bettermifitness.sync.data.api.DistanceSample
import com.bettermifitness.sync.data.api.FitnessResponse
import com.bettermifitness.sync.data.api.HeartRateEntry
import com.bettermifitness.sync.data.api.HeartRateSample
import com.bettermifitness.sync.data.api.HrvSample
import com.bettermifitness.sync.data.api.SleepEntry
import com.bettermifitness.sync.data.api.SleepSession
import com.bettermifitness.sync.data.api.SpO2Sample
import com.bettermifitness.sync.data.api.StepsRecord
import com.bettermifitness.sync.data.api.WeightMeasurement
import com.bettermifitness.sync.data.api.WorkoutSession
import com.bettermifitness.sync.data.parse.MiFitnessParsers
import com.bettermifitness.sync.data.parse.toRaw
import com.bettermifitness.sync.data.preferences.SyncPreferences
import com.bettermifitness.sync.diagnostic.DiagnosticAnalyzer
import com.bettermifitness.sync.diagnostic.DiagnosticHistoryStore
import com.bettermifitness.sync.diagnostic.DiagnosticPlatform
import com.bettermifitness.sync.diagnostic.DiagnosticSyncMode
import com.bettermifitness.sync.diagnostic.DiagnosticSyncReport
import com.bettermifitness.sync.diagnostic.MetricSyncTrace
import com.bettermifitness.sync.diagnostic.PlannedHcRecord
import com.bettermifitness.sync.diagnostic.StepsPipelineBreakdown
import com.bettermifitness.sync.health.HealthDataNormalizer
import com.bettermifitness.sync.health.HealthStore
import com.bettermifitness.sync.health.HealthTimePolicy
import com.bettermifitness.sync.hub.HubAggregator
import com.bettermifitness.sync.hub.withCachedHeartRate
import com.mifitness.miclient.api.MiApiException
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

data class SyncProgress(
    val heartRate: SyncState = SyncState.Idle,
    val restingHeartRate: SyncState = SyncState.Idle,
    val sleep: SyncState = SyncState.Idle,
    val hrv: SyncState = SyncState.Idle,
    val steps: SyncState = SyncState.Idle,
    val distance: SyncState = SyncState.Idle,
    val activeCalories: SyncState = SyncState.Idle,
    val spo2: SyncState = SyncState.Idle,
    val weight: SyncState = SyncState.Idle,
    val workouts: SyncState = SyncState.Idle,
    val bloodPressure: SyncState = SyncState.Idle,
    val temperature: SyncState = SyncState.Idle,
    val vo2Max: SyncState = SyncState.Idle,
)

sealed class SyncState {
    data object Idle : SyncState()
    data object InProgress : SyncState()
    data class Success(val count: Int) : SyncState()
    data class Error(val message: String) : SyncState()
}

private fun SyncProgress.withMetric(metric: String, state: SyncState): SyncProgress = when (metric) {
    "heartRate" -> copy(heartRate = state)
    "restingHeartRate" -> copy(restingHeartRate = state)
    "sleep" -> copy(sleep = state)
    "hrv" -> copy(hrv = state)
    "steps" -> copy(steps = state)
    "distance" -> copy(distance = state)
    "activeCalories" -> copy(activeCalories = state)
    "spo2" -> copy(spo2 = state)
    "weight" -> copy(weight = state)
    "workouts" -> copy(workouts = state)
    "bloodPressure" -> copy(bloodPressure = state)
    "temperature" -> copy(temperature = state)
    "vo2Max" -> copy(vo2Max = state)
    else -> this
}

/**
 * Orchestrates Mi fetch → parse → platform health write.
 * Each metric fails independently; one bad metric does not abort the rest.
 * On [MiApiException.AuthExpired], attempts a single passToken refresh for the whole run.
 *
 * Weight is bidirectional latest-only (sparse weigh-ins) — newest timestamp wins
 * regardless of sync window. Body-fat rides with weight when present but is not
 * a separate bidirectional metric (Mi has no standalone body-fat input). Other metrics remain window-based.
 */
class HealthRepository(
    private val session: MiSessionManager,
    private val healthWriter: HealthStore,
    private val diagnosticHistory: DiagnosticHistoryStore? = null,
    private val hubAggregator: HubAggregator? = null,
) : HealthSyncRunner {
    override val syncProgress: StateFlow<SyncProgress>
        field = MutableStateFlow(SyncProgress())
    private val api get() = session.api

    private var sawAuthFailure = false
    private var lastRefreshUserMessage: String? = null
    private var lastRefreshRetryable: Boolean = false
    private val retryableFailures = mutableListOf<Boolean>()
    private val stateMutex = Mutex()
    private val sharedRefresh = SharedAuthRefresh { session.refreshSessionDetailed() }
    // Bound concurrent Mi requests so parallel metrics cannot trigger rate limits.
    private val fetchSemaphore = Semaphore(MAX_CONCURRENT_FETCHES)
    private var currentDryRun: Boolean = false
    private val currentTraces = linkedMapOf<String, MetricSyncTrace>()
    private var currentStepsBreakdown: StepsPipelineBreakdown? = null
    private var hubSteps: List<StepsRecord> = emptyList()
    private var hubDistance: List<DistanceSample> = emptyList()
    private var hubCalories: List<ActiveCaloriesSample> = emptyList()
    private var hubSleep: List<SleepSession> = emptyList()
    private var hubHr: List<HeartRateSample> = emptyList()
    private var hubRhr: List<HeartRateSample> = emptyList()
    private var hubSpo2: List<SpO2Sample> = emptyList()
    private var hubWeight: List<WeightMeasurement> = emptyList()
    private var hubHrv: List<HrvSample> = emptyList()
    private var hubWorkouts: List<WorkoutSession> = emptyList()

    override suspend fun syncAll(
        from: String,
        to: String,
        enabled: Set<String>,
    ): SyncRunResult = syncAllWithOptions(
        from = from,
        to = to,
        enabled = enabled,
        dryRun = false,
        trigger = "SYNC",
        dateLabel = null,
    )

    override suspend fun syncAllWithOptions(
        from: String,
        to: String,
        enabled: Set<String>,
        dryRun: Boolean,
        trigger: String,
        dateLabel: String?,
    ): SyncRunResult {
        val startedAt = Clock.System.now()
        sharedRefresh.reset()
        sawAuthFailure = false
        lastRefreshUserMessage = null
        lastRefreshRetryable = false
        retryableFailures.clear()
        currentDryRun = dryRun
        stateMutex.withLock {
            currentTraces.clear()
            currentStepsBreakdown = null
            hubSteps = emptyList()
            hubDistance = emptyList()
            hubCalories = emptyList()
            hubSleep = emptyList()
            hubHr = emptyList()
            hubRhr = emptyList()
            hubSpo2 = emptyList()
            hubWeight = emptyList()
            hubHrv = emptyList()
            hubWorkouts = emptyList()
        }
        syncProgress.value = SyncProgress()

        DiagnosticPlatform.log(
            "SYNC_START",
            mapOf(
                "mode" to if (dryRun) "DRY_RUN" else "LIVE",
                "trigger" to trigger,
                "dateLabel" to dateLabel,
                "from" to from,
                "to" to to,
                "metrics" to enabled.sorted().joinToString(","),
                "pkg" to DiagnosticPlatform.appPackageName(),
            ),
        )

        supervisorScope {
            val resting = if ("resting_heart_rate" in enabled) {
                async { syncRestingHeartRate(from, to) }
            } else null
            // Sleep rows are fetched once and shared with HRV (derived from sleep payloads).
            // Modern segments plus legacy watch reports (APK FitnessPersistKey).
            val sleepRows = if ("sleep" in enabled || "hrv" in enabled) {
                async {
                    fetchSemaphore.withPermit {
                        api.getLatest("sleep,watch_night_sleep,watch_daytime_sleep", limit = 30)
                    }
                }
            } else null
            // Steps rows are fetched once and shared with distance (same minute stream).
            val stepsRows = if ("steps" in enabled || "distance" in enabled) {
                async {
                    fetchSemaphore.withPermit { fetchAllByTime("steps", from, to) }
                }
            } else null
            // Workouts parsed once for the steps/distance/calories overlap correction
            // (issue #51): the hourly streams already contain workout-period values.
            // Isolated failure: a fetch error only skips the correction, and the
            // workouts metric still fetches independently below.
            val overlapWorkouts = if ("workouts" in enabled &&
                ("steps" in enabled || "distance" in enabled || "active_calories" in enabled)
            ) {
                async {
                    try {
                        fetchSemaphore.withPermit {
                            MiFitnessParsers.parseWorkouts(api.getSportRecordsByTime(from, to))
                        }
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            } else null
            // HR rows (continuous plus manual spot checks) fetched once, shared with workouts.
            val hrRows = if ("heart_rate" in enabled || "workouts" in enabled) {
                async {
                    fetchSemaphore.withPermit {
                        try {
                            fetchAllByTime("heart_rate", from, to)
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }
                }
            } else null
            val hrManualRows = if ("heart_rate" in enabled || "workouts" in enabled) {
                async {
                    fetchSemaphore.withPermit {
                        try {
                            fetchAllByTime("single_heart_rate", from, to)
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }
                }
            } else null
            val hrManualLatest = if ("heart_rate" in enabled) {
                async {
                    try {
                        fetchSemaphore.withPermit {
                            api.getLatest("single_heart_rate", limit = 30)
                        }.result?.dataList.orEmpty()
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            } else null
            val heartRate = if ("heart_rate" in enabled) {
                async { syncHeartRate(hrRows!!, hrManualRows!!, hrManualLatest!!) }
            } else null
            val sleep = if ("sleep" in enabled) {
                async { syncSleep(sleepRows!!) }
            } else null
            // HRV is derived from sleep payloads (no separate Mi key); empty = non-capable device.
            val hrv = if ("hrv" in enabled) {
                async { syncHrv(sleepRows!!) }
            } else null
            val steps = if ("steps" in enabled) {
                async { syncSteps(stepsRows!!, overlapWorkouts) }
            } else null
            val distance = if ("distance" in enabled) {
                async { syncDistance(stepsRows!!, overlapWorkouts) }
            } else null
            val calories = if ("active_calories" in enabled) {
                async { syncActiveCalories(from, to, overlapWorkouts) }
            } else null
            val spo2 = if ("spo2" in enabled) {
                async { syncSpO2(from, to) }
            } else null
            val weight = if ("weight" in enabled) {
                async { syncWeightBidirectional() }
            } else null
            val workouts = if ("workouts" in enabled) {
                async { syncWorkouts(from, to, hrRows!!, hrManualRows!!) }
            } else null
            val bloodPressure = if ("blood_pressure" in enabled) {
                async { syncBloodPressure(from, to) }
            } else null
            val temperature = if ("temperature" in enabled) {
                async { syncTemperature(from, to) }
            } else null
            val vo2Max = if ("vo2_max" in enabled) {
                async { syncVo2Max(from, to) }
            } else null
            listOfNotNull(
                resting,
                heartRate,
                sleep,
                hrv,
                steps,
                distance,
                calories,
                spo2,
                weight,
                workouts,
                bloodPressure,
                temperature,
                vo2Max,
            ).forEach { it.await() }
            sleepRows?.await()
            stepsRows?.await()
            overlapWorkouts?.await()
            hrRows?.await()
            hrManualRows?.await()
            hrManualLatest?.await()
        }

        val runResult = SyncRunResult.from(
            progress = syncProgress.value,
            metricKeys = enabled,
            retryableFlags = retryableFailures.toList(),
            authFailure = sawAuthFailure,
        )
        val finishedAt = Clock.System.now()
        val durationMs = (finishedAt - startedAt).inWholeMilliseconds.coerceAtLeast(0L)
        val tracesCopy = stateMutex.withLock { currentTraces.toMap() }
        val stepsBd = stateMutex.withLock { currentStepsBreakdown }
        val failedKeys = tracesCopy.values.filter { it.error != null }.map { it.metricKey }
        val statusText = when {
            runResult.isEmpty -> "skipped"
            runResult.isFullSuccess -> if (dryRun) "dry_run_ok" else "success"
            runResult.isPartialSuccess -> "partial_success"
            else -> "failed"
        }
        val report = DiagnosticSyncReport(
            runId = "run-${startedAt.toEpochMilliseconds()}",
            startedAtIso = startedAt.toString(),
            finishedAtIso = finishedAt.toString(),
            durationMs = durationMs,
            mode = if (dryRun) DiagnosticSyncMode.DRY_RUN else DiagnosticSyncMode.LIVE,
            trigger = trigger,
            fromIso = from,
            toIso = to,
            dateLabel = dateLabel,
            enabledMetrics = enabled.sorted(),
            status = statusText,
            errorSummary = runResult.errorMessages.takeIf { it.isNotEmpty() }?.joinToString("; "),
            failedMetrics = failedKeys,
            metricTraces = tracesCopy,
            stepsBreakdown = stepsBd,
        )
        diagnosticHistory?.recordSyncReport(report)
        persistAndUploadHubData(
            dryRun = dryRun, succeeded = runResult.succeeded,
            sportRecordsChecked = !dryRun && "workouts" in enabled && "workouts" !in failedKeys,
        )
        DiagnosticPlatform.log(
            "SYNC_END",
            mapOf(
                "runId" to report.runId,
                "mode" to report.mode,
                "status" to statusText,
                "durationMs" to durationMs,
                "succeeded" to runResult.succeeded,
                "failed" to runResult.failed,
                "failedMetrics" to failedKeys.joinToString(","),
            ),
        )
        return runResult
    }

    suspend fun syncRestingHeartRate(from: String, to: String) {
        runMetric("restingHeartRate", "resting_heart_rate") {
            val response = fetchSemaphore.withPermit { api.getLatest("resting_heart_rate", limit = 30) }
            val raw = response.result?.dataList.orEmpty().map { it.toRaw() }
            val samples = MiFitnessParsers.parseRestingHeartRateSamples(raw)
            val clean = HealthDataNormalizer.normalizeHeartRate(samples)
            stateMutex.withLock { hubRhr = clean }
            if (clean.isNotEmpty() && !currentDryRun) healthWriter.writeRestingHeartRate(samples)
            recordTrace(
                metricKey = "resting_heart_rate",
                rawCount = raw.size,
                parsedCount = samples.size,
                normalizedCount = clean.size,
                summaryValue = clean.lastOrNull()?.let { "${it.bpm} bpm" } ?: "0",
            )
            samples.size
        }
    }

    suspend fun syncHeartRate(from: String, to: String) {
        runMetric("heartRate") {
            // Continuous stream plus manual spot checks (APK ManualHr = single_heart_rate,
            // same HrItem shape, merged in FitnessSummaryConnector.TABLE_HEART_RATE).
            val byTime = fetchAllByTime("heart_rate", from, to).map { it.toRaw() }
            val manualByTime = try {
                fetchAllByTime("single_heart_rate", from, to).map { it.toRaw() }
            } catch (_: Exception) {
                emptyList()
            }
            val manualLatest = try {
                api.getLatest("single_heart_rate", limit = 30).result?.dataList.orEmpty()
                    .map { it.toRaw() }
            } catch (_: Exception) {
                emptyList()
            }
            val samples = MiFitnessParsers.parseHeartRateSamples(byTime + manualByTime + manualLatest)
            if (samples.isNotEmpty()) healthWriter.writeHeartRate(samples)
            samples.size
        }
    }

    private suspend fun syncHeartRate(
        hrRows: kotlinx.coroutines.Deferred<List<HeartRateEntry>>,
        hrManualRows: kotlinx.coroutines.Deferred<List<HeartRateEntry>>,
        hrManualLatest: kotlinx.coroutines.Deferred<List<SleepEntry>>,
    ) {
        runMetric("heartRate", "heart_rate") {
            val raw = hrRows.await().map { it.toRaw() } +
                hrManualRows.await().map { it.toRaw() } +
                hrManualLatest.await().map { it.toRaw() }
            val samples = MiFitnessParsers.parseHeartRateSamples(raw)
            stateMutex.withLock { hubHr = HealthDataNormalizer.normalizeHeartRate(samples) }
            val nowSec = HealthTimePolicy.nowEpochSeconds()
            val planned = DiagnosticAnalyzer.buildPlannedHrSummary(
                samples,
                nowSec,
                if (currentDryRun) "DRY_RUN" else "UPSERTED",
            )
            if (samples.isNotEmpty() && !currentDryRun) healthWriter.writeHeartRate(samples)
            recordTrace(
                metricKey = "heart_rate",
                rawCount = raw.size,
                parsedCount = samples.size,
                normalizedCount = planned.size,
                summaryValue = "${samples.size} samples (${planned.size} 5m windows)",
                plannedRecords = planned.take(80),
            )
            samples.size
        }
    }

    suspend fun syncSleep(from: String, to: String) {
        runMetric("sleep") {
            // Modern segments plus legacy watch reports (APK FitnessPersistKey).
            val response = api.getLatest("sleep,watch_night_sleep,watch_daytime_sleep", limit = 30)
            val sessions = MiFitnessParsers.parseSleepSessions(
                response.result?.dataList.orEmpty().map { it.toRaw() },
            )
            if (sessions.isNotEmpty()) healthWriter.writeSleep(sessions)
            sessions.size
        }
    }

    private suspend fun syncSleep(
        sleepRows: kotlinx.coroutines.Deferred<FitnessResponse<SleepEntry>>,
    ) {
        runMetric("sleep", "sleep") {
            val raw = sleepRows.await().result?.dataList.orEmpty().map { it.toRaw() }
            val sessions = MiFitnessParsers.parseSleepSessions(raw)
            stateMutex.withLock { hubSleep = HealthDataNormalizer.normalizeSleep(sessions) }
            val nowSec = HealthTimePolicy.nowEpochSeconds()
            val planned = DiagnosticAnalyzer.buildPlannedSleepRecords(
                sessions,
                nowSec,
                if (currentDryRun) "DRY_RUN" else "UPSERTED",
            )
            if (sessions.isNotEmpty() && !currentDryRun) healthWriter.writeSleep(sessions)
            recordTrace(
                metricKey = "sleep",
                rawCount = raw.size,
                parsedCount = sessions.size,
                normalizedCount = planned.size,
                summaryValue = "${planned.size} sessions",
                plannedRecords = planned,
            )
            sessions.size
        }
    }

    /**
     * Overnight HRV from sleep JSON (`avg_hrv`). Queries the same merged sleep
     * keys — devices without HRV simply yield 0 samples (success).
     */
    suspend fun syncHrv(from: String, to: String) {
        runMetric("hrv") {
            val response = api.getLatest("sleep,watch_night_sleep,watch_daytime_sleep", limit = 30)
            val samples = MiFitnessParsers.parseHrvSamples(
                response.result?.dataList.orEmpty().map { it.toRaw() },
            )
            if (samples.isNotEmpty()) healthWriter.writeHrv(samples)
            samples.size
        }
    }

    private suspend fun syncHrv(
        sleepRows: kotlinx.coroutines.Deferred<FitnessResponse<SleepEntry>>,
    ) {
        runMetric("hrv", "hrv") {
            val raw = sleepRows.await().result?.dataList.orEmpty().map { it.toRaw() }
            val samples = MiFitnessParsers.parseHrvSamples(raw)
            stateMutex.withLock { hubHrv = HealthDataNormalizer.normalizeHrv(samples) }
            if (samples.isNotEmpty() && !currentDryRun) healthWriter.writeHrv(samples)
            recordTrace(
                metricKey = "hrv",
                rawCount = raw.size,
                parsedCount = samples.size,
                normalizedCount = samples.size,
                summaryValue = "${samples.size} samples",
            )
            samples.size
        }
    }

    suspend fun syncSteps(from: String, to: String) {
        runMetric("steps", "steps") {
            val records = MiFitnessParsers.parseMinuteSteps(
                fetchAllByTime("steps", from, to).map { it.toRaw() },
            )
            if (records.isNotEmpty() && !currentDryRun) healthWriter.writeSteps(records)
            records.size
        }
    }

    private suspend fun syncSteps(
        stepsRows: kotlinx.coroutines.Deferred<List<HeartRateEntry>>,
        overlapWorkouts: kotlinx.coroutines.Deferred<List<WorkoutSession>>? = null,
    ) {
        runMetric("steps", "steps") {
            val raw = stepsRows.await().map { it.toRaw() }
            val workouts = overlapWorkouts?.await().orEmpty()
            val nowSec = HealthTimePolicy.nowEpochSeconds()
            val breakdown = DiagnosticAnalyzer.analyzeStepsPipeline(raw, workouts, nowSec)
            stateMutex.withLock { currentStepsBreakdown = breakdown }
            // Minute-level deduplicated steps (30-min multi-sid fusion, preserving active
            // 1-minute intervals so Health Connect deduplicates accurately with phone sensors).
            val records = MiFitnessParsers.parseMinuteSteps(raw)
            // Minute stream already contains workout-period steps; subtract the overlap
            // so Health totals don't double-count the per-workout step records (issue #51).
            val adjusted = HealthDataNormalizer.subtractWorkoutSteps(records, workouts)
            stateMutex.withLock { hubSteps = HealthDataNormalizer.normalizeSteps(records) }
            val planned = DiagnosticAnalyzer.buildPlannedStepRecords(
                adjusted,
                nowSec,
                if (currentDryRun) "DRY_RUN" else "UPSERTED",
            )
            DiagnosticPlatform.log(
                "STEPS_SYNC_PLAN",
                mapOf(
                    "dryRun" to currentDryRun,
                    "rawRows" to breakdown.rawRowCount,
                    "rawSum" to breakdown.rawSumSteps,
                    "sids" to breakdown.bySource.joinToString(",") { "${it.sid}:${it.totalSteps}" },
                    "crossSidOverlaps" to breakdown.crossSidOverlapTimestampCount,
                    "sameSidDups" to breakdown.sameSidDuplicateTimestampCount,
                    "dedupBeforeWorkout" to breakdown.hourlySumBeforeWorkoutAdjust,
                    "dedupAfterWorkout" to breakdown.hourlySumAfterWorkoutAdjust,
                    "workoutSteps" to breakdown.workoutTotalStepsSum,
                    "plannedHcRecords" to planned.size,
                ),
            )
            if (adjusted.isNotEmpty() && !currentDryRun) healthWriter.writeSteps(adjusted)
            recordTrace(
                metricKey = "steps",
                rawCount = raw.size,
                parsedCount = records.size,
                normalizedCount = planned.size,
                summaryValue = "raw=${breakdown.rawSumSteps}, " +
                    "dedup=${breakdown.hourlySumAfterWorkoutAdjust} (${planned.size} min), " +
                    "workout=${breakdown.workoutTotalStepsSum}",
                plannedRecords = planned,
            )
            adjusted.size
        }
    }

    suspend fun syncDistance(from: String, to: String) {
        runMetric("distance") {
            // Distance is embedded on the steps minute stream (bridge parity).
            val samples = MiFitnessParsers.parseHourlyDistanceFromSteps(
                fetchAllByTime("steps", from, to).map { it.toRaw() },
            )
            if (samples.isNotEmpty()) healthWriter.writeDistance(samples)
            samples.size
        }
    }

    private suspend fun syncDistance(
        stepsRows: kotlinx.coroutines.Deferred<List<HeartRateEntry>>,
        overlapWorkouts: kotlinx.coroutines.Deferred<List<WorkoutSession>>? = null,
    ) {
        runMetric("distance", "distance") {
            // Distance is embedded on the steps minute stream (bridge parity).
            val raw = stepsRows.await().map { it.toRaw() }
            val samples = MiFitnessParsers.parseHourlyDistanceFromSteps(raw)
            val adjusted = HealthDataNormalizer.subtractWorkoutDistance(
                samples,
                overlapWorkouts?.await().orEmpty(),
            )
            stateMutex.withLock { hubDistance = HealthDataNormalizer.normalizeDistance(samples) }
            val planned = DiagnosticAnalyzer.buildPlannedDistanceRecords(
                adjusted,
                HealthTimePolicy.nowEpochSeconds(),
                if (currentDryRun) "DRY_RUN" else "UPSERTED",
            )
            if (adjusted.isNotEmpty() && !currentDryRun) healthWriter.writeDistance(adjusted)
            recordTrace(
                metricKey = "distance",
                rawCount = raw.size,
                parsedCount = samples.size,
                normalizedCount = planned.size,
                summaryValue = "${DiagnosticAnalyzer.formatDouble1(planned.sumOf { it.numericValue ?: 0.0 })} m",
                plannedRecords = planned,
            )
            adjusted.size
        }
    }

    private suspend fun syncActiveCalories(
        from: String,
        to: String,
        overlapWorkouts: kotlinx.coroutines.Deferred<List<WorkoutSession>>? = null,
    ) {
        runMetric("activeCalories", "active_calories") {
            val raw = fetchSemaphore.withPermit { fetchAllByTime("calories", from, to) }
                .map { it.toRaw() }
            val samples = MiFitnessParsers.parseHourlyActiveCalories(raw)
            val adjusted = HealthDataNormalizer.subtractWorkoutCalories(
                samples,
                overlapWorkouts?.await().orEmpty(),
            )
            stateMutex.withLock { hubCalories = HealthDataNormalizer.normalizeActiveCalories(adjusted) }
            val planned = DiagnosticAnalyzer.buildPlannedActiveCaloriesRecords(
                adjusted,
                HealthTimePolicy.nowEpochSeconds(),
                if (currentDryRun) "DRY_RUN" else "UPSERTED",
            )
            if (adjusted.isNotEmpty() && !currentDryRun) healthWriter.writeActiveCalories(adjusted)
            recordTrace(
                metricKey = "active_calories",
                rawCount = raw.size,
                parsedCount = samples.size,
                normalizedCount = planned.size,
                summaryValue = "${DiagnosticAnalyzer.formatDouble1(planned.sumOf { it.numericValue ?: 0.0 })} kcal",
                plannedRecords = planned,
            )
            adjusted.size
        }
    }

    suspend fun syncSpO2(from: String, to: String) {
        runMetric("spo2", "spo2") {
            // Continuous stream plus legacy manual spot checks (APK ManualSpo2).
            val byTime = fetchSemaphore.withPermit { fetchAllByTime("spo2", from, to) }
                .map { it.toRaw() }
            val manualByTime = try {
                fetchSemaphore.withPermit { fetchAllByTime("single_spo2", from, to) }
                    .map { it.toRaw() }
            } catch (_: Exception) {
                emptyList()
            }
            val manualLatest = try {
                fetchSemaphore.withPermit { api.getLatest("single_spo2", limit = 30) }
                    .result?.dataList.orEmpty().map { it.toRaw() }
            } catch (_: Exception) {
                emptyList()
            }
            val raw = byTime + manualByTime + manualLatest
            val samples = MiFitnessParsers.parseSpO2Samples(raw)
            stateMutex.withLock { hubSpo2 = HealthDataNormalizer.normalizeSpO2(samples) }
            val planned = DiagnosticAnalyzer.buildPlannedSpo2Records(
                samples,
                HealthTimePolicy.nowEpochSeconds(),
                if (currentDryRun) "DRY_RUN" else "UPSERTED",
            )
            if (samples.isNotEmpty() && !currentDryRun) healthWriter.writeSpO2(samples)
            recordTrace(
                metricKey = "spo2",
                rawCount = raw.size,
                parsedCount = samples.size,
                normalizedCount = planned.size,
                summaryValue = "${planned.size} samples",
                plannedRecords = planned.take(80),
            )
            samples.size
        }
    }

    private suspend fun syncWeightBidirectional() {
        runMetric("weight", "weight") {
            val miLatest = getMiLatestWeight()
            val hcLatest = try { healthWriter.readLatestWeight() } catch (_: Exception) { null }
            val bestWeight = listOfNotNull(miLatest, hcLatest).maxByOrNull { it.timestamp }
            if (bestWeight != null) stateMutex.withLock { hubWeight = listOf(bestWeight) }
            if (currentDryRun) {
                recordTrace(
                    metricKey = "weight",
                    rawCount = if (miLatest != null) 1 else 0,
                    parsedCount = if (miLatest != null) 1 else 0,
                    normalizedCount = if (miLatest != null) 1 else 0,
                    summaryValue = "DRY_RUN mi=${miLatest?.weightKg}kg / hc=${hcLatest?.weightKg}kg",
                )
                return@runMetric if (miLatest != null || hcLatest != null) 1 else 0
            }
            // LWW comparison below; HealthStore filters self-written loop records.
            // Both empty
            if (miLatest == null && hcLatest == null) return@runMetric 0

            // Only one side has data
            if (miLatest == null && hcLatest != null) {
                // HC newer -> Mi
                val ok = api.uploadWeight(hcLatest)
                return@runMetric if (ok) 1 else throw IllegalStateException("Mi weight upload failed")
            }
            if (miLatest != null && hcLatest == null) {
                healthWriter.writeWeight(listOf(miLatest))
                return@runMetric 1
            }

            // Both present — LWW
            val mi = miLatest!!
            val hc = hcLatest!!
            val deltaSec = hc.timestamp - mi.timestamp
            val weightDiff = kotlin.math.abs(hc.weightKg - mi.weightKg)
            // Same instant and effectively same weight -> already synced
            if (kotlin.math.abs(deltaSec) < 60 && weightDiff < 0.05) return@runMetric 0
            if (deltaSec > 60) {
                // HC newer -> Mi (preserve timestamp)
                val ok = api.uploadWeight(hc)
                if (!ok) throw IllegalStateException("Mi weight upload failed")
                1
            } else if (deltaSec < -60) {
                // Mi newer -> HC
                healthWriter.writeWeight(listOf(mi))
                1
            } else {
                // Within 60s threshold but different weight: treat larger timestamp as winner
                if (hc.timestamp > mi.timestamp) {
                    val ok = api.uploadWeight(hc)
                    if (!ok) throw IllegalStateException("Mi weight upload failed")
                    1
                } else if (mi.timestamp > hc.timestamp) {
                    healthWriter.writeWeight(listOf(mi))
                    1
                } else {
                    0
                }
            }
        }
    }

    /** Legacy window-based weight (kept for tests); now delegates to bidirectional. */
    suspend fun syncWeight(from: String, to: String) { syncWeightBidirectional() }

    private suspend fun getMiLatestWeight(): WeightMeasurement? {
        // Primary: getLatest (server-side latest regardless of time)
        val latestViaLatest = try {
            val res = fetchSemaphore.withPermit { api.getLatest("weight", limit = 5) }
            val list = MiFitnessParsers.parseWeightMeasurements(res.result?.dataList.orEmpty().map { it.toRaw() })
            HealthDataNormalizer.normalizeWeight(list).maxByOrNull { it.timestamp }
        } catch (_: Exception) { null }
        if (latestViaLatest != null) return latestViaLatest
        // Fallback: broad by-time window (covers legacy / CN quirks)
        return try {
            val nowSec = HealthTimePolicy.nowEpochSeconds()
            val from = "1970-01-01T00:00:00Z"
            val to = Clock.System.now().toString()
            val list = MiFitnessParsers.parseWeightMeasurements(
                fetchSemaphore.withPermit { fetchAllByTime("weight", from, to) }.map { it.toRaw() },
            )
            HealthDataNormalizer.normalizeWeight(list).maxByOrNull { it.timestamp }
        } catch (_: Exception) { null }
    }

    suspend fun syncWorkouts(from: String, to: String) {
        runMetric("workouts") {
            val parsed = MiFitnessParsers.parseWorkouts(
                api.getSportRecordsByTime(from, to),
            )
            // HR samples in range — attach as series when FDS record is sparse.
            // Include manual spot checks (single_heart_rate) like the main HR sync.
            val hrRaw = try {
                fetchAllByTime("heart_rate", from, to).map { it.toRaw() }
            } catch (_: Exception) {
                emptyList()
            }
            val hrManualRaw = try {
                fetchAllByTime("single_heart_rate", from, to).map { it.toRaw() }
            } catch (_: Exception) {
                emptyList()
            }
            val hrSamples = MiFitnessParsers.parseHeartRateSamples(hrRaw + hrManualRaw)
            val sessions = enrichWorkouts(parsed, hrSamples)
            if (sessions.isNotEmpty()) healthWriter.writeWorkouts(sessions)
            sessions.size
        }
    }

    private suspend fun syncWorkouts(
        from: String,
        to: String,
        hrRows: kotlinx.coroutines.Deferred<List<HeartRateEntry>>,
        hrManualRows: kotlinx.coroutines.Deferred<List<HeartRateEntry>>,
    ) {
        runMetric("workouts", "workouts") {
            val raw = fetchSemaphore.withPermit { api.getSportRecordsByTime(from, to) }
            val parsed = MiFitnessParsers.parseWorkouts(raw)
            // Shared HR rows including manual spot checks — attach when FDS is sparse.
            val hrSamples = MiFitnessParsers.parseHeartRateSamples(
                hrRows.await().map { it.toRaw() } + hrManualRows.await().map { it.toRaw() },
            )
            val sessions = if (currentDryRun) parsed else enrichWorkouts(parsed, hrSamples)
            stateMutex.withLock { hubWorkouts = sessions }
            val planned = DiagnosticAnalyzer.buildPlannedWorkoutRecords(
                sessions,
                HealthTimePolicy.nowEpochSeconds(),
                if (currentDryRun) "DRY_RUN" else "UPSERTED",
            )
            if (sessions.isNotEmpty() && !currentDryRun) healthWriter.writeWorkouts(sessions)
            recordTrace(
                metricKey = "workouts",
                rawCount = raw.size,
                parsedCount = parsed.size,
                normalizedCount = sessions.size,
                summaryValue = "${sessions.size} workouts (steps=${sessions.sumOf { it.totalSteps ?: 0 }})",
                plannedRecords = planned,
            )
            sessions.size
        }
    }

    /**
     * FDS GPS/record/recover + cloud HR overlap. Failures leave partial detail so summary still syncs.
     * One shared FDS client per sync (engine/TLS setup once, not per workout).
     */
    private suspend fun enrichWorkouts(
        sessions: List<WorkoutSession>,
        hrSamples: List<com.bettermifitness.sync.data.api.HeartRateSample>,
    ): List<WorkoutSession> {
        if (sessions.isEmpty()) return sessions
        val cached = try {
            hubAggregator?.cachedSportRecords(sessions).orEmpty()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            emptyMap()
        }
        val fds = com.mifitness.miclient.fds.FdsClient(api.dataClient())
        try {
            return sessions.map { session ->
                val base = cached[session.startTime]?.withCachedHeartRate(session) ?: session
                enrichOneWorkout(base, hrSamples, fds)
            }
        } finally {
            fds.close()
        }
    }

    private suspend fun enrichOneWorkout(
        session: WorkoutSession,
        hrSamples: List<com.bettermifitness.sync.data.api.HeartRateSample>,
        fds: com.mifitness.miclient.fds.FdsClient,
    ): WorkoutSession {
        var out = session
        // Cloud HR overlapping the workout window
        val fromCloud = MiFitnessParsers.heartRateInWindow(
            hrSamples,
            session.startTime,
            session.endTime,
        )
        if (fromCloud.size > out.heartRateSeries.size) {
            out = out.copy(heartRateSeries = fromCloud)
        }
        // FDS GPS + record + recover
        if (session.sportHeartRateSeries.isEmpty() && !session.gpsDeviceSid.isNullOrBlank()) {
            out = try {
                api.enrichWorkoutDetails(out, fds, closeFds = false)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                out
            }
        }
        if (fromCloud.size > out.heartRateSeries.size) {
            out = out.copy(heartRateSeries = fromCloud)
        }
        return out
    }

    suspend fun syncBloodPressure(from: String, to: String) {
        runMetric("bloodPressure", "blood_pressure") {
            // Fitness key plus medical key (APK BloodPressureBiz merges both; medical rows
            // live behind get_medical_data_by_time / get_latest_medical_data, same
            // BloodPressureItem shape). Medical endpoints may 404 for regions/users
            // without medical data — fall back to fitness-only.
            val fitness = fetchSemaphore.withPermit { fetchAllByTime("blood_pressure", from, to) }
                .map { it.toRaw() }
            val medicalByTime = try {
                fetchSemaphore.withPermit { fetchAllMedicalByTime("mc_blood_pressure", from, to) }
                    .map { it.toRaw() }
            } catch (_: Exception) {
                emptyList()
            }
            val medicalLatest = try {
                fetchSemaphore.withPermit { api.getLatestMedical("mc_blood_pressure", limit = 30) }
                    .result?.dataList.orEmpty().map { it.toRaw() }
            } catch (_: Exception) {
                emptyList()
            }
            val raw = fitness + medicalByTime + medicalLatest
            val samples = MiFitnessParsers.parseBloodPressureSamples(raw)
            if (samples.isNotEmpty() && !currentDryRun) healthWriter.writeBloodPressure(samples)
            recordTrace("blood_pressure", raw.size, samples.size, samples.size, "${samples.size} samples")
            samples.size
        }
    }

    suspend fun syncTemperature(from: String, to: String) {
        runMetric("temperature", "temperature") {
            // Prefer by-time series; also merge manual single_temperature latest if present.
            val byTime = fetchSemaphore.withPermit {
                fetchAllByTime("temperature_characteristic", from, to)
            }.map { it.toRaw() }
            val manual = try {
                fetchSemaphore.withPermit {
                    api.getLatest("single_temperature", limit = 30)
                }.result?.dataList.orEmpty().map { it.toRaw() }
            } catch (_: Exception) {
                emptyList()
            }
            val raw = byTime + manual
            val samples = MiFitnessParsers.parseTemperatureSamples(raw)
            if (samples.isNotEmpty() && !currentDryRun) healthWriter.writeTemperature(samples)
            recordTrace("temperature", raw.size, samples.size, samples.size, "${samples.size} samples")
            samples.size
        }
    }

    suspend fun syncVo2Max(from: String, to: String) {
        runMetric("vo2Max", "vo2_max") {
            val byTime = fetchSemaphore.withPermit {
                fetchAllByTime("vo2_max", from, to)
            }.map { it.toRaw() }
            val latest = try {
                fetchSemaphore.withPermit {
                    api.getLatest("vo2_max", limit = 30)
                }.result?.dataList.orEmpty().map { it.toRaw() }
            } catch (_: Exception) {
                emptyList()
            }
            val raw = byTime + latest
            val samples = MiFitnessParsers.parseVo2MaxSamples(raw)
            if (samples.isNotEmpty() && !currentDryRun) healthWriter.writeVo2Max(samples)
            recordTrace("vo2_max", raw.size, samples.size, samples.size, "${samples.size} samples")
            samples.size
        }
    }

    override fun resetProgress() {
        syncProgress.value = SyncProgress()
    }

    /**
     * Fetches paginated fitness data by time range.
     *
     * Xiaomi CN Cloud's `get_fitness_data_by_time` truncates `start_time` at UTC day
     * boundaries, which drops local `00:00..07:59` (UTC+8) rows on single-day queries.
     * We pad `start_time` backward by 24 hours and filter returned rows strictly to
     * `[fromSec, toSec]` locally.
     */
    private suspend fun fetchAllByTime(
        key: String,
        from: String,
        to: String,
        maxPages: Int = 60,
    ): List<HeartRateEntry> {
        val fromSec = parseEpochSecOrNull(from)
        val toSec = parseEpochSecOrNull(to)
        val paddedFrom = if (fromSec != null && fromSec > 86_400L) {
            kotlin.time.Instant.fromEpochSeconds(fromSec - 86_400L).toString()
        } else {
            from
        }
        val all = mutableListOf<HeartRateEntry>()
        var next: String? = null
        var pages = 0
        while (pages < maxPages) {
            val res = api.getDataByTime(key, paddedFrom, to, next).result ?: break
            all += res.dataList
            pages++
            val oldestInPage = res.dataList.minOfOrNull { it.time }
            if (fromSec != null && oldestInPage != null && oldestInPage > 0L && oldestInPage < fromSec - 3600L) {
                break
            }
            if (!res.hasMore || res.nextKey.isNullOrEmpty()) break
            next = res.nextKey
        }
        if (fromSec == null || toSec == null || toSec <= fromSec) return all
        return all.filter { entry ->
            val t = entry.time
            t == 0L || (t >= fromSec && t <= toSec)
        }
    }

    private fun parseEpochSecOrNull(dateStr: String): Long? = try {
        kotlin.time.Instant.parse(dateStr).epochSeconds
    } catch (_: Exception) {
        dateStr.toLongOrNull()
    }

    private suspend fun fetchAllMedicalByTime(
        key: String,
        from: String,
        to: String,
        maxPages: Int = 60,
    ): List<HeartRateEntry> {
        val all = mutableListOf<HeartRateEntry>()
        var next: String? = null
        var pages = 0
        while (pages < maxPages) {
            val res = api.getMedicalDataByTime(key, from, to, next).result ?: break
            all += res.dataList
            pages++
            if (!res.hasMore || res.nextKey.isNullOrEmpty()) break
            next = res.nextKey
        }
        return all
    }

    private suspend fun runMetric(
        metric: String,
        traceKey: String = metric,
        block: suspend () -> Int,
    ) {
        val started = Clock.System.now()
        setState(metric, SyncState.InProgress)
        try {
            val count = executeWithAuthRetry(block)
            val durMs = (Clock.System.now() - started).inWholeMilliseconds.coerceAtLeast(0L)
            stateMutex.withLock {
                val existing = currentTraces[traceKey]
                if (existing != null) {
                    currentTraces[traceKey] = existing.copy(durationMs = durMs)
                } else {
                    currentTraces[traceKey] = MetricSyncTrace(
                        metricKey = traceKey,
                        parsedCount = count,
                        normalizedCount = count,
                        plannedCount = count,
                        upsertedCount = if (currentDryRun) 0 else count,
                        skippedCount = if (currentDryRun) count else 0,
                        dryRun = currentDryRun,
                        durationMs = durMs,
                    )
                }
            }
            setState(metric, SyncState.Success(count))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordFailure(e)
            val msg = friendlyMessage(e)
            val durMs = (Clock.System.now() - started).inWholeMilliseconds.coerceAtLeast(0L)
            stateMutex.withLock {
                currentTraces[traceKey] = MetricSyncTrace(
                    metricKey = traceKey,
                    failedCount = 1,
                    dryRun = currentDryRun,
                    durationMs = durMs,
                    error = msg,
                )
            }
            DiagnosticPlatform.log("METRIC_ERROR", mapOf("metric" to traceKey, "error" to msg))
            setState(metric, SyncState.Error(msg))
        }
    }

    private suspend fun recordTrace(
        metricKey: String,
        rawCount: Int,
        parsedCount: Int,
        normalizedCount: Int,
        summaryValue: String = "",
        plannedRecords: List<PlannedHcRecord> = emptyList(),
    ) {
        val planned = if (plannedRecords.isNotEmpty()) plannedRecords.size else normalizedCount
        stateMutex.withLock {
            currentTraces[metricKey] = MetricSyncTrace(
                metricKey = metricKey,
                rawCount = rawCount,
                parsedCount = parsedCount,
                normalizedCount = normalizedCount,
                plannedCount = planned,
                upsertedCount = if (currentDryRun) 0 else planned,
                skippedCount = if (currentDryRun) planned else 0,
                failedCount = 0,
                dryRun = currentDryRun,
                summaryValue = summaryValue,
                plannedRecords = plannedRecords,
            )
        }
    }

    /**
     * Runs [block], healing an expired session once per sync run.
     *
     * Every metric that observes [MiApiException.AuthExpired] joins the same shared
     * refresh: on success each of them retries once against the renewed session instead
     * of only the first failure recovering while the rest report auth errors.
     */
    private suspend fun executeWithAuthRetry(block: suspend () -> Int): Int {
        return try {
            block()
        } catch (e: MiApiException.AuthExpired) {
            stateMutex.withLock { sawAuthFailure = true }
            when (val refresh = sharedRefresh.refreshOnce()) {
                SessionRefreshResult.Success -> {
                    stateMutex.withLock {
                        lastRefreshUserMessage = null
                        lastRefreshRetryable = false
                    }
                    return block()
                }
                else -> {
                    noteRefreshOutcome(refresh)
                    throw e
                }
            }
        }
    }

    private suspend fun noteRefreshOutcome(refresh: SessionRefreshResult) {
        val message = if (refresh is SessionRefreshResult.NeedsVerification) {
            // Include verification URL so UI can open Xiaomi WebView directly,
            // matching Mi Fitness behavior where 70016 shows “Verify” link.
            val url = refresh.notificationUrl?.takeIf { it.isNotBlank() }
            if (url != null) "${refresh.reason} — Verify at: $url" else refresh.userMessage
        } else {
            refresh.userMessage
        }
        val retryable = refresh is SessionRefreshResult.TransientFailure
        stateMutex.withLock {
            lastRefreshUserMessage = message
            lastRefreshRetryable = retryable
        }
    }

    private suspend fun recordFailure(e: Exception) {
        stateMutex.withLock {
            when (e) {
                is MiApiException.AuthExpired -> {
                    sawAuthFailure = true
                    retryableFailures += lastRefreshRetryable
                }
                is MiApiException -> retryableFailures += e.isRetryable
                else -> retryableFailures += true
            }
        }
    }

    private fun friendlyMessage(e: Exception): String {
        return when (e) {
            is MiApiException.AuthExpired ->
                lastRefreshUserMessage
                    ?: e.message?.takeIf { it.isNotBlank() }
                    ?: "Session expired — sign in again"
            is MiApiException.Network ->
                e.message?.takeIf { it.isNotBlank() } ?: "Network error"
            is MiApiException.RateLimited ->
                "Mi cloud rate limited — try again later"
            is MiApiException.Server ->
                e.message?.takeIf { it.isNotBlank() } ?: "Mi cloud error (${e.httpOrBusinessCode})"
            is MiApiException.Unexpected ->
                e.message?.takeIf { it.isNotBlank() } ?: "Unexpected Mi API error"
            else -> e.message ?: e::class.simpleName ?: "Unknown error"
        }
    }

    private suspend fun setState(metric: String, state: SyncState) {
        stateMutex.withLock {
            syncProgress.value = syncProgress.value.withMetric(metric, state)
        }
    }

    private suspend fun persistAndUploadHubData(dryRun: Boolean, succeeded: Int, sportRecordsChecked: Boolean) {
        val agg = hubAggregator ?: return
        try {
            val buf = stateMutex.withLock {
                HubRunBuffer(
                    hubSteps, hubDistance, hubCalories, hubSleep, hubHr,
                    hubRhr, hubSpo2, hubWeight, hubHrv, hubWorkouts,
                )
            }
            agg.recordSyncedMiData(
                steps = buf.steps,
                distance = buf.distance,
                activeCalories = buf.calories,
                sleep = buf.sleep,
                heartRate = buf.hr,
                restingHeartRate = buf.rhr,
                spo2 = buf.spo2,
                weight = buf.weight,
                hrv = buf.hrv,
                workouts = buf.workouts,
                sportRecordsChecked = sportRecordsChecked,
            )
            if (!dryRun && succeeded > 0) {
                agg.uploadToSiteIfAutoEnabled()
            }
        } catch (e: Exception) {
            DiagnosticPlatform.log("HUB_SYNC_ERROR", mapOf("error" to (e.message ?: e::class.simpleName)))
        }
    }

    private data class HubRunBuffer(
        val steps: List<StepsRecord>,
        val distance: List<DistanceSample>,
        val calories: List<ActiveCaloriesSample>,
        val sleep: List<SleepSession>,
        val hr: List<HeartRateSample>,
        val rhr: List<HeartRateSample>,
        val spo2: List<SpO2Sample>,
        val weight: List<WeightMeasurement>,
        val hrv: List<HrvSample>,
        val workouts: List<WorkoutSession>,
    )

    companion object {
        /** Max concurrent Mi cloud requests during parallel sync (rate-limit safety). */
        const val MAX_CONCURRENT_FETCHES = 3
    }
}
