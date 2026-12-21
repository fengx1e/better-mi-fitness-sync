package com.bettermifitness.sync.hub

import com.bettermifitness.sync.data.api.HeartRateSample
import com.bettermifitness.sync.data.api.SleepSession
import com.bettermifitness.sync.data.api.SleepStage
import com.bettermifitness.sync.data.api.StepsRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class HubAggregatorTest {
    private class InMemoryHubStore : HubLocalStore {
        private val days = linkedMapOf<String, HubDayRecord>()
        private val workouts = linkedMapOf<String, HubFitnessWorkout>()
        override suspend fun upsertDays(days: List<HubDayRecord>) { days.forEach { this.days[it.date] = it } }
        override suspend fun loadDays(fromDate: String?, toDate: String?): List<HubDayRecord> =
            days.values.sortedBy { it.date }
        override suspend fun upsertWorkouts(workouts: List<HubFitnessWorkout>) { workouts.forEach { this.workouts[it.id] = it } }
        override suspend fun loadWorkouts(limit: Int): List<HubFitnessWorkout> =
            workouts.values.sortedByDescending { it.startedAtSec }.take(limit)
        override suspend fun stats(): HubLocalStats = HubLocalStats(days.size, days.keys.minOrNull(), days.keys.maxOrNull(), 0, workouts.size)
        override suspend fun clearAll() { days.clear(); workouts.clear() }
    }

    private class NoOpSiteSync : SiteSyncBridge {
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
    }

    @Test
    fun recordsMiHealthImportsGangjiAndFusesWorkoutHr() = runTest {
        val store = InMemoryHubStore()
        val sync = NoOpSiteSync()
        val agg = HubAggregator(store, sync)

        // 2026-12-07 19:30:00 +08:00 = 1796643000
        val t1930 = 1796643000L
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
            restingHeartRate = listOf(HeartRateSample(timestamp = t1930 - 36_000L, bpm = 68)),
        )
        assertEquals(1, daysCount)

        val gangjiJson = """
            {
              "format": "gangji-backup",
              "version": 2,
              "exportedAt": ${(t1930 + 3600) * 1000L},
              "app": {"code": 22},
              "templates": [],
              "personal": {},
              "history": [
                {
                  "session": "gj-test-1",
                  "name": "卧推日",
                  "startedAt": ${(t1930 - 60) * 1000L},
                  "endedAt": ${(t1930 + 600) * 1000L},
                  "moves": [
                    {
                      "key": "ex_0025",
                      "name": "杠铃卧推",
                      "sets": [[1, 800, 10, 1], [2, 800, 8, 1]]
                    }
                  ],
                  "marks": {"1": {"rpe": 8.0}}
                }
              ]
            }
        """.trimIndent()
        val imported = agg.importGangjiBackupJson(gangjiJson)
        assertEquals(1, imported)

        val previews = agg.buildLocalWorkoutHrPreviews()
        assertEquals(1, previews.size)
        assertEquals("卧推日", previews[0].name)
        assertEquals(1440.0, previews[0].totalVolumeKg)
        assertEquals(3, previews[0].matchedHrSamples)
        assertEquals(165, previews[0].maxHr)

        val uploadRes = agg.uploadToSiteNow(merge = true)
        assertTrue(uploadRes.success)
        assertTrue(sync.lastPayload?.contains("\"format\":\"mi-health-hub\"") == true)
        assertTrue(sync.lastPayload?.contains("10670") == true)
    }
}
