package com.bettermifitness.sync.hub

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class HubSleepStage(
    val start: Long,
    val end: Long,
    val stage: String,
)

@Serializable
data class HubSleepRecord(
    val startEpochSec: Long,
    val endEpochSec: Long,
    val totalMinutes: Int,
    val deepMinutes: Int,
    val lightMinutes: Int,
    val remMinutes: Int,
    val awakeMinutes: Int,
    val stages: List<HubSleepStage> = emptyList(),
)

@Serializable
data class HubHeartRateRecord(
    val avg: Int? = null,
    val min: Int? = null,
    val max: Int? = null,
    val count: Int = 0,
    /** Compact [epochSec, bpm] tuples matching site-plugin/worker/fusion.js */
    val samples: List<List<Long>> = emptyList(),
)

/** Compact consecutive measured seconds. A missing reading always starts a new run. */
@Serializable
data class HubHeartRateRun(val startEpochSec: Long, val bpm: List<Int>)

@Serializable
data class HubMiWorkoutRecord(
    val id: String,
    val name: String,
    val sportType: String,
    val startEpochSec: Long,
    val endEpochSec: Long,
    val durationSec: Long,
    val caloriesKcal: Double? = null,
    val avgHr: Int? = null,
    val maxHr: Int? = null,
    val distanceMeters: Double? = null,
    val steps: Int? = null,
    /** Absent on legacy snapshots. Empty means that this record has no usable detail. */
    val heartRateRuns: List<HubHeartRateRun>? = null,
)

@Serializable
data class HubDayRecord(
    val date: String,
    val steps: Int? = null,
    val distanceMeters: Double? = null,
    val activeCaloriesKcal: Double? = null,
    val restingHeartRateBpm: Int? = null,
    val spo2Avg: Double? = null,
    val spo2Min: Int? = null,
    val spo2Samples: Int? = null,
    val weightKg: Double? = null,
    val hrvAvgMs: Double? = null,
    val sleep: HubSleepRecord? = null,
    val heartRate: HubHeartRateRecord? = null,
    val miWorkouts: List<HubMiWorkoutRecord> = emptyList(),
    val sportHeartRateChecked: Boolean = false,
)

@Serializable
data class HubExerciseSet(
    val setId: Int,
    val setNumber: Int,
    val weightKg: Double,
    val reps: Int? = null,
    val durationSec: Int? = null,
    val distanceMeters: Int? = null,
    val side: String? = null,
    val done: Boolean = true,
    val setType: String = "normal",
    val rpe: Double? = null,
    val startedAtSec: Long? = null,
    val endedAtSec: Long? = null,
    val completedAtMs: Long? = null,
    val restSeconds: Int = 90,
)

@Serializable
data class HubExercise(
    val key: String = "",
    val name: String,
    val log: String = "weight_reps",
    val load: String = "total",
    val sides: String = "both",
    val note: String? = null,
    val sets: List<HubExerciseSet> = emptyList(),
)

@Serializable
data class HubFitnessWorkout(
    val id: String,
    val source: String = "gangji",
    val date: String,
    val name: String,
    val sportType: String = "strength_training",
    val startedAtSec: Long,
    val endedAtSec: Long,
    val pausedMinutes: Int = 0,
    val totalVolumeKg: Double = 0.0,
    val completedSets: Int = 0,
    val workingSets: Int = 0,
    val sessionNote: String? = null,
    val exercises: List<HubExercise> = emptyList(),
)

/**
 * 9-metric daily body composition & circumferences imported from LaiYingDe (`personal.measurements[]`).
 */
@Serializable
data class HubBodyMeasurement(
    val date: String,
    val heightCm: Double? = null,
    val weightKg: Double? = null,
    val bodyFatPct: Double? = null,
    val skeletalMuscleKg: Double? = null,
    val chestCm: Double? = null,
    val waistCm: Double? = null,
    val hipCm: Double? = null,
    val armCm: Double? = null,
    val thighCm: Double? = null,
)

@Serializable
data class HubTrainingPlan(
    val ref: Long = 0L,
    val name: String,
    val restSeconds: Int = 90,
    val moveCount: Int = 0,
    val moveNames: List<String> = emptyList(),
    val hasCycle: Boolean = false,
    val moves: JsonArray? = null,
    val cycle: JsonElement? = null,
)

/**
 * Snapshot metadata & companion records imported from LaiYingDe v2 (`exerciseIds = 2, planRevision = 2`).
 */
@Serializable
data class HubGangjiMeta(
    val exerciseIdsVersion: Int = 2,
    val planRevision: Int = 2,
    val exportedAtMs: Long = 0L,
    val activeGymName: String? = null,
    val scheduleMethod: String? = null,
    val schedule: JsonObject? = null,
    val rotationIndex: Int = 0,
    val fixedWeekPlanRefs: List<Long> = emptyList(),
    val rotateOrderPlanRefs: List<Long> = emptyList(),
    val scheduleExceptions: Map<String, Long> = emptyMap(),
    val plans: List<HubTrainingPlan> = emptyList(),
    val bodyMeasurements: List<HubBodyMeasurement> = emptyList(),
)

@Serializable
data class HubSourceInfo(
    val app: String = "better-mi-fitness-sync",
    val appVersion: String = "2.5.0",
    val miRegion: String = "cn",
)

@Serializable
data class HubHealthUploadPayload(
    val format: String = "mi-health-hub",
    val version: Int = 1,
    val exportedAt: Long,
    val merge: Boolean = true,
    val timeZone: String = "Asia/Shanghai",
    val source: HubSourceInfo = HubSourceInfo(),
    val days: List<HubDayRecord> = emptyList(),
    val workouts: List<HubFitnessWorkout> = emptyList(),
)

data class HubLocalStats(
    val healthDaysCount: Int = 0,
    val earliestDate: String? = null,
    val latestDate: String? = null,
    val totalHrSamples: Int = 0,
    val fitnessWorkoutsCount: Int = 0,
    val bodyMeasurementsCount: Int = 0,
    val plansCount: Int = 0,
    val activeGymName: String? = null,
)

data class HubSiteConfigStatus(
    val enabled: Boolean = false,
    val siteUrl: String = "",
    val hasGatewayToken: Boolean = false,
    val hasUploadKey: Boolean = false,
    val autoUploadAfterSync: Boolean = true,
    val lastUploadAtMs: Long = 0L,
    val lastUploadDays: Int = 0,
    val lastError: String? = null,
)

/** Saved settings are not a live connectivity check. */
val HubSiteConfigStatus.hasCredentials: Boolean
    get() = siteUrl.isNotBlank() && hasGatewayToken && hasUploadKey

val HubSiteConfigStatus.configured: Boolean
    get() = enabled && hasCredentials

data class SiteSyncResult(
    val success: Boolean,
    val httpCode: Int = 0,
    val message: String = "",
    val daysUploaded: Int = 0,
    val workoutsCount: Int = 0,
    val remoteHealthDays: Int? = null,
    val remoteGangjiWorkouts: Int? = null,
)

data class GangjiPullResult(
    val success: Boolean,
    val httpCode: Int = 0,
    val hasData: Boolean = false,
    val backupJson: String? = null,
    val message: String = "",
)

data class GangjiImportSummary(
    val workoutsImported: Int,
    val bodyMeasurementsImported: Int,
    val plansImported: Int,
)

data class HubSetHeartRate(
    val avgHr: Double?,
    val peakHr: Int?,
    val postRest60sHr: Int?,
    val hrRecoveryDropBpm: Int?,
)

data class WorkoutSetPoint(val set: HubExerciseSet, val timeSec: Double, val bpm: Int?)

/** Sorted, timestamped workout samples. Gaps break the chart instead of interpolating absent readings. */
data class WorkoutHeartTimeline(
    val start: Long,
    val end: Long,
    val samples: List<Pair<Long, Int>>,
    val completedSets: List<HubExerciseSet> = emptyList(),
    val fromSportRecord: Boolean = false,
) {
    val intervalSec = samples.zipWithNext { a, b -> b.first - a.first }.sorted()
        .let { if (it.isEmpty()) null else (it[it.size / 2] + it[(it.size - 1) / 2]) / 2.0 }
    val gapLimitSec = if (fromSportRecord) 1.0 else ((intervalSec ?: 60.0) * 1.5).coerceIn(5.0, 90.0)
    // Only a sample from the completion second can be labelled as that instant's BPM.
    // The set window and recovery calculations are independent of this point.
    val points = completedSets.mapNotNull { set ->
        if (!set.done) return@mapNotNull null
        val time = set.completedAtMs?.div(1000.0) ?: set.endedAtSec?.toDouble() ?: return@mapNotNull null
        if (time <= 0 || time < start || time >= end + 1.0) return@mapNotNull null
        val index = samples.binarySearchBy(time.toLong()) { it.first }
        WorkoutSetPoint(set, time.coerceAtMost(end.toDouble()), samples.getOrNull(index)?.second)
    }
    val markers get() = points.map { it.timeSec to it.bpm?.toDouble() }

    fun closestPointIndex(fraction: Float): Int {
        val time = start + fraction.coerceIn(0f, 1f).toDouble() * (end - start)
        return points.indices.minByOrNull { kotlin.math.abs(points[it].timeSec - time) } ?: -1
    }

    val gaps = buildList {
        var previous = start
        for ((index, point) in samples.withIndex()) {
            val ts = point.first
            if (ts - previous > gapLimitSec || (fromSportRecord && index == 0 && ts > start)) add(previous to ts)
            previous = ts
        }
        if (end - previous > gapLimitSec || (fromSportRecord && end > previous)) add(previous to end)
    }

    /**
     * Use the first set's execution window and up to 90 s after the last set.
     * For alternating exercises split at each change, without joining unrelated
     * time spans or claiming that an estimated window is a measured start.
     */
    fun slicesFor(exercise: HubExercise): List<WorkoutHeartTimeline> {
        val ids = exercise.sets.filter { it.done }.map { it.setId }.toSet()
        if (ids.isEmpty() || end <= start) return emptyList()
        val ordered = points.sortedBy { it.timeSec }
        fun windowStart(p: WorkoutSetPoint): Long {
            val at = p.timeSec.toLong()
            return p.set.startedAtSec?.takeIf { it in start..at }
                ?: (at - (p.set.durationSec?.takeIf { it > 0 } ?: 45))
        }
        return buildList {
            var i = 0
            while (i < ordered.size) {
                if (ordered[i].set.setId !in ids) { i++; continue }
                val first = i
                while (i < ordered.size && ordered[i].set.setId in ids) i++
                val lastTime = ordered[i - 1].timeSec.toLong()
                val previous = ordered.getOrNull(first - 1)?.timeSec?.toLong()
                val next = ordered.getOrNull(i)?.let(::windowStart)
                val a = maxOf(start, windowStart(ordered[first]), previous?.plus(1) ?: start)
                    .coerceAtMost(ordered[first].timeSec.toLong())
                val b = minOf(end, lastTime + 90, next?.minus(1) ?: end).coerceAtLeast(lastTime)
                val inSlice = samples.filter { it.first in a..b }
                add(WorkoutHeartTimeline(a, b, inSlice, ordered.subList(first, i).map { it.set }, fromSportRecord))
            }
        }
    }
}

data class HubWorkoutHrPreview(
    val workoutId: String,
    val date: String,
    val name: String,
    val source: String,
    val durationMinutes: Int,
    val totalVolumeKg: Double,
    val workingSets: Int = 0,
    val matchedHrSamples: Int,
    val timeline: WorkoutHeartTimeline? = null,
    val avgHr: Int?,
    val maxHr: Int?,
    val sameDaySleepMinutes: Int?,
    val sameDayRhr: Int?,
    val exerciseSummaries: List<String> = emptyList(),
    val setHeartRates: Map<Int, HubSetHeartRate> = emptyMap(),
    val sessionNote: String? = null,
)
