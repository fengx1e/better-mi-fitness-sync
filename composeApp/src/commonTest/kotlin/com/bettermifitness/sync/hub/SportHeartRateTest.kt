package com.bettermifitness.sync.hub

import com.bettermifitness.sync.data.api.HeartRateSample
import com.bettermifitness.sync.data.api.WorkoutSession
import com.bettermifitness.sync.data.api.WorkoutTimedSample
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SportHeartRateTest {
    private val t = 1_765_035_600L
    private fun set(id: Int, second: Int, seconds: Int? = null) = HubExerciseSet(
        id, id, 0.0, completedAtMs = (t + second) * 1000L + 500L, durationSec = seconds,
    )

    private fun watch(from: Int, through: Int, vararg samples: Pair<Int, Int>) =
        WorkoutSession(t + from, t + through, "test", avgHeartRateBpm = 118,
            heartRateSeries = listOf(WorkoutTimedSample(t + 50, 199.0)),
            sportHeartRateSeries = samples.map { (second, bpm) -> WorkoutTimedSample(t + second, bpm.toDouble()) })

    @Test fun mergesOnlyActualOverlapAndKeepsDayDataIndependentAcrossRefresh() = runTest {
        val store = HubAggregatorTest.InMemoryHubStore()
        val agg = HubAggregator(store, HubAggregatorTest.NoOpSiteSync())
        val exercise = HubExercise(name = "推举", sets = listOf(set(1, 21), set(2, 50, 5), set(3, 95)))
        val training = HubFitnessWorkout("one", date = "2025-12-06", name = "A", startedAtSec = t, endedAtSec = t+100,
            exercises = listOf(exercise))
        store.upsertWorkouts(listOf(training, training.copy(id = "other", startedAtSec = t+130, endedAtSec = t+160)))
        val files = listOf(
            watch(-10, 0, 0 to 199), watch(20, 45, 5 to 210, 20 to 120, 21 to 131, 23 to 115, 50 to 110),
            watch(67, 125, 70 to 96, 95 to 121, 100 to 119, 108 to 210),
        )
        agg.recordSyncedMiData(heartRate = listOf(HeartRateSample(t+50, 198), HeartRateSample(t+140, 182)), workouts = files)
        val previews = agg.buildLocalWorkoutHrPreviews()
        val match = previews.single { it.workoutId == "one" }
        val timeline = assertNotNull(match.timeline)
        assertTrue(timeline.fromSportRecord)
        assertEquals(listOf(20L,21L,23L,70L,95L,100L), timeline.samples.map { it.first - t })
        assertEquals(listOf(131, null, 121), timeline.points.map { it.bpm })
        assertEquals(131, match.maxHr)
        assertEquals(96, match.setHeartRates[1]?.postRest60sHr)
        assertEquals(null, match.setHeartRates[2]?.peakHr)
        assertEquals(null, previews.single { it.workoutId == "other" }.maxHr)
        assertTrue(timeline.gaps.contains(t + 21 to t + 23))
        assertEquals(2, store.loadDays().sumOf { it.heartRate?.count ?: 0 })
        val cached = agg.cachedSportRecords(files)
        // The adjoining record remains in the cache for its own session.
        assertEquals(3, cached.size)
        assertEquals(3, cached[t+20]?.withCachedHeartRate(files[1])?.sportHeartRateSeries?.size)
        assertEquals(null, cached[t+20]?.withCachedHeartRate(files[1].copy(endTime = t+46)))
        agg.recordSyncedMiData(workouts = listOf(watch(20, 45)))
        assertEquals(6, agg.buildLocalWorkoutHrPreviews().single { it.workoutId == "one" }.matchedHrSamples)
        assertTrue(agg.exportLocalHubJson().contains("\"heartRateRuns\""))
    }

    @Test fun newSnapshotWithNoWatchRecordsMustNotDisplayDailySpotChecks() = runTest {
        val store = HubAggregatorTest.InMemoryHubStore()
        val agg = HubAggregator(store, HubAggregatorTest.NoOpSiteSync())
        store.upsertWorkouts(listOf(HubFitnessWorkout("id", date = "2025-12-06", name = "A",
            startedAtSec = t, endedAtSec = t+100)))
        agg.recordSyncedMiData(heartRate = listOf(HeartRateSample(t+50, 165)), sportRecordsChecked = true)
        assertEquals(0, agg.buildLocalWorkoutHrPreviews().single().matchedHrSamples)
    }

    @Test fun exerciseWindowsKeepSetIdentityEvenAcrossMidnightAlternationAndGaps() {
        val first = HubExercise(name = "推举", sets = listOf(set(1, 60), set(2, 150), set(3, 1800, 80)))
        val other = HubExercise(name = "划船", sets = listOf(set(4, 250), set(5, 270).copy(done = false)))
        val training = WorkoutHeartTimeline(t, t+1830, listOf(t+60 to 103, t+150 to 136, t+250 to 150),
            first.sets + other.sets, fromSportRecord = true)
        val slices = training.slicesFor(first)
        assertEquals(2, slices.size)
        assertEquals(t+15, slices[0].start)
        assertEquals(t+204, slices[0].end)
        assertEquals(listOf(1,2), slices[0].points.map { it.set.setId })
        assertEquals(1, slices[0].closestPointIndex(.8f))
        assertEquals(t+1720, slices[1].start)
        assertEquals(t+1830, slices[1].end)
        assertEquals(null, slices[1].points.single().bpm)
        assertEquals(4, training.slicesFor(other).single().points.single().set.setId)
        assertTrue(training.slicesFor(HubExercise(name = "旧记录", sets = listOf(HubExerciseSet(6, 1, 0.0)))).isEmpty())
    }
}
