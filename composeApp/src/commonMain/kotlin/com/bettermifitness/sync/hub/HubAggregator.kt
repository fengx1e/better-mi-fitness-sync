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
import com.bettermifitness.sync.diagnostic.DiagnosticAnalyzer
import com.bettermifitness.sync.diagnostic.DiagnosticPlatform
import com.bettermifitness.sync.health.HealthDataNormalizer
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Aggregates normalized Mi Fitness sync data into Beijing-time daily records for
 * [HubLocalStore], imports full LaiYingDe (`gangji-backup` v2, exerciseIds=2, planRevision=2)
 * workouts/body-measurements/plans/schedule, pulls LaiYingDe snapshots from the shared Private Site,
 * computes local Workout × HR previews, and serializes upload payloads for `site-plugin`.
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
        sportRecordsChecked: Boolean = workouts.isNotEmpty(),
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
            val previousRecords = prev?.miWorkouts.orEmpty().associateBy { it.startEpochSec }
            val dayMiWorkouts = workoutsByDate[date]?.map { w ->
                val cached = previousRecords[w.startTime]?.takeIf { it.matches(w) }
                val runs = w.toSportRuns().ifEmpty { cached?.heartRateRuns.orEmpty() }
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
                    heartRateRuns = runs.takeIf { sportRecordsChecked || it.isNotEmpty() },
                )
            }.orEmpty()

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
                // A short sync can start partway through a day that has more than one workout.
                miWorkouts = (previousRecords + dayMiWorkouts.associateBy { it.startEpochSec })
                    .values.sortedBy { it.startEpochSec },
                sportHeartRateChecked = sportRecordsChecked || prev?.sportHeartRateChecked == true,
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
     * Parses a LaiYingDe (`gangji-backup` v1/v2, exerciseIds=2, planRevision=2) JSON snapshot and
     * imports strength workouts (including `kept[]` and `pausedMs`), 9-metric body measurements,
     * training plans (`templates[]`), and optional `trainingSettings` (gyms & schedule) into [HubLocalStore].
     */
    suspend fun importGangjiBackupJson(rawJson: String): GangjiImportSummary {
        val root = json.parseToJsonElement(rawJson).jsonObject
        require(root["format"]?.jsonPrimitive?.content in setOf("gangji-backup", "laiyingde-backup")) {
            "请选择从「来硬的」导出的 JSON 备份文件，支持新旧两种格式。"
        }
        val history = root["history"]?.jsonArray ?: JsonArray(emptyList())
        val parsedWorkouts = history.mapNotNull { elem ->
            (elem as? JsonObject)?.let { parseGangjiWorkout(it) }
        }
        if (parsedWorkouts.isNotEmpty()) {
            localStore.upsertWorkouts(parsedWorkouts)
        }

        val appObj = root["app"] as? JsonObject
        val personalObj = root["personal"] as? JsonObject
        val templatesArr = root["templates"] as? JsonArray
        val plans = templatesArr.orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            val movesArr = obj["moves"] as? JsonArray
            HubTrainingPlan(
                ref = obj["ref"]?.jsonPrimitive?.longOrNull ?: obj["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                name = name,
                restSeconds = obj["restSeconds"]?.jsonPrimitive?.intOrNull ?: 90,
                moveCount = movesArr?.size ?: 0,
                moveNames = movesArr.orEmpty().mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.content },
                hasCycle = obj["cycle"] != null,
                moves = movesArr,
                cycle = obj["cycle"],
            )
        }

        val measurements = (personalObj?.get("measurements") as? JsonArray).orEmpty().mapNotNull { el ->
            val m = el as? JsonObject ?: return@mapNotNull null
            val day = m["day"]?.jsonPrimitive?.content?.takeIf { it.length == 10 } ?: return@mapNotNull null
            HubBodyMeasurement(
                date = day,
                heightCm = m["height"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 },
                weightKg = m["weight"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 },
                bodyFatPct = m["bodyFat"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 },
                skeletalMuscleKg = m["skeletalMuscle"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 },
                chestCm = m["chest"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 },
                waistCm = m["waist"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 },
                hipCm = m["hip"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 },
                armCm = m["arm"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 },
                thighCm = m["thigh"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 },
            )
        }.sortedBy { it.date }

        val trainingSettings = personalObj?.get("trainingSettings") as? JsonObject
        val gymsObj = (trainingSettings?.get("gyms") ?: personalObj?.get("gyms")) as? JsonObject
        val activeGymId = gymsObj?.get("active")?.jsonPrimitive?.content
        val activeGymName = (gymsObj?.get("items") as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .firstOrNull { it["id"]?.jsonPrimitive?.content == activeGymId }
            ?.get("name")?.jsonPrimitive?.content

        val scheduleObj = trainingSettings?.get("schedule") as? JsonObject
        val scheduleMethod = scheduleObj?.get("method")?.jsonPrimitive?.content
        val fixedWeek = (scheduleObj?.get("week") as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.longOrNull }
        val planRefs = plans.map { it.ref }.toSet()
        val rotateOrder = (scheduleObj?.get("order") as? JsonArray).orEmpty()
            .mapNotNull { it.jsonPrimitive.longOrNull }.filter { it in planRefs }
        var rotationIndex = 0
        if (scheduleMethod == "rotate" && rotateOrder.isNotEmpty()) {
            val since = scheduleObj["since"]?.jsonPrimitive?.longOrNull ?: 0L
            history.filterIsInstance<JsonObject>().sortedBy { it["endedAt"]?.jsonPrimitive?.longOrNull }.forEach { w ->
                if ((w["endedAt"]?.jsonPrimitive?.longOrNull ?: 0L) >= since &&
                    w["templateId"]?.jsonPrimitive?.longOrNull == rotateOrder[rotationIndex]
                ) rotationIndex = (rotationIndex + 1) % rotateOrder.size
            }
            val skip = scheduleObj["skip"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0
            rotationIndex = (rotationIndex + skip % rotateOrder.size) % rotateOrder.size
        }
        val exceptions = (scheduleObj?.get("exceptions") as? JsonObject)?.entries?.mapNotNull { (k, v) ->
            v.jsonPrimitive.longOrNull?.let { k to it }
        }?.toMap().orEmpty()

        localStore.saveGangjiMeta(
            HubGangjiMeta(
                exerciseIdsVersion = appObj?.get("exerciseIds")?.jsonPrimitive?.intOrNull ?: 1,
                planRevision = appObj?.get("planRevision")?.jsonPrimitive?.intOrNull ?: 1,
                exportedAtMs = root["exportedAt"]?.jsonPrimitive?.longOrNull ?: 0L,
                activeGymName = activeGymName,
                scheduleMethod = scheduleMethod,
                schedule = scheduleObj,
                rotationIndex = rotationIndex,
                fixedWeekPlanRefs = fixedWeek,
                rotateOrderPlanRefs = rotateOrder,
                scheduleExceptions = exceptions,
                plans = plans,
                bodyMeasurements = measurements,
            ),
        )

        return GangjiImportSummary(
            workoutsImported = parsedWorkouts.size,
            bodyMeasurementsImported = measurements.size,
            plansImported = plans.size,
        )
    }

    /**
     * Pulls the latest LaiYingDe v2 backup directly from the shared Super Unified Private Site
     * (`GET /hub/v1/gangji/export`) and imports it into [HubLocalStore].
     */
    suspend fun pullAndImportGangjiFromSite(): Result<GangjiImportSummary> {
        val pull = siteSync.pullGangjiBackup()
        if (!pull.success) {
            return Result.failure(IllegalStateException(pull.message.ifBlank { "拉取「来硬的」数据失败" }))
        }
        val raw = pull.backupJson
        if (!pull.hasData || raw.isNullOrBlank()) {
            return Result.success(GangjiImportSummary(0, 0, 0))
        }
        return runCatching { importGangjiBackupJson(raw) }
    }

    private fun parseGangjiWorkout(obj: JsonObject): HubFitnessWorkout? {
        val session = obj["session"]?.jsonPrimitive?.content ?: return null
        val startedMs = obj["startedAt"]?.jsonPrimitive?.longOrNull ?: return null
        val endedMs = obj["endedAt"]?.jsonPrimitive?.longOrNull ?: startedMs
        val pausedMs = (obj["pausedMs"]?.jsonPrimitive?.longOrNull ?: 0L).coerceAtLeast(0L)
        val startedSec = startedMs / 1000L
        val endedSec = endedMs / 1000L
        val date = DiagnosticPlatform.epochToLocalDate(startedSec)
        val marks = obj["marks"] as? JsonObject
        val notes = obj["notes"] as? JsonObject
        var totalVol = 0.0
        var completed = 0
        var working = 0

        val allGroups = buildList {
            (obj["moves"] as? JsonArray)?.forEach { add(it) }
            (obj["kept"] as? JsonArray)?.forEach { add(it) }
        }

        val moves = allGroups.mapNotNull { mEl ->
            val mObj = mEl as? JsonObject ?: return@mapNotNull null
            val key = mObj["key"]?.jsonPrimitive?.content.orEmpty()
            val name = mObj["name"]?.jsonPrimitive?.content ?: "未命名动作"
            val log = mObj["log"]?.jsonPrimitive?.content ?: "weight_reps"
            val load = mObj["load"]?.jsonPrimitive?.content ?: "total"
            val sides = mObj["sides"]?.jsonPrimitive?.content ?: "both"
            val isTimed = log in setOf("time", "weight_time", "distance_time")
            val sets = (mObj["sets"] as? JsonArray).orEmpty().mapIndexedNotNull { idx, rowEl ->
                val row = rowEl as? JsonArray ?: return@mapIndexedNotNull null
                if (row.size < 4) return@mapIndexedNotNull null
                val setId = row[0].jsonPrimitive.intOrNull ?: (idx + 1)
                val weightKg = (row[1].jsonPrimitive.intOrNull ?: 0) / 10.0
                val col2 = row[2].jsonPrimitive.intOrNull ?: 0
                val done = (row[3].jsonPrimitive.intOrNull ?: 0) == 1
                val mark = marks?.get(setId.toString()) as? JsonObject
                val completedAtMs = (mark?.get("at") as? JsonPrimitive)?.takeUnless { it.isString }
                    ?.longOrNull?.takeIf { done && it > 0L && it in startedMs..endedMs }
                val setType = mark?.get("t")?.jsonPrimitive?.content ?: "normal"
                val setSide = mark?.get("side")?.jsonPrimitive?.content
                if (done) {
                    completed++
                    if (setType != "warmup") working++
                    if (!isTimed && log != "assisted_reps" && log != "reps" && weightKg > 0 && col2 > 0) {
                        val lf = if (load == "per_hand") 2.0 else 1.0
                        val sf = if (sides == "single" && setSide == null) 2.0 else 1.0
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
                    side = setSide,
                    done = done,
                    setType = setType,
                    rpe = mark?.get("rpe")?.jsonPrimitive?.doubleOrNull,
                    startedAtSec = mark?.get("startedAt")?.jsonPrimitive?.longOrNull?.let { if (it > 1e12) it / 1000L else it }
                        ?.takeIf { done && it in startedSec..(completedAtMs?.div(1000L) ?: endedSec) },
                    completedAtMs = completedAtMs,
                    endedAtSec = completedAtMs?.div(1000L) ?: (mark?.get("endedAt") ?: mark?.get("completedAt"))
                        ?.jsonPrimitive?.longOrNull?.let { if (it > 1e12) it / 1000L else it }
                        ?.takeIf { done && it in startedSec..endedSec },
                    restSeconds = mark?.get("rest")?.jsonPrimitive?.intOrNull
                        ?: mark?.get("restSeconds")?.jsonPrimitive?.intOrNull
                        ?: 90,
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

        val sessionNote = notes?.get("_session")?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() }

        return HubFitnessWorkout(
            id = "gangji:$session",
            source = "gangji",
            date = date,
            name = obj["name"]?.jsonPrimitive?.content ?: "力量训练",
            startedAtSec = startedSec,
            endedAtSec = endedSec,
            pausedMinutes = (pausedMs / 60_000L).toInt(),
            totalVolumeKg = (totalVol * 10.0).roundToInt() / 10.0,
            completedSets = completed,
            workingSets = working,
            sessionNote = sessionNote,
            exercises = moves,
        )
    }

    /**
     * Resolves the scheduled LaiYingDe training plan for a given YYYY-MM-DD date from `personal.trainingSettings.schedule`.
     * Uses Zeller's congruence (Sunday = 0 .. Saturday = 6) matching LaiYingDe's fixed week layout.
     */
    fun resolveScheduledPlan(date: String, meta: HubGangjiMeta?): HubTrainingPlan? {
        if (meta == null || meta.plans.isEmpty()) return null
        val byRef = meta.plans.associateBy { it.ref }
        meta.scheduleExceptions[date]?.let { overrideRef ->
            return if (overrideRef == 0L) null else byRef[overrideRef]
        }
        if (meta.scheduleMethod == "fixed" && meta.fixedWeekPlanRefs.size == 7) {
            val dow = dayOfWeekSundayZero(date) ?: return null
            val ref = meta.fixedWeekPlanRefs[dow]
            return if (ref == 0L) null else byRef[ref]
        }
        if (meta.scheduleMethod == "rotate" && meta.rotateOrderPlanRefs.isNotEmpty()) {
            if (meta.schedule?.get("defer")?.jsonPrimitive?.content.orEmpty() > date) return null
            return byRef[meta.rotateOrderPlanRefs.getOrNull(meta.rotationIndex)]
        }
        return null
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
        val up = uploadToSiteNow(merge = true)
        // Also opportunistically refresh LaiYingDe snapshot from the shared Super Unified Site
        runCatching { pullAndImportGangjiFromSite() }
        return up
    }

    // Samples are in whole seconds. Preserve sub-second completion times at both inclusive boundaries.
    private fun setHeartRate(set: HubExerciseSet, samples: List<Pair<Long, Int>>): HubSetHeartRate? {
        if (!set.done) return null
        val end = set.completedAtMs ?: set.endedAtSec?.times(1000L) ?: return null
        val start = set.startedAtSec?.times(1000L)?.takeIf { it in 1..end }
            ?: (end - (set.durationSec?.takeIf { it > 0 } ?: 45) * 1000L)
        val active = samples.filter { it.first * 1000L in start..end }.map { it.second }
        val peak = active.maxOrNull()
        val rest = samples.filter { it.first * 1000L in (end + 45_000L)..(end + 90_000L) }.minOfOrNull { it.second }
        return HubSetHeartRate(
            avgHr = active.takeIf { it.isNotEmpty() }?.let { (it.average() * 10).roundToInt() / 10.0 },
            peakHr = peak,
            postRest60sHr = rest,
            hrRecoveryDropBpm = if (peak != null && rest != null) peak - rest else null,
        )
    }

    suspend fun cachedSportRecords(sessions: List<WorkoutSession>): Map<Long, HubMiWorkoutRecord> {
        if (sessions.isEmpty()) return emptyMap()
        val first = DiagnosticPlatform.epochToLocalDate(sessions.minOf { it.startTime })
        val last = DiagnosticPlatform.epochToLocalDate(sessions.maxOf { it.startTime })
        return localStore.loadDays(first, last).flatMap { it.miWorkouts }
            .filter { !it.heartRateRuns.isNullOrEmpty() }.associateBy { it.startEpochSec }
    }

    suspend fun buildLocalWorkoutHrPreviews(limit: Int = 15): List<HubWorkoutHrPreview> {
        val days = localStore.loadDays()
        val daysByDate = days.associateBy { it.date }
        val records = days.flatMap { it.miWorkouts }
        val fromSport = days.any { it.sportHeartRateChecked } || records.any { it.heartRateRuns != null }
        val allHr = if (fromSport) emptyList() else days.flatMap { d ->
            d.heartRate?.samples.orEmpty().mapNotNull { tuple ->
                if (tuple.size >= 2 && tuple[1] in 25L..240L) tuple[0] to tuple[1].toInt() else null
            }
        }.sortedBy { it.first }.fold(mutableListOf<Pair<Long, Int>>()) { out, sample ->
            // A midnight sample may be present in both exports. Keep the last reading, as on phone and Site.
            if (out.lastOrNull()?.first == sample.first) out[out.lastIndex] = sample else out.add(sample)
            out
        }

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

        // Find each session in the sorted timeline without scanning every stored day for every workout.
        fun lowerBound(second: Long): Int {
            var low = 0
            var high = allHr.size
            while (low < high) {
                val mid = low + (high - low) / 2
                if (allHr[mid].first < second) low = mid + 1 else high = mid
            }
            return low
        }

        return miWorkoutsFallback.map { w ->
            // Padding is retained only for legacy daily exports. A different session's
            // samples cannot supply recovery or fill a gap in a watch record.
            val padded = if (fromSport) records.sportSamples(w) else {
                val first = lowerBound(w.startedAtSec - 60L)
                allHr.subList(first, lowerBound(w.endedAtSec + 121L).coerceAtLeast(first))
            }
            val matched = if (fromSport) padded else padded.filter { it.first in w.startedAtSec..w.endedAtSec }
            val day = daysByDate[w.date]
            val netDurMin = (((w.endedAtSec - w.startedAtSec) / 60L).toInt() - w.pausedMinutes).coerceAtLeast(1)
            val exSummaries = w.exercises.take(5).map { ex ->
                val doneSets = ex.sets.filter { it.done }
                val workingOnly = doneSets.filter { it.setType != "warmup" }.ifEmpty { doneSets }
                val topSet = workingOnly.maxByOrNull { it.weightKg }
                val topDesc = when {
                    topSet == null -> "${ex.sets.size}组"
                    topSet.durationSec != null -> "${topSet.durationSec}秒 · ${doneSets.size}组"
                    topSet.weightKg > 0 -> "${DiagnosticAnalyzer.formatDouble1(topSet.weightKg)}kg×${topSet.reps ?: 0} · ${doneSets.size}组"
                    else -> "${topSet.reps ?: 0}次 · ${doneSets.size}组"
                }
                "${ex.name} · $topDesc"
            }
            HubWorkoutHrPreview(
                workoutId = w.id,
                date = w.date,
                name = w.name,
                source = w.source,
                durationMinutes = netDurMin,
                totalVolumeKg = w.totalVolumeKg,
                workingSets = w.workingSets.takeIf { it > 0 } ?: w.completedSets,
                matchedHrSamples = matched.size,
                timeline = WorkoutHeartTimeline(
                    w.startedAtSec, w.endedAtSec, matched,
                    w.exercises.flatMap { ex -> ex.sets.filter { it.done } },
                    fromSportRecord = fromSport,
                ),
                avgHr = matched.takeIf { it.isNotEmpty() }?.map { it.second }?.average()?.roundToInt(),
                maxHr = matched.maxOfOrNull { it.second },
                sameDaySleepMinutes = day?.sleep?.totalMinutes,
                sameDayRhr = day?.restingHeartRateBpm,
                exerciseSummaries = exSummaries,
                setHeartRates = buildMap {
                    for (exercise in w.exercises) for (set in exercise.sets) {
                        setHeartRate(set, padded)?.let { put(set.setId, it) }
                    }
                },
                sessionNote = w.sessionNote,
            )
        }
    }

    suspend fun exportLocalHubJson(): String {
        val payload = buildUploadPayload(merge = false)
        return json.encodeToString(payload)
    }

    private fun dayOfWeekSundayZero(date: String): Int? {
        val parts = date.split("-")
        if (parts.size != 3) return null
        var y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        val t = intArrayOf(0, 3, 2, 5, 0, 3, 5, 1, 4, 6, 2, 4)
        if (m < 3) y -= 1
        return (y + y / 4 - y / 100 + y / 400 + t[m - 1] + d) % 7
    }
}
