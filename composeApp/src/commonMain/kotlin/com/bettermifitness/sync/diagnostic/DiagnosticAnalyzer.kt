package com.bettermifitness.sync.diagnostic

import com.bettermifitness.sync.data.api.ActiveCaloriesSample
import com.bettermifitness.sync.data.api.DistanceSample
import com.bettermifitness.sync.data.api.HeartRateSample
import com.bettermifitness.sync.data.api.SleepSession
import com.bettermifitness.sync.data.api.SpO2Sample
import com.bettermifitness.sync.data.api.StepsRecord
import com.bettermifitness.sync.data.api.WorkoutSession
import com.bettermifitness.sync.data.parse.MiFitnessParsers
import com.bettermifitness.sync.data.parse.RawFitnessEntry
import com.bettermifitness.sync.health.HealthDataNormalizer
import com.bettermifitness.sync.health.HealthRecordIds
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.math.roundToLong

/**
 * Pure diagnostic analyzer for Mi Cloud raw records, transformation stages, and Health Connect write plans.
 * Does NOT modify the production sync algorithm; it observes and breaks down every stage.
 */
object DiagnosticAnalyzer {
    private val json = Json { ignoreUnknownKeys = true }
    val exportJson = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun toRawCloudRow(entry: RawFitnessEntry): RawCloudRow {
        val parsedObj = try {
            json.parseToJsonElement(entry.value).jsonObject
        } catch (_: Exception) {
            null
        }
        val innerTime = parsedObj?.get("time")?.jsonPrimitive?.longOrNull
            ?: parsedObj?.get("date_time")?.jsonPrimitive?.longOrNull
            ?: parsedObj?.get("bedtime")?.jsonPrimitive?.longOrNull
            ?: parsedObj?.get("start_time")?.jsonPrimitive?.longOrNull
        return RawCloudRow(
            key = entry.key,
            sid = entry.sid,
            entryTime = entry.time,
            entryTimeLocal = if (entry.time > 0) DiagnosticPlatform.formatEpochLocal(entry.time) else "",
            innerTime = innerTime,
            innerTimeLocal = innerTime?.let { DiagnosticPlatform.formatEpochLocal(it) },
            zoneOffset = entry.zoneOffset,
            updateTime = entry.updateTime,
            valueJson = entry.value,
            rawEnvelopeJson = entry.rawJson,
            parsedSteps = parsedObj?.get("steps")?.jsonPrimitive?.intOrNull,
            parsedDistanceM = parsedObj?.get("distance")?.jsonPrimitive?.doubleOrNull,
            parsedCaloriesKcal = parsedObj?.get("calories")?.jsonPrimitive?.doubleOrNull,
            parsedTzIn15Min = parsedObj?.get("timezone")?.jsonPrimitive?.intOrNull,
            parsedMode = parsedObj?.get("mode")?.jsonPrimitive?.intOrNull,
        )
    }

    /**
     * Deeply analyzes raw Mi `steps` rows across all stages:
     * Raw rows → per-sid totals → timestamp overlaps → hourly buckets → workout adjustment → HC planned IDs/versions.
     */
    fun analyzeStepsPipeline(
        rawEntries: List<RawFitnessEntry>,
        workouts: List<WorkoutSession>,
        nowEpochSec: Long,
        maxRawSamples: Int = 200,
    ): StepsPipelineBreakdown {
        val rawRows = rawEntries.map { toRawCloudRow(it) }
        val validStepRows = rawRows.filter { it.innerTime != null && it.parsedSteps != null }

        // Group by sid
        val bySid = validStepRows.groupBy { it.sid?.takeIf { s -> s.isNotBlank() } ?: "<no-sid>" }
        val sourceStats = bySid.entries
            .map { (sid, rows) ->
                val timestamps = rows.mapNotNull { it.innerTime }
                val minTs = timestamps.minOrNull()
                val maxTs = timestamps.maxOrNull()
                MiSourceStat(
                    sid = sid,
                    rowCount = rows.size,
                    totalSteps = rows.sumOf { it.parsedSteps ?: 0 },
                    totalDistanceM = rows.sumOf { it.parsedDistanceM ?: 0.0 },
                    totalCaloriesKcal = rows.sumOf { it.parsedCaloriesKcal ?: 0.0 },
                    distinctTimestamps = timestamps.distinct().size,
                    minTimestamp = minTs,
                    maxTimestamp = maxTs,
                    minTimeLocal = minTs?.let { DiagnosticPlatform.formatEpochLocal(it) },
                    maxTimeLocal = maxTs?.let { DiagnosticPlatform.formatEpochLocal(it) },
                )
            }
            .sortedByDescending { it.totalSteps }

        // Group by exact timestamp to detect multi-device or duplicate-row collisions
        val byTimestamp = validStepRows.groupBy { it.innerTime!! }
        val overlaps = mutableListOf<StepTimestampOverlap>()
        var crossSidOverlapCount = 0
        var sameSidDupCount = 0
        var previewMaxPerTimestamp = 0
        var previewDedupSameSid = 0

        for ((ts, rows) in byTimestamp.entries.sortedBy { it.key }) {
            val sids = rows.map { it.sid?.takeIf { s -> s.isNotBlank() } ?: "<no-sid>" }
            val distinctSids = sids.distinct()
            val stepValues = rows.map { it.parsedSteps ?: 0 }
            val maxSteps = stepValues.maxOrNull() ?: 0
            previewMaxPerTimestamp += maxSteps

            // Same-sid dedup (keep max per (sid, ts), then sum across sids)
            val perSidMax = rows.groupBy { it.sid ?: "<no-sid>" }
                .values
                .sumOf { group -> group.maxOfOrNull { it.parsedSteps ?: 0 } ?: 0 }
            previewDedupSameSid += perSidMax

            if (rows.size > 1) {
                if (distinctSids.size > 1) crossSidOverlapCount++
                if (rows.size > distinctSids.size) sameSidDupCount++
                overlaps += StepTimestampOverlap(
                    timestamp = ts,
                    timeLocal = DiagnosticPlatform.formatEpochLocal(ts),
                    rowCount = rows.size,
                    distinctSids = distinctSids,
                    stepValues = stepValues,
                    sumSteps = stepValues.sum(),
                    maxSteps = maxSteps,
                )
            }
        }

        // Run production multi-sid deduplicated minute parser & workout subtraction
        val parsedMinute = MiFitnessParsers.parseMinuteSteps(rawEntries)
        val adjustedMinute = HealthDataNormalizer.subtractWorkoutSteps(parsedMinute, workouts)
        val normalizedMinute = HealthDataNormalizer.normalizeSteps(adjustedMinute, nowEpochSec)

        // Group minute steps into hourly summaries for readable hourly bucket diagnostics
        val parsedByHour = parsedMinute
            .groupBy { ((it.date.toLongOrNull() ?: 0L) / 3600L) * 3600L }
            .mapValues { (_, list) -> list.sumOf { it.steps } }
        val normalizedByHour = normalizedMinute
            .groupBy { ((it.date.toLongOrNull() ?: 0L) / 3600L) * 3600L }
            .mapValues { (_, list) ->
                Triple(
                    list.sumOf { it.steps },
                    list.any { it.workoutAdjusted },
                    list.firstNotNullOfOrNull { it.tzIn15Min },
                )
            }
        val rowsByHour = validStepRows.groupBy { (it.innerTime!! / 3600L) * 3600L }

        val allHours = (parsedByHour.keys + normalizedByHour.keys + rowsByHour.keys).sorted()
        val bucketTraces = allHours.mapNotNull { hourStart ->
            if (hourStart <= 0L) return@mapNotNull null
            val rowsInHour = rowsByHour[hourStart].orEmpty()
            val parsedSum = parsedByHour[hourStart] ?: 0
            val normInfo = normalizedByHour[hourStart]
            val dedupMaxInHour = rowsInHour
                .groupBy { it.innerTime!! }
                .values
                .sumOf { g -> g.maxOfOrNull { it.parsedSteps ?: 0 } ?: 0 }
            val finalSteps = normInfo?.first ?: 0
            val workoutAdj = normInfo?.second ?: false
            val version = HealthRecordIds.counterVersion(finalSteps.toLong(), hourStart) +
                HealthRecordIds.DEDUP_V2_VERSION_BUMP +
                if (workoutAdj) HealthRecordIds.WORKOUT_ADJUSTMENT_VERSION_BUMP else 0L
            HourlyStepBucketTrace(
                hourStartSec = hourStart,
                hourStartLocal = DiagnosticPlatform.formatEpochLocal(hourStart),
                hourEndLocal = DiagnosticPlatform.formatEpochLocal(hourStart + 3599L),
                rawRowCount = rowsInHour.size,
                distinctSids = rowsInHour.map { it.sid ?: "<no-sid>" }.distinct(),
                rawSumSteps = rowsInHour.sumOf { it.parsedSteps ?: 0 },
                dedupMaxPerMinuteSteps = dedupMaxInHour,
                currentParserSteps = parsedSum,
                afterWorkoutAdjustSteps = finalSteps,
                workoutAdjusted = workoutAdj,
                tzIn15Min = normInfo?.third,
                clientRecordId = "mifit-steps-min-group-$hourStart",
                clientRecordVersion = version,
            )
        }

        val normalizedWorkouts = HealthDataNormalizer.normalizeWorkouts(workouts, nowEpochSec)
        val workoutStepsSum = normalizedWorkouts.sumOf { it.totalSteps ?: 0 }
        val dedupBeforeSum = parsedMinute.sumOf { it.steps }
        val dedupAfterSum = normalizedMinute.sumOf { it.steps }

        return StepsPipelineBreakdown(
            rawRowCount = rawEntries.size,
            rawValidStepRows = validStepRows.size,
            rawSumSteps = validStepRows.sumOf { it.parsedSteps ?: 0 },
            distinctTimestampCount = byTimestamp.size,
            overlappingTimestampCount = overlaps.size,
            crossSidOverlapTimestampCount = crossSidOverlapCount,
            sameSidDuplicateTimestampCount = sameSidDupCount,
            previewMaxPerTimestampSum = previewMaxPerTimestamp,
            previewDedupSameSidSum = previewDedupSameSid,
            hourlyBucketCount = normalizedMinute.size,
            hourlySumBeforeWorkoutAdjust = dedupBeforeSum,
            hourlySumAfterWorkoutAdjust = dedupAfterSum,
            workoutRecordCount = normalizedWorkouts.size,
            workoutTotalStepsSum = workoutStepsSum,
            combinedHourlyPlusWorkoutSteps = dedupAfterSum + workoutStepsSum,
            bySource = sourceStats,
            hourlyBuckets = bucketTraces,
            overlapSamples = overlaps.take(100),
            rawSampleRows = rawRows.sortedBy { it.innerTime ?: it.entryTime }.take(maxRawSamples),
        )
    }

    fun buildPlannedStepRecords(
        records: List<StepsRecord>,
        nowEpochSec: Long,
        status: String,
    ): List<PlannedHcRecord> {
        val clean = HealthDataNormalizer.normalizeSteps(records, nowEpochSec)
        return clean.mapNotNull { record ->
            val ts = record.date.toLong()
            val isMinute = record.durationSec <= 60L
            val spanSec = if (isMinute) record.durationSec else 3599L
            val endSec = minOf(ts + spanSec, nowEpochSec)
            if (endSec <= ts) return@mapNotNull null
            val recordId = if (isMinute) HealthRecordIds.stepsMinute(ts) else HealthRecordIds.steps(ts)
            val version = HealthRecordIds.counterVersion(record.steps.toLong(), ts) +
                (if (isMinute) HealthRecordIds.DEDUP_V2_VERSION_BUMP else 0L) +
                if (record.workoutAdjusted) HealthRecordIds.WORKOUT_ADJUSTMENT_VERSION_BUMP else 0L
            PlannedHcRecord(
                metricKey = "steps",
                recordType = if (isMinute) "StepsRecord (1m)" else "StepsRecord (1h)",
                clientRecordId = recordId,
                clientRecordVersion = version,
                startEpochSec = ts,
                endEpochSec = endSec,
                startLocal = DiagnosticPlatform.formatEpochLocal(ts),
                endLocal = DiagnosticPlatform.formatEpochLocal(endSec),
                zoneOffset = formatMiTz(record.tzIn15Min),
                numericValue = record.steps.toDouble(),
                valueSummary = "${record.steps} steps" + if (record.workoutAdjusted) " (workout-adjusted)" else "",
                status = status,
                note = if (record.workoutAdjusted) "Bumped version (+1e12) for workout overlap deduction" else null,
            )
        }
    }

    fun buildPlannedDistanceRecords(
        samples: List<DistanceSample>,
        nowEpochSec: Long,
        status: String,
    ): List<PlannedHcRecord> {
        val clean = HealthDataNormalizer.normalizeDistance(samples, nowEpochSec)
        return clean.map { s ->
            val version = HealthRecordIds.counterVersion((s.meters * 1000).roundToLong(), s.startTime) +
                if (s.workoutAdjusted) HealthRecordIds.WORKOUT_ADJUSTMENT_VERSION_BUMP else 0L
            PlannedHcRecord(
                metricKey = "distance",
                recordType = "DistanceRecord",
                clientRecordId = HealthRecordIds.distance(s.startTime),
                clientRecordVersion = version,
                startEpochSec = s.startTime,
                endEpochSec = s.endTime,
                startLocal = DiagnosticPlatform.formatEpochLocal(s.startTime),
                endLocal = DiagnosticPlatform.formatEpochLocal(s.endTime),
                zoneOffset = formatMiTz(s.tzIn15Min),
                numericValue = s.meters,
                valueSummary = "${formatDouble1(s.meters)} m",
                status = status,
            )
        }
    }

    fun buildPlannedActiveCaloriesRecords(
        samples: List<ActiveCaloriesSample>,
        nowEpochSec: Long,
        status: String,
    ): List<PlannedHcRecord> {
        val clean = HealthDataNormalizer.normalizeActiveCalories(samples, nowEpochSec)
        return clean.map { s ->
            val version = HealthRecordIds.counterVersion((s.kilocalories * 1000).roundToLong(), s.startTime) +
                if (s.workoutAdjusted) HealthRecordIds.WORKOUT_ADJUSTMENT_VERSION_BUMP else 0L
            PlannedHcRecord(
                metricKey = "active_calories",
                recordType = "ActiveCaloriesBurnedRecord",
                clientRecordId = HealthRecordIds.activeCalories(s.startTime),
                clientRecordVersion = version,
                startEpochSec = s.startTime,
                endEpochSec = s.endTime,
                startLocal = DiagnosticPlatform.formatEpochLocal(s.startTime),
                endLocal = DiagnosticPlatform.formatEpochLocal(s.endTime),
                zoneOffset = formatMiTz(s.tzIn15Min),
                numericValue = s.kilocalories,
                valueSummary = "${formatDouble1(s.kilocalories)} kcal",
                status = status,
            )
        }
    }

    fun buildPlannedSleepRecords(
        sessions: List<SleepSession>,
        nowEpochSec: Long,
        status: String,
    ): List<PlannedHcRecord> {
        val clean = HealthDataNormalizer.normalizeSleep(sessions, nowEpochSec)
        return clean.map { s ->
            val durMin = (s.endTime - s.startTime) / 60L
            PlannedHcRecord(
                metricKey = "sleep",
                recordType = "SleepSessionRecord",
                clientRecordId = HealthRecordIds.sleepSession(s.startTime),
                clientRecordVersion = HealthRecordIds.counterVersion(
                    s.endTime,
                    s.stages.joinToString { "${it.startTime}:${it.stage}" },
                    s.tzIn15Min,
                ),
                startEpochSec = s.startTime,
                endEpochSec = s.endTime,
                startLocal = DiagnosticPlatform.formatEpochLocal(s.startTime),
                endLocal = DiagnosticPlatform.formatEpochLocal(s.endTime),
                zoneOffset = formatMiTz(s.tzIn15Min),
                numericValue = durMin.toDouble(),
                valueSummary = "${durMin}m (${s.stages.size} stages)",
                status = status,
            )
        }
    }

    fun buildPlannedWorkoutRecords(
        sessions: List<WorkoutSession>,
        nowEpochSec: Long,
        status: String,
    ): List<PlannedHcRecord> {
        val clean = HealthDataNormalizer.normalizeWorkouts(sessions, nowEpochSec)
        val out = mutableListOf<PlannedHcRecord>()
        for (w in clean) {
            val baseId = HealthRecordIds.workout(w.startTime)
            val durMin = (w.endTime - w.startTime) / 60L
            out += PlannedHcRecord(
                metricKey = "workouts",
                recordType = "ExerciseSessionRecord",
                clientRecordId = baseId,
                clientRecordVersion = HealthRecordIds.version(w.startTime, w.endTime, w.activityType),
                startEpochSec = w.startTime,
                endEpochSec = w.endTime,
                startLocal = DiagnosticPlatform.formatEpochLocal(w.startTime),
                endLocal = DiagnosticPlatform.formatEpochLocal(w.endTime),
                zoneOffset = formatMiTz(w.tzIn15Min),
                numericValue = durMin.toDouble(),
                valueSummary = "${w.activityType} · ${durMin}m" +
                    (w.totalSteps?.let { " · $it steps" } ?: "") +
                    (w.distanceMeters?.let { " · ${formatDouble1(it)}m" } ?: ""),
                status = status,
            )
            w.totalSteps?.takeIf { it > 0 }?.let { steps ->
                out += PlannedHcRecord(
                    metricKey = "workouts",
                    recordType = "StepsRecord (workout)",
                    clientRecordId = "$baseId:steps",
                    clientRecordVersion = HealthRecordIds.version(w.startTime, w.endTime, steps),
                    startEpochSec = w.startTime,
                    endEpochSec = w.endTime,
                    startLocal = DiagnosticPlatform.formatEpochLocal(w.startTime),
                    endLocal = DiagnosticPlatform.formatEpochLocal(w.endTime),
                    zoneOffset = formatMiTz(w.tzIn15Min),
                    numericValue = steps.toDouble(),
                    valueSummary = "$steps steps (written by workout factory)",
                    status = status,
                    note = "Workout-scoped StepsRecord written alongside ExerciseSessionRecord",
                )
            }
        }
        return out
    }

    fun buildPlannedHrSummary(
        samples: List<HeartRateSample>,
        nowEpochSec: Long,
        status: String,
    ): List<PlannedHcRecord> {
        val clean = HealthDataNormalizer.normalizeHeartRate(samples, nowEpochSec)
        return clean.groupBy { HealthRecordIds.heartRateWindowStart(it.timestamp) }
            .entries
            .sortedBy { it.key }
            .map { (windowStart, group) ->
                val ordered = group.sortedBy { it.timestamp }
                val avg = ordered.map { it.bpm }.average()
                PlannedHcRecord(
                    metricKey = "heart_rate",
                    recordType = "HeartRateRecord",
                    clientRecordId = HealthRecordIds.heartRateWindow(windowStart),
                    clientRecordVersion = HealthRecordIds.version(
                        ordered.joinToString("|") { "${it.timestamp}:${it.bpm}:${it.tzIn15Min}" },
                    ),
                    startEpochSec = ordered.first().timestamp,
                    endEpochSec = ordered.last().timestamp + 1L,
                    startLocal = DiagnosticPlatform.formatEpochLocal(ordered.first().timestamp),
                    endLocal = DiagnosticPlatform.formatEpochLocal(ordered.last().timestamp + 1L),
                    zoneOffset = formatMiTz(ordered.firstNotNullOfOrNull { it.tzIn15Min }),
                    numericValue = avg,
                    valueSummary = "${ordered.size} samples (avg ${avg.roundToLong()} bpm)",
                    status = status,
                )
            }
    }

    fun buildPlannedSpo2Records(
        samples: List<SpO2Sample>,
        nowEpochSec: Long,
        status: String,
    ): List<PlannedHcRecord> {
        val clean = HealthDataNormalizer.normalizeSpO2(samples, nowEpochSec)
        return clean.map { s ->
            PlannedHcRecord(
                metricKey = "spo2",
                recordType = "OxygenSaturationRecord",
                clientRecordId = HealthRecordIds.spo2(s.timestamp),
                clientRecordVersion = HealthRecordIds.version(s.timestamp, s.percentage, s.tzIn15Min),
                startEpochSec = s.timestamp,
                endEpochSec = s.timestamp,
                startLocal = DiagnosticPlatform.formatEpochLocal(s.timestamp),
                endLocal = DiagnosticPlatform.formatEpochLocal(s.timestamp),
                zoneOffset = formatMiTz(s.tzIn15Min),
                numericValue = s.percentage.toDouble(),
                valueSummary = "${s.percentage}%",
                status = status,
            )
        }
    }

    fun summarizeSleepDetails(sessions: List<SleepSession>): List<SleepDetailView> =
        sessions.map { s ->
            var deepSec = 0L
            var lightSec = 0L
            var remSec = 0L
            var awakeSec = 0L
            for (st in s.stages) {
                val dur = (st.endTime - st.startTime).coerceAtLeast(0L)
                when (HealthDataNormalizer.miSleepStageKind(st.stage)) {
                    HealthDataNormalizer.MiSleepStageKind.DEEP -> deepSec += dur
                    HealthDataNormalizer.MiSleepStageKind.LIGHT -> lightSec += dur
                    HealthDataNormalizer.MiSleepStageKind.REM -> remSec += dur
                    HealthDataNormalizer.MiSleepStageKind.AWAKE -> awakeSec += dur
                    HealthDataNormalizer.MiSleepStageKind.UNKNOWN -> Unit
                }
            }
            SleepDetailView(
                startLocal = DiagnosticPlatform.formatEpochLocal(s.startTime),
                endLocal = DiagnosticPlatform.formatEpochLocal(s.endTime),
                totalMinutes = (s.endTime - s.startTime) / 60L,
                deepMinutes = deepSec / 60L,
                lightMinutes = lightSec / 60L,
                remMinutes = remSec / 60L,
                awakeMinutes = awakeSec / 60L,
                stageCount = s.stages.size,
                avgHrvMs = s.avgHrvMs,
            )
        }

    fun formatMiTz(tzIn15Min: Int?): String {
        if (tzIn15Min == null) return "system"
        val totalMin = tzIn15Min * 15
        val sign = if (totalMin >= 0) "+" else "-"
        val absMin = kotlin.math.abs(totalMin)
        val h = absMin / 60
        val m = absMin % 60
        return "UTC$sign${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')} (mi=$tzIn15Min)"
    }

    fun formatDouble1(v: Double): String {
        val rounded = (v * 10.0).roundToLong()
        val whole = rounded / 10L
        val frac = kotlin.math.abs(rounded % 10L)
        return "$whole.$frac"
    }

    fun formatDouble2(v: Double): String {
        val rounded = (v * 100.0).roundToLong()
        val whole = rounded / 100L
        val frac = kotlin.math.abs(rounded % 100L).toString().padStart(2, '0')
        return "$whole.$frac"
    }
}
