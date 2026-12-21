package com.bettermifitness.sync.hub

import com.bettermifitness.sync.data.api.ActiveCaloriesSample
import com.bettermifitness.sync.data.api.DistanceSample
import com.bettermifitness.sync.data.api.HeartRateSample
import com.bettermifitness.sync.data.api.HrvSample
import com.bettermifitness.sync.data.api.SleepSession
import com.bettermifitness.sync.data.api.SpO2Sample
import com.bettermifitness.sync.data.api.StepsRecord
import com.bettermifitness.sync.data.api.WeightMeasurement
import com.bettermifitness.sync.data.api.WorkoutSession
import com.bettermifitness.sync.diagnostic.DiagnosticPlatform
import com.bettermifitness.sync.health.HealthDataNormalizer
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Aggregates normalized Mi Fitness sync data into Beijing-time daily records for
 * [HubLocalStore], imports Gangji backups, computes local Workout × HR previews,
 * and serializes upload payloads for `site-plugin` (`PUT /hub/v1/health`).
 */
class HubAggregator(
    private val localStore: HubLocalStore,
    private val siteSync: SiteSyncBridge,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun recordSyncedMiData(
        steps: List<StepsRecord> = emptyList(),
        distance: List<DistanceSample> = emptyList(),
        activeCalories: List<ActiveCaloriesSample> = emptyList(),
        sleep: List<SleepSession> = emptyList(),
        heartRate: List<HeartRateSample> = emptyList(),
        restingHeartRate: List<HeartRateSample> = emptyList(),
        spo2: List<SpO2Sample> = emptyList(),
        weight: List<WeightMeasurement> = emptyList(),
        hrv: List<HrvSample> = emptyList(),
        workouts: List<WorkoutSession> = emptyList(),
    ): Int {
        val dates = linkedSetOf<String>()

        val stepsByDate = steps.groupBy { r ->
            r.date.toLongOrNull()?.let { DiagnosticPlatform.epochToLocalDate(it) } ?: ""
        }.filterKeys { it.length == 10 }
        dates += stepsByDate.keys

        val distByDate = distance.groupBy { DiagnosticPlatform.epochToLocalDate(it.startTime) }
            .filterKeys { it.length == 10 }
        dates += distByDate.keys

        val calByDate = activeCalories.groupBy { DiagnosticPlatform.epochToLocalDate(it.startTime) }
            .filterKeys { it.length == 10 }
        dates += calByDate.keys

        val sleepByDate = sleep.groupBy { DiagnosticPlatform.epochToLocalDate(it.endTime) }
            .filterKeys { it.length == 10 }
        dates += sleepByDate.keys

        val hrByDate = heartRate.groupBy { DiagnosticPlatform.epochToLocalDate(it.timestamp) }
            .filterKeys { it.length == 10 }
        dates += hrByDate.keys

        val rhrByDate = restingHeartRate.groupBy { DiagnosticPlatform.epochToLocalDate(it.timestamp) }
            .filterKeys { it.length == 10 }
        dates += rhrByDate.keys

        val spo2ByDate = spo2.groupBy { DiagnosticPlatform.epochToLocalDate(it.timestamp) }
            .filterKeys { it.length == 10 }
        dates += spo2ByDate.keys

        val weightByDate = weight.groupBy { DiagnosticPlatform.epochToLocalDate(it.timestamp) }
            .filterKeys { it.length == 10 }
        dates += weightByDate.keys

        val hrvByDate = hrv.groupBy { DiagnosticPlatform.epochToLocalDate(it.timestamp) }
            .filterKeys { it.length == 10 }
        dates += hrvByDate.keys

        val workoutsByDate = workouts.groupBy { DiagnosticPlatform.epochToLocalDate(it.startTime) }
            .filterKeys { it.length == 10 }
        dates += workoutsByDate.keys

        if (dates.isEmpty()) return 0

        val existingMap = localStore.loadDays(dates.min(), dates.max()).associateBy { it.date }
        val updatedDays = dates.sorted().map { date ->
            val prev = existingMap[date]
            val daySteps = stepsByDate[date]?.sumOf { it.steps } ?: prev?.steps
            val dayDist = distByDate[date]?.sumOf { it.meters } ?: prev?.distanceMeters
            val workoutCal = workoutsByDate[date]?.sumOf { it.caloriesKcal ?: 0.0 } ?: 0.0
            val dayCal = if (calByDate.containsKey(date)) {
                (calByDate[date]?.sumOf { it.kilocalories } ?: 0.0) + workoutCal
            } else {
                prev?.activeCaloriesKcal
            }

            val daySleep = sleepByDate[date]?.maxByOrNull { it.endTime - it.startTime }?.let { s ->
                var deep = 0
                var light = 0
                var rem = 0
                var awake = 0
                val stages = s.stages.map { st ->
                    val mins = ((st.endTime - st.startTime) / 60L).toInt().coerceAtLeast(1)
                    val label = when (HealthDataNormalizer.miSleepStageKind(st.stage)) {
                        HealthDataNormalizer.MiSleepStageKind.DEEP -> {
                            deep += mins
                            "deep"
                        }
                        HealthDataNormalizer.MiSleepStageKind.LIGHT -> {
                            light += mins
                            "light"
                        }
                        HealthDataNormalizer.MiSleepStageKind.REM -> {
                            rem += mins
                            "rem"
                        }
                        HealthDataNormalizer.MiSleepStageKind.AWAKE -> {
                            awake += mins
                            "awake"
                        }
                        HealthDataNormalizer.MiSleepStageKind.UNKNOWN -> {
                            light += mins
                            "unknown"
                        }
                    }
                    HubSleepStage(start = st.startTime, end = st.endTime, stage = label)
                }
                val totalMins = ((s.endTime - s.startTime) / 60L).toInt().coerceAtLeast(deep + light + rem)
                HubSleepRecord(
                    startEpochSec = s.startTime,
                    endEpochSec = s.endTime,
                    totalMinutes = totalMins,
                    deepMinutes = deep,
                    lightMinutes = light,
                    remMinutes = rem,
                    awakeMinutes = awake,
                    stages = stages,
                )
            } ?: prev?.sleep

            val dayHr = hrByDate[date]?.takeIf { it.isNotEmpty() }?.let { list ->
                val sorted = list.sortedBy { it.timestamp }.distinctBy { it.timestamp }
                HubHeartRateRecord(
                    avg = sorted.map { it.bpm }.average().roundToInt(),
                    min = sorted.minOf { it.bpm },
                    max = sorted.maxOf { it.bpm },
                    count = sorted.size,
                    samples = sorted.map { listOf(it.timestamp, it.bpm.toLong()) },
                )
            } ?: prev?.heartRate

            val dayRhr = rhrByDate[date]?.maxByOrNull { it.timestamp }?.bpm ?: prev?.restingHeartRateBpm
            val daySpo2List = spo2ByDate[date]
            val daySpo2Avg = daySpo2List?.takeIf { it.isNotEmpty() }?.map { it.percentage }?.average()
                ?: prev?.spo2Avg
            val daySpo2Min = daySpo2List?.takeIf { it.isNotEmpty() }?.minOf { it.percentage } ?: prev?.spo2Min
            val daySpo2Cnt = daySpo2List?.size ?: prev?.spo2Samples
            val dayWeight = weightByDate[date]?.maxByOrNull { it.timestamp }?.weightKg ?: prev?.weightKg
            val dayHrv = hrvByDate[date]?.takeIf { it.isNotEmpty() }?.map { it.hrvMs }?.average() ?: prev?.hrvAvgMs
            val dayMiWorkouts = workoutsByDate[date]?.map { w ->
                HubMiWorkoutRecord(
                    id = "mi-${w.startTime}",
                    name = w.activityType,
                    sportType = w.activityType,
                    startEpochSec = w.startTime,
                    endEpochSec = w.endTime,
                    durationSec = (w.endTime - w.startTime).coerceAtLeast(0L),
                    caloriesKcal = w.caloriesKcal,
                    avgHr = w.avgHeartRateBpm,
                    maxHr = w.maxHeartRateBpm,
                    distanceMeters = w.distanceMeters,
                    steps = w.totalSteps,
                )
            } ?: prev?.miWorkouts.orEmpty()

            HubDayRecord(
                date = date,
                steps = daySteps,
                distanceMeters = dayDist,
                activeCaloriesKcal = dayCal,
                restingHeartRateBpm = dayRhr,
                spo2Avg = daySpo2Avg,
                spo2Min = daySpo2Min,
                spo2Samples = daySpo2Cnt,
                weightKg = dayWeight,
                hrvAvgMs = dayHrv,
                sleep = daySleep,
                heartRate = dayHr,
                miWorkouts = dayMiWorkouts,
            )
        }

        localStore.upsertDays(updatedDays)
        DiagnosticPlatform.log(
            "HUB_LOCAL_UPSERT",
            mapOf("daysUpdated" to updatedDays.size, "range" to "${updatedDays.first().date}..${updatedDays.last().date}"),
        )
        return updatedDays.size
    }

    /**
     * Parses a Gangji (`gangji-backup` v1/v2) JSON export and imports its strength workouts
     * into [HubLocalStore] so they can be fused with Mi Watch heart rate locally and uploaded.
     */
    suspend fun importGangjiBackupJson(rawJson: String): Int {
        val root = json.parseToJsonElement(rawJson).jsonObject
        require(root["format"]?.jsonPrimitive?.content == "gangji-backup") {
            "不是有效的杠迹备份文件（format != gangji-backup）"
        }
        val history = root["history"]?.jsonArray ?: JsonArray(emptyList())
        val parsed = history.mapNotNull { elem -> parseGangjiWorkout(elem.jsonObject) }
        if (parsed.isNotEmpty()) {
            localStore.upsertWorkouts(parsed)
        }
        return parsed.size
    }

    private fun parseGangjiWorkout(obj: JsonObject): HubFitnessWorkout? {
        val session = obj["session"]?.jsonPrimitive?.content ?: return null
        val startedMs = obj["startedAt"]?.jsonPrimitive?.longOrNull ?: return null
        val endedMs = obj["endedAt"]?.jsonPrimitive?.longOrNull ?: startedMs
        val startedSec = startedMs / 1000L
        val endedSec = endedMs / 1000L
        val date = DiagnosticPlatform.epochToLocalDate(startedSec)
        val marks = obj["marks"]?.jsonObject
        val notes = obj["notes"]?.jsonObject
        var totalVol = 0.0
        var completed = 0

        val moves = obj["moves"]?.jsonArray.orEmpty().mapNotNull { mEl ->
            val mObj = mEl as? JsonObject ?: return@mapNotNull null
            val key = mObj["key"]?.jsonPrimitive?.content.orEmpty()
            val name = mObj["name"]?.jsonPrimitive?.content ?: "未命名动作"
            val log = mObj["log"]?.jsonPrimitive?.content ?: "weight_reps"
            val load = mObj["load"]?.jsonPrimitive?.content ?: "total"
            val sides = mObj["sides"]?.jsonPrimitive?.content ?: "both"
            val isTimed = log in setOf("time", "weight_time", "distance_time")
            val sets = mObj["sets"]?.jsonArray.orEmpty().mapIndexedNotNull { idx, rowEl ->
                val row = rowEl as? JsonArray ?: return@mapIndexedNotNull null
                if (row.size < 4) return@mapIndexedNotNull null
                val setId = row[0].jsonPrimitive.intOrNull ?: (idx + 1)
                val weightKg = (row[1].jsonPrimitive.intOrNull ?: 0) / 10.0
                val col2 = row[2].jsonPrimitive.intOrNull ?: 0
                val done = (row[3].jsonPrimitive.intOrNull ?: 0) == 1
                val mark = marks?.get(setId.toString()) as? JsonObject
                if (done) {
                    completed++
                    if (!isTimed && weightKg > 0 && col2 > 0) {
                        val lf = if (load == "per_hand") 2.0 else 1.0
                        val sf = if (sides == "single") 2.0 else 1.0
                        totalVol += weightKg * col2 * lf * sf
                    }
                }
                HubExerciseSet(
                    setId = setId,
                    setNumber = idx + 1,
                    weightKg = weightKg,
                    reps = if (isTimed) null else col2,
                    durationSec = if (isTimed) col2 else null,
                    distanceMeters = mark?.get("d")?.jsonPrimitive?.intOrNull,
                    side = mark?.get("side")?.jsonPrimitive?.content,
                    done = done,
                    setType = mark?.get("t")?.jsonPrimitive?.content ?: "normal",
                    rpe = mark?.get("rpe")?.jsonPrimitive?.doubleOrNull,
                    startedAtSec = mark?.get("startedAt")?.jsonPrimitive?.longOrNull?.let { if (it > 1e12) it / 1000L else it },
                    endedAtSec = (mark?.get("endedAt") ?: mark?.get("completedAt") ?: mark?.get("at"))
                        ?.jsonPrimitive?.longOrNull?.let { if (it > 1e12) it / 1000L else it },
                    restSeconds = mark?.get("restSeconds")?.jsonPrimitive?.intOrNull ?: 90,
                )
            }
            HubExercise(
                key = key,
                name = name,
                log = log,
                load = load,
                sides = sides,
                note = notes?.get(key)?.jsonPrimitive?.content,
                sets = sets,
            )
        }

        return HubFitnessWorkout(
            id = "gangji:$session",
            source = "gangji",
            date = date,
            name = obj["name"]?.jsonPrimitive?.content ?: "力量训练",
            startedAtSec = startedSec,
            endedAtSec = endedSec,
            totalVolumeKg = (totalVol * 10.0).roundToInt() / 10.0,
            completedSets = completed,
            exercises = moves,
        )
    }

    suspend fun buildUploadPayload(merge: Boolean = true): HubHealthUploadPayload {
        val days = localStore.loadDays()
        val workouts = localStore.loadWorkouts(limit = 500)
        return HubHealthUploadPayload(
            exportedAt = Clock.System.now().toEpochMilliseconds(),
            merge = merge,
            timeZone = DiagnosticPlatform.localTimeZoneId(),
            days = days,
            workouts = workouts,
        )
    }

    suspend fun uploadToSiteNow(merge: Boolean = true): SiteSyncResult {
        val payload = buildUploadPayload(merge = merge)
        val encoded = json.encodeToString(payload)
        return siteSync.uploadHealthSnapshot(
            payloadJson = encoded,
            exportedAtMs = payload.exportedAt,
            daysCount = payload.days.size,
        )
    }

    suspend fun uploadToSiteIfAutoEnabled(): SiteSyncResult? {
        val status = siteSync.loadStatus()
        if (!status.enabled || !status.autoUploadAfterSync || !status.hasGatewayToken || !status.hasUploadKey) {
            return null
        }
        return uploadToSiteNow(merge = true)
    }

    suspend fun buildLocalWorkoutHrPreviews(limit: Int = 15): List<HubWorkoutHrPreview> {
        val days = localStore.loadDays()
        val daysByDate = days.associateBy { it.date }
        val allHr = days.flatMap { d ->
            d.heartRate?.samples.orEmpty().mapNotNull { tuple ->
                if (tuple.size >= 2) tuple[0] to tuple[1].toInt() else null
            }
        }.sortedBy { it.first }

        val workouts = localStore.loadWorkouts(limit = limit)
        val miWorkoutsFallback = if (workouts.isEmpty()) {
            days.flatMap { d ->
                d.miWorkouts.map { mw ->
                    HubFitnessWorkout(
                        id = mw.id,
                        source = "mi_fitness",
                        date = d.date,
                        name = mw.name,
                        sportType = mw.sportType,
                        startedAtSec = mw.startEpochSec,
                        endedAtSec = mw.endEpochSec,
                    )
                }
            }.sortedByDescending { it.startedAtSec }.take(limit)
        } else {
            workouts
        }

        return miWorkoutsFallback.map { w ->
            val matched = allHr.filter { (ts, _) -> ts in (w.startedAtSec - 60L)..(w.endedAtSec + 120L) }
            val day = daysByDate[w.date]
            HubWorkoutHrPreview(
                workoutId = w.id,
                date = w.date,
                name = w.name,
                source = w.source,
                durationMinutes = ((w.endedAtSec - w.startedAtSec) / 60L).toInt().coerceAtLeast(1),
                totalVolumeKg = w.totalVolumeKg,
                matchedHrSamples = matched.size,
                avgHr = matched.takeIf { it.isNotEmpty() }?.map { it.second }?.average()?.roundToInt(),
                maxHr = matched.maxOfOrNull { it.second },
                sameDaySleepMinutes = day?.sleep?.totalMinutes,
                sameDayRhr = day?.restingHeartRateBpm,
            )
        }
    }

    suspend fun exportLocalHubJson(): String {
        val payload = buildUploadPayload(merge = false)
        return json.encodeToString(payload)
    }
}
