package com.bettermifitness.sync.hub

import kotlinx.serialization.Serializable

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
    val totalVolumeKg: Double = 0.0,
    val completedSets: Int = 0,
    val exercises: List<HubExercise> = emptyList(),
)

@Serializable
data class HubSourceInfo(
    val app: String = "better-mi-fitness-sync",
    val appVersion: String = "2.0.0",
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

data class HubWorkoutHrPreview(
    val workoutId: String,
    val date: String,
    val name: String,
    val source: String,
    val durationMinutes: Int,
    val totalVolumeKg: Double,
    val matchedHrSamples: Int,
    val avgHr: Int?,
    val maxHr: Int?,
    val sameDaySleepMinutes: Int?,
    val sameDayRhr: Int?,
)
