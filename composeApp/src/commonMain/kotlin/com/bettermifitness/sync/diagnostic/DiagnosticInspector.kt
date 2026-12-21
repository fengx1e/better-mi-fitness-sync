package com.bettermifitness.sync.diagnostic

import com.bettermifitness.sync.data.MiSessionManager
import com.bettermifitness.sync.data.repository.SharedAuthRefresh
import com.bettermifitness.sync.data.api.HeartRateEntry
import com.bettermifitness.sync.data.api.SportRecordEntry
import com.bettermifitness.sync.data.parse.MiFitnessParsers
import com.bettermifitness.sync.data.parse.RawFitnessEntry
import com.bettermifitness.sync.data.parse.toRaw
import com.bettermifitness.sync.health.HealthDataNormalizer
import com.bettermifitness.sync.health.HealthRecordIds
import com.bettermifitness.sync.health.HealthTimePolicy
import com.mifitness.miclient.api.MiApiException
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.time.Clock
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope

/**
 * Read-only daily inspection service: fetches Mi Cloud raw data for one local date,
 * runs the exact production parsing/normalization pipeline (without writing),
 * reads back Health Connect raw records & official aggregates, and builds a full comparison.
 */
class DiagnosticInspector(
    private val session: MiSessionManager,
    private val diagnosticStore: HealthDiagnosticStore,
    private val historyStore: DiagnosticHistoryStore,
) {
    suspend fun inspectDate(dateStr: String): DailyDiagnosticSnapshot {
        val (startSec, endSec) = DiagnosticPlatform.localDateRangeToEpochSeconds(dateStr, dateStr)
        val fromIso = DiagnosticPlatform.formatEpochIsoUtc(startSec)
        val toIso = DiagnosticPlatform.formatEpochIsoUtc(endSec)
        val nowSec = HealthTimePolicy.nowEpochSeconds()
        val errors = mutableListOf<String>()

        DiagnosticPlatform.log(
            "INSPECT_START",
            mapOf(
                "date" to dateStr,
                "tz" to DiagnosticPlatform.localTimeZoneId(),
                "startSec" to startSec,
                "endSec" to endSec,
                "fromIso" to fromIso,
                "toIso" to toIso,
            ),
        )

        val sessionReady = try {
            session.ensureActive()
        } catch (e: Exception) {
            errors += "Session check failed: ${e.message}"
            false
        }

        // Single-flight auth refresh for this inspection run so concurrent metric 401s
        // only rotate passToken once instead of hammering Xiaomi passport 8 times.
        val sharedRefresh = SharedAuthRefresh { session.refreshSessionDetailed() }

        // Helper with single auth retry
        suspend fun <T> withMiAuth(label: String, fallback: T, block: suspend () -> T): T {
            if (!sessionReady) return fallback
            return try {
                block()
            } catch (_: MiApiException.AuthExpired) {
                val refreshed = sharedRefresh.refreshOnce()
                if (refreshed.isSuccess) {
                    try {
                        block()
                    } catch (e2: Exception) {
                        errors += "$label: ${e2.message}"
                        fallback
                    }
                } else {
                    errors += "$label: ${refreshed.userMessage}"
                    fallback
                }
            } catch (e: Exception) {
                errors += "$label: ${e.message}"
                fallback
            }
        }

        val paddedFromIso = DiagnosticPlatform.formatEpochIsoUtc((startSec - 86_400L).coerceAtLeast(0L))

        suspend fun fetchByTime(key: String): List<HeartRateEntry> {
            val all = mutableListOf<HeartRateEntry>()
            var next: String? = null
            var pages = 0
            while (pages < 60) {
                val res = session.api.getDataByTime(key, paddedFromIso, toIso, next).result ?: break
                all += res.dataList
                pages++
                val oldest = res.dataList.minOfOrNull { it.time }
                if (oldest != null && oldest > 0L && oldest < startSec - 3600L) break
                if (!res.hasMore || res.nextKey.isNullOrEmpty()) break
                next = res.nextKey
            }
            return all.filter { entry ->
                entry.time == 0L || (entry.time in startSec until endSec)
            }
        }

        // Fetch Mi Cloud + Health Connect concurrently
        var rawSteps = emptyList<RawFitnessEntry>()
        var rawCalories = emptyList<RawFitnessEntry>()
        var rawHr = emptyList<RawFitnessEntry>()
        var rawRhr = emptyList<RawFitnessEntry>()
        var rawSleep = emptyList<RawFitnessEntry>()
        var rawSpo2 = emptyList<RawFitnessEntry>()
        var rawWeight = emptyList<RawFitnessEntry>()
        var rawWorkouts = emptyList<SportRecordEntry>()
        val extraRaw = linkedMapOf<String, List<RawCloudRow>>()
        var hcReadback: HealthConnectDayReadback? = null

        supervisorScope {
            val stepsDef = async {
                withMiAuth("steps", emptyList()) { fetchByTime("steps").map { it.toRaw() } }
            }
            val caloriesDef = async {
                withMiAuth("calories", emptyList()) { fetchByTime("calories").map { it.toRaw() } }
            }
            val hrDef = async {
                withMiAuth("heart_rate", emptyList()) {
                    val cont = fetchByTime("heart_rate").map { it.toRaw() }
                    val manual = try {
                        fetchByTime("single_heart_rate").map { it.toRaw() }
                    } catch (_: Exception) {
                        emptyList()
                    }
                    cont + manual
                }
            }
            val rhrDef = async {
                withMiAuth("resting_heart_rate", emptyList()) {
                    session.api.getLatest("resting_heart_rate", limit = 30)
                        .result?.dataList.orEmpty().map { it.toRaw() }
                }
            }
            val sleepDef = async {
                withMiAuth("sleep", emptyList()) {
                    session.api.getLatest("sleep,watch_night_sleep,watch_daytime_sleep", limit = 30)
                        .result?.dataList.orEmpty().map { it.toRaw() }
                }
            }
            val spo2Def = async {
                withMiAuth("spo2", emptyList()) {
                    val cont = fetchByTime("spo2").map { it.toRaw() }
                    val manual = try {
                        fetchByTime("single_spo2").map { it.toRaw() }
                    } catch (_: Exception) {
                        emptyList()
                    }
                    cont + manual
                }
            }
            val weightDef = async {
                withMiAuth("weight", emptyList()) {
                    session.api.getLatest("weight", limit = 10)
                        .result?.dataList.orEmpty().map { it.toRaw() }
                }
            }
            val workoutsDef = async {
                withMiAuth("workouts", emptyList()) {
                    session.api.getSportRecordsByTime(fromIso, toIso)
                }
            }
            // Probe supplementary Mi Cloud keys (non-fatal) for daily-report comparison
            val extraKeysDef = async {
                val out = linkedMapOf<String, List<RawCloudRow>>()
                if (sessionReady) {
                    val probeKeys = listOf("daily_report", "step_daily_report", "vitality", "standing")
                    for (k in probeKeys) {
                        try {
                            val latest = session.api.getLatest(k, limit = 10).result?.dataList.orEmpty()
                            if (latest.isNotEmpty()) {
                                out[k] = latest.map { DiagnosticAnalyzer.toRawCloudRow(it.toRaw()) }
                            }
                        } catch (_: Exception) {
                            // Optional probe
                        }
                    }
                }
                out
            }
            val hcDef = async {
                try {
                    diagnosticStore.readDayDiagnostics(dateStr, startSec, endSec)
                } catch (e: Exception) {
                    errors += "HC readback: ${e.message}"
                    null
                }
            }

            rawSteps = stepsDef.await()
            rawCalories = caloriesDef.await()
            rawHr = hrDef.await()
            rawRhr = rhrDef.await()
            rawSleep = sleepDef.await()
            rawSpo2 = spo2Def.await()
            rawWeight = weightDef.await()
            rawWorkouts = workoutsDef.await()
            extraRaw.putAll(extraKeysDef.await())
            hcReadback = hcDef.await()
        }

        // Parse & transform using production parsers (read-only)
        val parsedWorkouts = MiFitnessParsers.parseWorkouts(rawWorkouts)
        val dayWorkouts = HealthDataNormalizer.normalizeWorkouts(parsedWorkouts, nowSec)
            .filter { it.endTime > startSec && it.startTime < endSec }

        val stepsBreakdown = DiagnosticAnalyzer.analyzeStepsPipeline(
            rawEntries = rawSteps,
            workouts = dayWorkouts,
            nowEpochSec = nowSec,
        )

        val parsedStepsMinute = MiFitnessParsers.parseMinuteSteps(rawSteps)
        val adjustedStepsMinute = HealthDataNormalizer.subtractWorkoutSteps(parsedStepsMinute, dayWorkouts)
        val plannedSteps = DiagnosticAnalyzer.buildPlannedStepRecords(adjustedStepsMinute, nowSec, "PLANNED")

        val parsedDistance = MiFitnessParsers.parseHourlyDistanceFromSteps(rawSteps)
        val adjustedDistance = HealthDataNormalizer.subtractWorkoutDistance(parsedDistance, dayWorkouts)
        val normDistance = HealthDataNormalizer.normalizeDistance(adjustedDistance, nowSec)
        val plannedDistance = DiagnosticAnalyzer.buildPlannedDistanceRecords(adjustedDistance, nowSec, "PLANNED")

        val parsedCalories = MiFitnessParsers.parseHourlyActiveCalories(rawCalories)
        val adjustedCalories = HealthDataNormalizer.subtractWorkoutCalories(parsedCalories, dayWorkouts)
        val normCalories = HealthDataNormalizer.normalizeActiveCalories(adjustedCalories, nowSec)
        val plannedCalories = DiagnosticAnalyzer.buildPlannedActiveCaloriesRecords(adjustedCalories, nowSec, "PLANNED")

        // Filter sleep sessions whose wake time (endTime) falls on target local date (or overlaps day)
        val allSleepSessions = HealthDataNormalizer.normalizeSleep(
            MiFitnessParsers.parseSleepSessions(rawSleep),
            nowSec,
        )
        val daySleepSessions = allSleepSessions.filter { s ->
            DiagnosticPlatform.epochToLocalDate(s.endTime) == dateStr ||
                (s.startTime in startSec until endSec)
        }
        val sleepDetails = DiagnosticAnalyzer.summarizeSleepDetails(daySleepSessions)
        val plannedSleep = DiagnosticAnalyzer.buildPlannedSleepRecords(daySleepSessions, nowSec, "PLANNED")

        val dayHr = HealthDataNormalizer.normalizeHeartRate(
            MiFitnessParsers.parseHeartRateSamples(rawHr),
            nowSec,
        ).filter { it.timestamp in startSec until endSec }
        val plannedHr = DiagnosticAnalyzer.buildPlannedHrSummary(dayHr, nowSec, "PLANNED")

        val allRhr = HealthDataNormalizer.normalizeHeartRate(
            MiFitnessParsers.parseRestingHeartRateSamples(rawRhr),
            nowSec,
        )
        val dayRhr = allRhr.filter { DiagnosticPlatform.epochToLocalDate(it.timestamp) == dateStr }

        val daySpo2 = HealthDataNormalizer.normalizeSpO2(
            MiFitnessParsers.parseSpO2Samples(rawSpo2),
            nowSec,
        ).filter { it.timestamp in startSec until endSec }
        val plannedSpo2 = DiagnosticAnalyzer.buildPlannedSpo2Records(daySpo2, nowSec, "PLANNED")

        val allWeights = HealthDataNormalizer.normalizeWeight(
            MiFitnessParsers.parseWeightMeasurements(rawWeight),
            nowSec,
        )
        val latestWeight = allWeights.lastOrNull()

        val workoutDetails = dayWorkouts.map { w ->
            WorkoutDetailView(
                startEpochSec = w.startTime,
                endEpochSec = w.endTime,
                startLocal = DiagnosticPlatform.formatEpochLocal(w.startTime),
                endLocal = DiagnosticPlatform.formatEpochLocal(w.endTime),
                activityType = w.activityType,
                durationMinutes = (w.endTime - w.startTime) / 60L,
                totalSteps = w.totalSteps,
                distanceMeters = w.distanceMeters,
                caloriesKcal = w.caloriesKcal,
                avgHeartRate = w.avgHeartRateBpm,
                clientRecordId = HealthRecordIds.workout(w.startTime),
            )
        }
        val plannedWorkouts = DiagnosticAnalyzer.buildPlannedWorkoutRecords(dayWorkouts, nowSec, "PLANNED")

        // Build summaries & side-by-side comparison table
        val hcSteps = hcReadback?.metrics?.get("steps")
        val hcSleep = hcReadback?.metrics?.get("sleep")
        val hcHr = hcReadback?.metrics?.get("heart_rate")
        val hcRhr = hcReadback?.metrics?.get("resting_heart_rate")
        val hcSpo2 = hcReadback?.metrics?.get("spo2")
        val hcActiveCal = hcReadback?.metrics?.get("active_calories")
        val hcBmr = hcReadback?.metrics?.get("basal_metabolism")
        val hcTotalCal = hcReadback?.metrics?.get("total_calories")
        val hcDist = hcReadback?.metrics?.get("distance")
        val hcWorkouts = hcReadback?.metrics?.get("workouts")

        val stepsDeltaNotes = buildList {
            if (stepsBreakdown.crossSidOverlapTimestampCount > 0) {
                add("Cross-device overlap: ${stepsBreakdown.crossSidOverlapTimestampCount} timestamps across ${stepsBreakdown.bySource.size} sids")
            }
            if (stepsBreakdown.sameSidDuplicateTimestampCount > 0) {
                add("Same-sid duplicate timestamps: ${stepsBreakdown.sameSidDuplicateTimestampCount}")
            }
            if (hcSteps != null && hcSteps.byOrigin.size > 1) {
                add("HC has ${hcSteps.byOrigin.size} data origins")
            }
            val hcAgg = hcSteps?.officialAggregateValue?.roundToLong()
            val hcRaw = hcSteps?.rawSumValue?.roundToLong()
            if (hcAgg != null && hcRaw != null && hcAgg != hcRaw) {
                add("HC raw sum ($hcRaw) != HC official aggregate ($hcAgg)")
            }
            if (hcAgg != null && abs(hcAgg - stepsBreakdown.combinedHourlyPlusWorkoutSteps) > 50) {
                add("HC agg ($hcAgg) vs Planned (${stepsBreakdown.combinedHourlyPlusWorkoutSteps})")
            }
        }

        val hrSummary = if (dayHr.isNotEmpty()) {
            val avg = dayHr.map { it.bpm }.average().roundToLong()
            val min = dayHr.minOf { it.bpm }
            val max = dayHr.maxOf { it.bpm }
            "${dayHr.size} samples · avg $avg / min $min / max $max bpm"
        } else {
            "0 samples"
        }
        val rhrSummary = dayRhr.lastOrNull()?.let { "${it.bpm} bpm" }
            ?: allRhr.lastOrNull()?.let { "${it.bpm} bpm (latest ${DiagnosticPlatform.epochToLocalDate(it.timestamp)})" }
            ?: "None"
        val spo2Summary = if (daySpo2.isNotEmpty()) {
            val avg = DiagnosticAnalyzer.formatDouble1(daySpo2.map { it.percentage }.average())
            "${daySpo2.size} samples · avg $avg% (${daySpo2.minOf { it.percentage }}-${daySpo2.maxOf { it.percentage }}%)"
        } else {
            "0 samples"
        }
        val miActiveCalTotal = normCalories.sumOf { it.kilocalories } + dayWorkouts.sumOf { it.caloriesKcal ?: 0.0 }
        val activeCalSummary = "${DiagnosticAnalyzer.formatDouble1(miActiveCalTotal)} kcal (hourly ${DiagnosticAnalyzer.formatDouble1(normCalories.sumOf { it.kilocalories })} + workouts ${DiagnosticAnalyzer.formatDouble1(dayWorkouts.sumOf { it.caloriesKcal ?: 0.0 })})"
        val bmrSummary = latestWeight?.basalMetabolismKcal?.let {
            "${DiagnosticAnalyzer.formatDouble1(it)} kcal/day (from Mi weight record)"
        } ?: "Not present in Mi weight records"
        val miDistTotal = normDistance.sumOf { it.meters } + dayWorkouts.sumOf { it.distanceMeters ?: 0.0 }
        val distSummary = "${DiagnosticAnalyzer.formatDouble1(miDistTotal)} m"
        val weightSummary = latestWeight?.let { w ->
            "${DiagnosticAnalyzer.formatDouble1(w.weightKg)} kg" +
                (w.bodyFatPercent?.let { " · fat ${DiagnosticAnalyzer.formatDouble1(it)}%" } ?: "") +
                " (${DiagnosticPlatform.epochToLocalDate(w.timestamp)})"
        } ?: "None"

        val comparisons = listOf(
            MetricComparisonRow(
                metricKey = "steps",
                displayTitle = "步数 / Steps",
                miRawSummary = "${stepsBreakdown.rawSumSteps} (${stepsBreakdown.rawValidStepRows} rows, ${stepsBreakdown.bySource.size} sids; max/ts preview=${stepsBreakdown.previewMaxPerTimestampSum})",
                transformedSummary = "Dedup=${stepsBreakdown.hourlySumAfterWorkoutAdjust} (${stepsBreakdown.hourlyBucketCount} min recs) + Workout=${stepsBreakdown.workoutTotalStepsSum} => ${stepsBreakdown.combinedHourlyPlusWorkoutSteps}",
                hcReadbackSummary = hcSteps?.let {
                    if (!it.permissionGranted) "No READ_STEPS permission"
                    else "Raw sum=${it.rawSumValue?.roundToLong() ?: 0} (${it.recordCount} recs, ${it.byOrigin.size} origins)"
                } ?: "HC unavailable",
                hcAggregateSummary = hcSteps?.officialAggregateSummary ?: "N/A",
                deltaNote = stepsDeltaNotes.joinToString(" | ").ifBlank { null },
                hasAnomalyWarning = stepsDeltaNotes.isNotEmpty(),
            ),
            MetricComparisonRow(
                metricKey = "sleep",
                displayTitle = "睡眠 / Sleep",
                miRawSummary = "${rawSleep.size} raw latest rows -> ${daySleepSessions.size} sessions on $dateStr",
                transformedSummary = if (sleepDetails.isEmpty()) "0 sessions" else sleepDetails.joinToString("; ") {
                    "${it.totalMinutes}m (D:${it.deepMinutes} L:${it.lightMinutes} R:${it.remMinutes} A:${it.awakeMinutes})"
                },
                hcReadbackSummary = hcSleep?.let {
                    if (!it.permissionGranted) "No READ_SLEEP permission"
                    else "${it.recordCount} sessions (${it.rawSumValue?.roundToLong() ?: 0}m)"
                } ?: "HC unavailable",
                hcAggregateSummary = hcSleep?.officialAggregateSummary ?: "N/A",
            ),
            MetricComparisonRow(
                metricKey = "heart_rate",
                displayTitle = "心率 / Heart Rate",
                miRawSummary = "${rawHr.size} raw rows",
                transformedSummary = hrSummary,
                hcReadbackSummary = hcHr?.let {
                    if (!it.permissionGranted) "No READ_HEART_RATE"
                    else "${it.recordCount} recs (${it.rawSumValue?.roundToLong() ?: 0} samples)"
                } ?: "HC unavailable",
                hcAggregateSummary = hcHr?.officialAggregateSummary ?: "N/A",
            ),
            MetricComparisonRow(
                metricKey = "resting_heart_rate",
                displayTitle = "静息心率 / Resting HR",
                miRawSummary = "${rawRhr.size} latest rows",
                transformedSummary = rhrSummary,
                hcReadbackSummary = hcRhr?.let {
                    if (!it.permissionGranted) "No READ_RESTING_HEART_RATE"
                    else "${it.recordCount} recs"
                } ?: "HC unavailable",
                hcAggregateSummary = hcRhr?.officialAggregateSummary ?: "N/A",
            ),
            MetricComparisonRow(
                metricKey = "spo2",
                displayTitle = "血氧 / SpO2",
                miRawSummary = "${rawSpo2.size} raw rows",
                transformedSummary = spo2Summary,
                hcReadbackSummary = hcSpo2?.let {
                    if (!it.permissionGranted) "No READ_OXYGEN_SATURATION"
                    else "${it.recordCount} recs"
                } ?: "HC unavailable",
                hcAggregateSummary = hcSpo2?.officialAggregateSummary ?: "N/A",
            ),
            MetricComparisonRow(
                metricKey = "active_calories",
                displayTitle = "活动热量 / Active Calories",
                miRawSummary = "${rawCalories.size} raw rows",
                transformedSummary = activeCalSummary,
                hcReadbackSummary = hcActiveCal?.let {
                    if (!it.permissionGranted) "No READ_ACTIVE_CALORIES"
                    else "Raw sum=${DiagnosticAnalyzer.formatDouble1(it.rawSumValue ?: 0.0)} kcal (${it.recordCount} recs)"
                } ?: "HC unavailable",
                hcAggregateSummary = hcActiveCal?.officialAggregateSummary ?: "N/A",
            ),
            MetricComparisonRow(
                metricKey = "basal_metabolism",
                displayTitle = "基础代谢 / Basal Metabolism",
                miRawSummary = bmrSummary,
                transformedSummary = "Not written by upstream HealthWriter (read-only inspection)",
                hcReadbackSummary = "BMR=${hcBmr?.officialAggregateSummary ?: "N/A"} | TotalCal=${hcTotalCal?.officialAggregateSummary ?: "N/A"}",
                hcAggregateSummary = hcBmr?.officialAggregateSummary ?: "N/A",
            ),
            MetricComparisonRow(
                metricKey = "distance",
                displayTitle = "距离 / Distance",
                miRawSummary = "Derived from steps stream (${rawSteps.size} rows)",
                transformedSummary = distSummary,
                hcReadbackSummary = hcDist?.let {
                    if (!it.permissionGranted) "No READ_DISTANCE"
                    else "Raw sum=${DiagnosticAnalyzer.formatDouble1(it.rawSumValue ?: 0.0)} m (${it.recordCount} recs)"
                } ?: "HC unavailable",
                hcAggregateSummary = hcDist?.officialAggregateSummary ?: "N/A",
            ),
            MetricComparisonRow(
                metricKey = "workouts",
                displayTitle = "运动记录 / Workouts",
                miRawSummary = "${rawWorkouts.size} raw sport records",
                transformedSummary = "${dayWorkouts.size} sessions (workout steps=${stepsBreakdown.workoutTotalStepsSum})",
                hcReadbackSummary = hcWorkouts?.let {
                    if (!it.permissionGranted) "No READ_EXERCISE"
                    else "${it.recordCount} sessions"
                } ?: "HC unavailable",
                hcAggregateSummary = hcWorkouts?.officialAggregateSummary ?: "N/A",
            ),
        )

        DiagnosticPlatform.log(
            "STEPS_RAW_ANALYSIS",
            mapOf(
                "date" to dateStr,
                "rawRows" to stepsBreakdown.rawRowCount,
                "validRows" to stepsBreakdown.rawValidStepRows,
                "rawSum" to stepsBreakdown.rawSumSteps,
                "distinctTs" to stepsBreakdown.distinctTimestampCount,
                "overlaps" to stepsBreakdown.overlappingTimestampCount,
                "crossSidOverlaps" to stepsBreakdown.crossSidOverlapTimestampCount,
                "sameSidDups" to stepsBreakdown.sameSidDuplicateTimestampCount,
                "previewMaxPerTs" to stepsBreakdown.previewMaxPerTimestampSum,
                "hourlyBeforeWorkout" to stepsBreakdown.hourlySumBeforeWorkoutAdjust,
                "hourlyAfterWorkout" to stepsBreakdown.hourlySumAfterWorkoutAdjust,
                "workoutSteps" to stepsBreakdown.workoutTotalStepsSum,
                "combined" to stepsBreakdown.combinedHourlyPlusWorkoutSteps,
                "sids" to stepsBreakdown.bySource.joinToString(",") { "${it.sid}:${it.totalSteps}(${it.rowCount})" },
            ),
        )

        val snapshot = DailyDiagnosticSnapshot(
            capturedAtIso = Clock.System.now().toString(),
            appPackageName = DiagnosticPlatform.appPackageName(),
            isDebugBuild = DiagnosticPlatform.isDebugBuild(),
            timeZoneId = DiagnosticPlatform.localTimeZoneId(),
            miRegion = try {
                session.api.dataClient().healthHost
            } catch (_: Exception) {
                "unknown"
            },
            date = dateStr,
            rangeStartEpochSec = startSec,
            rangeEndEpochSec = endSec,
            rangeStartLocal = DiagnosticPlatform.formatEpochLocal(startSec),
            rangeEndLocal = DiagnosticPlatform.formatEpochLocal(endSec),
            comparisons = comparisons,
            stepsBreakdown = stepsBreakdown,
            sleepDetails = sleepDetails,
            workoutDetails = workoutDetails,
            heartRateSummary = hrSummary,
            restingHeartRateSummary = rhrSummary,
            spo2Summary = spo2Summary,
            activeCaloriesSummary = activeCalSummary,
            basalMetabolismSummary = bmrSummary,
            distanceSummary = distSummary,
            weightSummary = weightSummary,
            extraMiKeysRaw = extraRaw,
            rawRowsByMetric = mapOf(
                "steps" to rawSteps.map { DiagnosticAnalyzer.toRawCloudRow(it) }.take(600),
                "active_calories" to rawCalories.map { DiagnosticAnalyzer.toRawCloudRow(it) }.take(100),
                "heart_rate" to rawHr.map { DiagnosticAnalyzer.toRawCloudRow(it) }.take(100),
                "resting_heart_rate" to rawRhr.map { DiagnosticAnalyzer.toRawCloudRow(it) }.take(30),
                "sleep" to rawSleep.map { DiagnosticAnalyzer.toRawCloudRow(it) }.take(30),
                "spo2" to rawSpo2.map { DiagnosticAnalyzer.toRawCloudRow(it) }.take(100),
                "weight" to rawWeight.map { DiagnosticAnalyzer.toRawCloudRow(it) }.take(10),
                "workouts" to rawWorkouts.map {
                    RawCloudRow(
                        key = it.key,
                        sid = it.sid,
                        entryTime = it.time,
                        entryTimeLocal = DiagnosticPlatform.formatEpochLocal(it.time),
                        zoneOffset = it.zoneOffset,
                        updateTime = it.updateTime,
                        valueJson = it.value,
                        rawEnvelopeJson = it.rawJson,
                    )
                },
            ),
            plannedRecordsByMetric = mapOf(
                "steps" to plannedSteps,
                "distance" to plannedDistance,
                "active_calories" to plannedCalories,
                "sleep" to plannedSleep,
                "heart_rate" to plannedHr.take(100),
                "spo2" to plannedSpo2.take(100),
                "workouts" to plannedWorkouts,
            ),
            hcReadback = hcReadback,
            lastSyncReport = historyStore.latestSyncReport.value,
            errors = errors,
        )

        historyStore.updateDailySnapshot(snapshot)
        return snapshot
    }

    fun exportSnapshotToJsonFile(snapshot: DailyDiagnosticSnapshot): DiagnosticExportResult {
        val ts = Clock.System.now().epochSeconds
        val fileName = "bmfs_diag_${snapshot.date}_$ts.json"
        val content = DiagnosticAnalyzer.exportJson.encodeToString(
            DailyDiagnosticSnapshot.serializer(),
            snapshot,
        )
        return DiagnosticPlatform.writeExportJson(fileName, content)
    }

    fun exportSyncReportToJsonFile(report: DiagnosticSyncReport): DiagnosticExportResult {
        val ts = Clock.System.now().epochSeconds
        val suffix = report.dateLabel ?: "range"
        val fileName = "bmfs_sync_${suffix}_$ts.json"
        val content = DiagnosticAnalyzer.exportJson.encodeToString(
            DiagnosticSyncReport.serializer(),
            report,
        )
        return DiagnosticPlatform.writeExportJson(fileName, content)
    }
}
