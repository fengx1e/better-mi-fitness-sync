package com.bettermifitness.sync.hub

import com.bettermifitness.sync.data.api.HeartRateSample
import com.bettermifitness.sync.data.api.SleepSession
import com.bettermifitness.sync.data.api.SleepStage
import com.bettermifitness.sync.data.api.StepsRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class HubAggregatorTest {
    internal class InMemoryHubStore : HubLocalStore {
        private val days = linkedMapOf<String, HubDayRecord>()
        private val workouts = linkedMapOf<String, HubFitnessWorkout>()
        private var meta: HubGangjiMeta? = null
        override suspend fun upsertDays(days: List<HubDayRecord>) { days.forEach { this.days[it.date] = it } }
        override suspend fun loadDays(fromDate: String?, toDate: String?): List<HubDayRecord> =
            days.values.sortedBy { it.date }
        override suspend fun upsertWorkouts(workouts: List<HubFitnessWorkout>) { workouts.forEach { this.workouts[it.id] = it } }
        override suspend fun loadWorkouts(limit: Int): List<HubFitnessWorkout> =
            workouts.values.sortedByDescending { it.startedAtSec }.take(limit)
        override suspend fun saveGangjiMeta(meta: HubGangjiMeta) { this.meta = meta }
        override suspend fun loadGangjiMeta(): HubGangjiMeta? = meta
        override suspend fun stats(): HubLocalStats = HubLocalStats(
            healthDaysCount = days.size,
            earliestDate = days.keys.minOrNull(),
            latestDate = days.keys.maxOrNull(),
            totalHrSamples = 0,
            fitnessWorkoutsCount = workouts.size,
            bodyMeasurementsCount = meta?.bodyMeasurements?.size ?: 0,
            plansCount = meta?.plans?.size ?: 0,
            activeGymName = meta?.activeGymName,
        )
        override suspend fun clearAll() { days.clear(); workouts.clear(); meta = null }
    }

    internal class NoOpSiteSync(private val mockGangjiBackup: String? = null) : SiteSyncBridge {
        var lastPayload: String? = null
        override suspend fun loadStatus() = HubSiteConfigStatus(enabled = true, siteUrl = "https://x.test", hasGatewayToken = true, hasUploadKey = true)
        override suspend fun saveConfig(siteUrl: String, gatewayToken: String, uploadKey: String, enabled: Boolean, autoUploadAfterSync: Boolean) =
            Result.success(loadStatus())
        override suspend fun clearConfig() = Unit
        override suspend fun testConnection() = SiteSyncResult(true, 200)
        override suspend fun uploadHealthSnapshot(payloadJson: String, exportedAtMs: Long, daysCount: Int): SiteSyncResult {
            lastPayload = payloadJson
            return SiteSyncResult(true, 200, daysUploaded = daysCount)
        }
        override suspend fun uploadGangjiBackup(rawJson: String, exportedAtMs: Long) = SiteSyncResult(true, 200)
        override suspend fun pullGangjiBackup(): GangjiPullResult =
            if (mockGangjiBackup != null) {
                GangjiPullResult(true, 200, hasData = true, backupJson = mockGangjiBackup)
            } else {
                GangjiPullResult(true, 200, hasData = false)
            }
    }

    @Test
    fun invalidBackupGivesAnActionableMessageWithTheCurrentName() = runTest {
        val agg = HubAggregator(InMemoryHubStore(), NoOpSiteSync())
        val error = assertFailsWith<IllegalArgumentException> { agg.importGangjiBackupJson("""{"format":"unknown"}""") }
        assertTrue(error.message.orEmpty().contains("「来硬的」"))
        assertTrue(error.message.orEmpty().contains("JSON"))
    }

    @Test
    fun tenMinuteSamplesDoNotFillMissingSetOrRecoveryWindows() = runTest {
        val store = InMemoryHubStore()
        val t = 1765107600L
        store.upsertDays(listOf(HubDayRecord("2025-12-07", heartRate = HubHeartRateRecord(
            samples = listOf(listOf(t, 90L), listOf(t + 600, 130L), listOf(t + 1200, 100L)),
        ))))
        store.upsertWorkouts(listOf(HubFitnessWorkout(
            id = "sparse", name = "力量", date = "2025-12-07", startedAtSec = t, endedAtSec = t + 1200,
            exercises = listOf(HubExercise(name = "卧推", sets = listOf(
                HubExerciseSet(setId = 1, setNumber = 1, weightKg = 70.0),
                HubExerciseSet(setId = 2, setNumber = 2, weightKg = 70.0, completedAtMs = (t + 300) * 1000),
                HubExerciseSet(setId = 3, setNumber = 3, weightKg = 70.0, completedAtMs = (t + 600) * 1000),
            ))),
        )))
        val preview = HubAggregator(store, NoOpSiteSync()).buildLocalWorkoutHrPreviews().single()
        val timeline = assertNotNull(preview.timeline)
        assertEquals(600.0, timeline.intervalSec)
        assertEquals(2, timeline.gaps.size)
        assertEquals(listOf(null, 130.0), timeline.markers.map { it.second })
        assertTrue(1 !in preview.setHeartRates)
        assertEquals(HubSetHeartRate(null, null, null, null), preview.setHeartRates[2])
        assertEquals(HubSetHeartRate(130.0, 130, null, null), preview.setHeartRates[3])
    }

    @Test
    fun timelineRetainsActualTimesAndBreaksAtMissingReadings() = runTest {
        val store = InMemoryHubStore()
        val agg = HubAggregator(store, NoOpSiteSync())
        val t = 1765107600L
        val readings = listOf(-1 to 195, 0 to 130, 5 to 198, 5 to 141, 10 to 133, 90 to 151, 95 to 124, 150 to 182)
        store.upsertDays(listOf(HubDayRecord("2025-12-07", heartRate = HubHeartRateRecord(
            samples = readings.map { (dt, bpm) -> listOf(t + dt, bpm.toLong()) },
        ))))
        store.upsertWorkouts(listOf(HubFitnessWorkout(
            id = "test", name = "力量", date = "2025-12-07", startedAtSec = t, endedAtSec = t + 100,
            exercises = listOf(HubExercise(name = "卧推", sets = listOf(
                HubExerciseSet(setId = 1, setNumber = 1, weightKg = 70.0, endedAtSec = t + 95),
                HubExerciseSet(setId = 2, setNumber = 2, weightKg = 70.0, endedAtSec = t + 60),
            ))),
        )))
        val preview = agg.buildLocalWorkoutHrPreviews().single()
        val timeline = assertNotNull(preview.timeline)
        assertEquals(5, preview.matchedHrSamples)
        assertEquals(151, preview.maxHr)
        assertEquals(5.0, timeline.intervalSec)
        assertEquals(listOf(124.0, null), timeline.markers.map { it.second })
        assertEquals(listOf((t + 10) to (t + 90)), timeline.gaps)
        assertEquals(182, preview.setHeartRates[1]?.postRest60sHr)
    }

    @Test
    fun localBackupPreservesCycleRotationAndMatchesOnlyCompletedSets() = runTest {
        val store = InMemoryHubStore()
        val agg = HubAggregator(store, NoOpSiteSync())
        val t = 1765107600L
        val raw = """
            {
              "format":"gangji-backup","version":2,
              "templates":[{"ref":7,"name":"A","moves":[{"name":"卧推","sets":[[0,800,8,0]]}],"cycle":{"weeks":[{"load":90}]}},
                           {"ref":8,"name":"B","moves":[]}],
              "personal":{"trainingSettings":{"schedule":{"method":"rotate","order":[7,8],"since":1}}},
              "history":[{"session":"a","templateId":7,"startedAt":${(t-300)*1000},"endedAt":${(t+300)*1000},
                "moves":[{"name":"卧推","sets":[[1,800,8,1],[2,800,8,0],[3,800,8,1]]}],
                "kept":[{"name":"平板支撑","log":"time","sets":[[4,0,90,1]]}],
                "marks":{"1":{"at":${t*1000+500}},"2":{"at":${t*1000}},"4":{"at":${(t+200)*1000}}}}]
            }
        """.trimIndent()
        agg.importGangjiBackupJson(raw)
        agg.importGangjiBackupJson(raw.replace("gangji-backup", "laiyingde-backup"))
        assertEquals(1, store.loadWorkouts(10).size)
        val meta = assertNotNull(store.loadGangjiMeta())
        assertEquals("B", agg.resolveScheduledPlan("2025-12-07", meta)?.name)
        assertNotNull(meta.plans.first().cycle)
        assertNotNull(meta.plans.first().moves)
        val samples = listOf(-45 to 185, -44 to 120, 0 to 152, 1 to 190, 45 to 94, 46 to 115, 90 to 112,
            91 to 90, 110 to 150, 200 to 132).map { (offset, bpm) -> listOf(t + offset, bpm.toLong()) }
        store.upsertDays(listOf(HubDayRecord("2025-12-07", heartRate = HubHeartRateRecord(samples = samples))))
        val preview = agg.buildLocalWorkoutHrPreviews().single()
        assertEquals(190, preview.maxHr)
        assertEquals(setOf(1, 4), preview.setHeartRates.keys)
        assertEquals(HubSetHeartRate(136.0, 152, 112, 40), preview.setHeartRates[1])
        assertEquals(HubSetHeartRate(141.0, 150, null, null), preview.setHeartRates[4])
    }

    @Test
    fun recordsMiHealthPullsGangjiV2AndFusesWorkoutHrBodyAndSchedule() = runTest {
        // 2026-12-07 (Monday) 19:30:00 +08:00 = 1796643000
        val t1930 = 1796643000L
        val gangjiJson = """
            {
              "format": "gangji-backup",
              "version": 2,
              "exportedAt": ${(t1930 + 3600) * 1000L},
              "app": {"code": 55, "exerciseIds": 2, "planRevision": 2},
              "templates": [
                {
                  "ref": 7,
                  "name": "胸部推日",
                  "restSeconds": 90,
                  "moves": [{"key": "lyd_0060", "name": "杠铃卧推", "sets": [[0, 800, 10, 0]]}]
                }
              ],
              "personal": {
                "measurements": [
                  {"day": "2026-12-07", "height": 178.0, "weight": 74.2, "bodyFat": 15.8, "skeletalMuscle": 34.6, "waist": 81.5}
                ],
                "trainingSettings": {
                  "revision": 1,
                  "gyms": {"active": "home", "items": [{"id": "home", "name": "铁馆主场"}]},
                  "schedule": {"method": "fixed", "since": 1796000000000, "week": [0, 7, 0, 7, 0, 7, 0]}
                }
              },
              "history": [
                {
                  "session": "gj-v2-test-1",
                  "name": "卧推日",
                  "startedAt": ${(t1930 - 60) * 1000L},
                  "endedAt": ${(t1930 + 3540) * 1000L},
                  "pausedMs": 300000,
                  "moves": [
                    {
                      "key": "lyd_0060",
                      "name": "杠铃卧推",
                      "log": "weight_reps",
                      "load": "total",
                      "sides": "both",
                      "sets": [[1, 400, 10, 1], [2, 800, 10, 1], [3, 800, 8, 1]]
                    }
                  ],
                  "kept": [
                    {
                      "key": "lyd_0300",
                      "name": "哑铃弯举",
                      "load": "per_hand",
                      "sets": [[4, 120, 10, 1]]
                    }
                  ],
                  "marks": {
                    "1": {"t": "warmup", "at": ${(t1930 + 120) * 1000L}},
                    "2": {"rpe": 8.0, "at": ${(t1930 + 300) * 1000L}},
                    "3": {"rpe": 9.0, "at": ${(t1930 + 480) * 1000L}}
                  },
                  "notes": {"_session": "推举发力很顺"}
                }
              ]
            }
        """.trimIndent()

        val store = InMemoryHubStore()
        val sync = NoOpSiteSync(mockGangjiBackup = gangjiJson)
        val agg = HubAggregator(store, sync)

        val daysCount = agg.recordSyncedMiData(
            steps = listOf(StepsRecord(date = t1930.toString(), steps = 10670, durationSec = 60L)),
            sleep = listOf(
                SleepSession(
                    startTime = t1930 - 66_000L,
                    endTime = t1930 - 40_320L,
                    stages = listOf(SleepStage(t1930 - 66_000L, t1930 - 40_320L, 3)),
                ),
            ),
            heartRate = listOf(
                HeartRateSample(timestamp = t1930, bpm = 142),
                HeartRateSample(timestamp = t1930 + 180L, bpm = 153),
                HeartRateSample(timestamp = t1930 + 300L, bpm = 165),
                HeartRateSample(timestamp = t1930 + 360L, bpm = 128),
            ),
            restingHeartRate = listOf(HeartRateSample(timestamp = t1930 - 36_000L, bpm = 54)),
            weight = listOf(com.bettermifitness.sync.data.api.WeightMeasurement(timestamp = t1930 - 36_000L, weightKg = 74.4)),
        )
        assertEquals(1, daysCount)

        val pulled = agg.pullAndImportGangjiFromSite().getOrThrow()
        assertEquals(1, pulled.workoutsImported)
        assertEquals(1, pulled.bodyMeasurementsImported)
        assertEquals(1, pulled.plansImported)

        // Verify per-set marks[id].at (ms) -> HubExerciseSet.endedAtSec (epoch sec)
        val storedWorkout = store.loadWorkouts().first()
        val benchSets = storedWorkout.exercises.first().sets
        assertEquals(t1930 + 120L, benchSets[0].endedAtSec)
        assertEquals(t1930 + 300L, benchSets[1].endedAtSec)
        assertEquals(t1930 + 480L, benchSets[2].endedAtSec)

        val meta = store.loadGangjiMeta()
        assertNotNull(meta)
        assertEquals("铁馆主场", meta.activeGymName)
        assertEquals(15.8, meta.bodyMeasurements.first().bodyFatPct)

        // 2026-12-07 is Monday (index 1 in Sun..Sat week array -> ref 7 "胸部推日")
        val scheduled = agg.resolveScheduledPlan("2026-12-07", meta)
        assertEquals("胸部推日", scheduled?.name)

        val previews = agg.buildLocalWorkoutHrPreviews()
        assertEquals(1, previews.size)
        assertEquals("卧推日", previews[0].name)
        // Warmup 40*10=400 + Working 80*10=800 + 80*8=640 + Kept 12*10*2(per_hand)=240 => 2080.0 kg
        assertEquals(2080.0, previews[0].totalVolumeKg)
        assertEquals(3, previews[0].workingSets) // excludes warmup set 1
        assertEquals(55, previews[0].durationMinutes) // 60m - 5m pausedMs
        assertEquals(165, previews[0].maxHr)
        assertEquals("推举发力很顺", previews[0].sessionNote)

        // Verify serialized upload payload wire contract matches LaiYingDe HealthHub.java
        val uploadRes = agg.uploadToSiteNow(merge = true)
        assertTrue(uploadRes.success)
        val payload = sync.lastPayload
        assertNotNull(payload)
        assertTrue(payload.contains("\"format\":\"mi-health-hub\""))
        assertTrue(payload.contains("\"restingHeartRateBpm\":54"))
        assertTrue(payload.contains("\"totalMinutes\":428"))
        assertTrue(payload.contains("\"weightKg\":74.4"))
        assertTrue(payload.contains("\"samples\":[[$t1930,142]"))
        assertTrue(payload.contains("\"endedAtSec\":${t1930 + 300L}"))
    }
}
