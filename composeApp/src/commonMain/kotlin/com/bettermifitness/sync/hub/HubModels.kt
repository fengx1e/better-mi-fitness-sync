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
    val appVersion: String = "2.4.2-rc2",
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

/** Sorted, timestamped workout samples. Gaps break the chart instead of interpolating absent readings. */
data class WorkoutHeartTimeline(
    val start: Long,
    val end: Long,
    val samples: List<Pair<Long, Int>>,
    val completedSets: List<HubExerciseSet> = emptyList(),
) {
    val intervalSec = samples.zipWithNext { a, b -> b.first - a.first }.sorted()
        .let { if (it.isEmpty()) null else (it[it.size / 2] + it[(it.size - 1) / 2]) / 2.0 }
    val gapLimitSec = ((intervalSec ?: 60.0) * 1.5).coerceIn(5.0, 90.0)
    // Put a marker on the line only where there was a reading during the set.
    // A hollow marker on the time axis represents a missing match, never a synthetic BPM.
    val markers = completedSets.mapNotNull { set ->
        val time = set.completedAtMs?.div(1000.0) ?: set.endedAtSec?.toDouble() ?: return@mapNotNull null
        if (time < start || time >= end + 1.0) return@mapNotNull null
        val index = samples.binarySearchBy(time.toLong()) { it.first }.let { if (it < 0) -it - 2 else it }
        val before = samples.getOrNull(index)
        val after = samples.getOrNull(index + 1)
        val seconds = set.durationSec?.takeIf { it > 0 } ?: 45
        val bpm = when {
            before == null -> null
            time - before.first < 1 -> before.second.toDouble()
            after != null && time - before.first <= seconds && after.first - before.first in 1L..gapLimitSec.toLong() ->
                before.second + (after.second - before.second) * (time - before.first) / (after.first - before.first)
            else -> null
        }
        time.coerceAtMost(end.toDouble()) to bpm
    }
    val gaps = buildList {
        var previous = start
        for ((ts, _) in samples) {
            if (ts - previous > gapLimitSec) add(previous to ts)
            previous = ts
        }
        if (end - previous > gapLimitSec) add(previous to end)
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
