package com.bettermifitness.sync.hub

import com.bettermifitness.sync.data.api.HeartRateSample
import com.bettermifitness.sync.data.api.SleepSession
import com.bettermifitness.sync.data.api.SleepStage
import com.bettermifitness.sync.data.api.StepsRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class HubAggregatorTest {
    private class InMemoryHubStore : HubLocalStore {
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

    private class NoOpSiteSync(private val mockGangjiBackup: String? = null) : SiteSyncBridge {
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
                  "marks": {"1": {"t": "warmup"}, "2": {"rpe": 8.0}},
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
                HeartRateSample(timestamp = t1930 + 360L, bpm = 165),
            ),
            restingHeartRate = listOf(HeartRateSample(timestamp = t1930 - 36_000L, bpm = 54)),
        )
        assertEquals(1, daysCount)

        val pulled = agg.pullAndImportGangjiFromSite().getOrThrow()
        assertEquals(1, pulled.workoutsImported)
        assertEquals(1, pulled.bodyMeasurementsImported)
        assertEquals(1, pulled.plansImported)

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

        val uploadRes = agg.uploadToSiteNow(merge = true)
        assertTrue(uploadRes.success)
        assertTrue(sync.lastPayload?.contains("\"format\":\"mi-health-hub\"") == true)
    }
}
