package com.bettermifitness.sync.diagnostic

import com.bettermifitness.sync.data.api.WorkoutSession
import com.bettermifitness.sync.data.parse.RawFitnessEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DiagnosticAnalyzerTest {

    @Test
    fun analyzeStepsPipeline_detectsCrossSidAndSameSidOverlapsWithoutAlteringCurrentParser() {
        val hourStart = 1_765_065_600L // aligned hour
        val entries = listOf(
            // Watch S4 minute 1
            RawFitnessEntry(
                key = "steps",
                time = hourStart + 60,
                value = """{"time":${hourStart + 60},"steps":120,"distance":90.0,"timezone":32}""",
                sid = "watch_s4_001",
            ),
            // Phone step counter overlapping exact same minute 1!
            RawFitnessEntry(
                key = "steps",
                time = hourStart + 60,
                value = """{"time":${hourStart + 60},"steps":110,"distance":80.0,"timezone":32}""",
                sid = "phone_002",
            ),
            // Duplicate row from Watch S4 at minute 2
            RawFitnessEntry(
                key = "steps",
                time = hourStart + 120,
                value = """{"time":${hourStart + 120},"steps":80,"distance":60.0,"timezone":32}""",
                sid = "watch_s4_001",
            ),
            RawFitnessEntry(
                key = "steps",
                time = hourStart + 120,
                value = """{"time":${hourStart + 120},"steps":80,"distance":60.0,"timezone":32}""",
                sid = "watch_s4_001",
            ),
        )

        val workout = WorkoutSession(
            startTime = hourStart,
            endTime = hourStart + 1800,
            activityType = "walking",
            totalSteps = 50,
        )

        val bd = DiagnosticAnalyzer.analyzeStepsPipeline(
            rawEntries = entries,
            workouts = listOf(workout),
            nowEpochSec = hourStart + 7200,
        )

        // Current parser blindly sums all 4 rows = 120 + 110 + 80 + 80 = 390
        assertEquals(390, bd.rawSumSteps)
        assertEquals(390, bd.hourlySumBeforeWorkoutAdjust)
        assertEquals(340, bd.hourlySumAfterWorkoutAdjust)
        assertEquals(50, bd.workoutTotalStepsSum)
        assertEquals(390, bd.combinedHourlyPlusWorkoutSteps)

        // Overlap detection
        assertEquals(2, bd.distinctTimestampCount)
        assertEquals(2, bd.overlappingTimestampCount)
        assertEquals(1, bd.crossSidOverlapTimestampCount)
        assertEquals(1, bd.sameSidDuplicateTimestampCount)
        assertEquals(200, bd.previewMaxPerTimestampSum) // max(120,110) + max(80,80)
        assertEquals(2, bd.bySource.size)
        assertTrue(bd.bySource.any { it.sid == "watch_s4_001" && it.totalSteps == 280 })
        assertTrue(bd.bySource.any { it.sid == "phone_002" && it.totalSteps == 110 })
    }
}
