package com.bettermifitness.sync.diagnostic

import com.bettermifitness.sync.data.api.SleepSession
import com.bettermifitness.sync.data.api.SleepStage
import com.bettermifitness.sync.data.api.WorkoutSession
import com.bettermifitness.sync.data.parse.MiFitnessParsers
import com.bettermifitness.sync.data.parse.RawFitnessEntry
import com.bettermifitness.sync.health.HealthDataNormalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DiagnosticAnalyzerTest {

    @Test
    fun analyzeStepsPipeline_deduplicatesMultiSidBy30MinWindowAndPreservesMinutes() {
        val hourStart = 1_765_065_600L // aligned hour & 30-min boundary
        val entries = listOf(
            // Watch S4 minute 1 (120 steps) + minute 2 (80 steps) = 200 steps in 30m window
            RawFitnessEntry(
                key = "steps",
                time = hourStart + 60,
                value = """{"time":${hourStart + 60},"steps":120,"distance":90.0,"timezone":32}""",
                sid = "886438714",
            ),
            // Phone step counter overlapping minute 1 (110 steps) -> Watch wins 30m window (200 > 110)
            RawFitnessEntry(
                key = "steps",
                time = hourStart + 60,
                value = """{"time":${hourStart + 60},"steps":110,"distance":80.0,"timezone":32}""",
                sid = "hlth.gen_119629705904393",
            ),
            // Exact duplicate row from Watch S4 at minute 2 (deduped before window sum)
            RawFitnessEntry(
                key = "steps",
                time = hourStart + 120,
                value = """{"time":${hourStart + 120},"steps":80,"distance":60.0,"timezone":32}""",
                sid = "886438714",
            ),
            RawFitnessEntry(
                key = "steps",
                time = hourStart + 120,
                value = """{"time":${hourStart + 120},"steps":80,"distance":60.0,"timezone":32}""",
                sid = "886438714",
            ),
        )

        // Minute parser emits 2 deduplicated minute records totaling 200 (not 390!)
        val minuteRecords = MiFitnessParsers.parseMinuteSteps(entries)
        assertEquals(2, minuteRecords.size)
        assertEquals(200, minuteRecords.sumOf { it.steps })
        assertTrue(minuteRecords.all { it.durationSec == 60L })

        // Distance also deduplicated to Watch's 90 + 60 = 150m (not 290m!)
        val dist = MiFitnessParsers.parseHourlyDistanceFromSteps(entries)
        assertEquals(1, dist.size)
        assertEquals(150.0, dist[0].meters, 0.01)

        // Diagnostic breakdown shows BOTH raw (390) and deduplicated (200)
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

        assertEquals(390, bd.rawSumSteps)
        assertEquals(200, bd.hourlySumBeforeWorkoutAdjust)
        assertEquals(2, bd.distinctTimestampCount)
        assertEquals(2, bd.overlappingTimestampCount)
        assertEquals(1, bd.crossSidOverlapTimestampCount)
        assertEquals(1, bd.sameSidDuplicateTimestampCount)
        assertEquals(2, bd.bySource.size)
        assertTrue(bd.bySource.any { it.sid == "886438714" && it.totalSteps == 280 })
        assertTrue(bd.bySource.any { it.sid == "hlth.gen_119629705904393" && it.totalSteps == 110 })
    }

    @Test
    fun parseMinuteSteps_switchesWinnerPer30MinWindowWhenOnlyOneDeviceActive() {
        val base = 1_765_065_600L // aligned 30-min boundary
        val entries = listOf(
            // Window 1 (00:00..00:29): Watch worn (300), phone idle (50) -> Watch wins (300)
            RawFitnessEntry(key = "steps", time = base + 60, value = """{"time":${base + 60},"steps":300}""", sid = "886438714"),
            RawFitnessEntry(key = "steps", time = base + 60, value = """{"time":${base + 60},"steps":50}""", sid = "hlth.gen_phone"),
            // Window 2 (00:30..00:59): Watch charging (0), phone carried (400) -> Phone wins (400)
            RawFitnessEntry(key = "steps", time = base + 1860, value = """{"time":${base + 1860},"steps":400}""", sid = "hlth.gen_phone"),
        )
        val out = MiFitnessParsers.parseMinuteSteps(entries)
        assertEquals(2, out.size)
        assertEquals(700, out.sumOf { it.steps })
    }

    @Test
    fun parseHourlyActiveCalories_deduplicatesMultiSidBy30MinWindow() {
        val base = 1_765_065_600L
        val entries = listOf(
            RawFitnessEntry(key = "calories", time = base + 60, value = """{"time":${base + 60},"calories":2.0}""", sid = "886438714"),
            RawFitnessEntry(key = "calories", time = base + 60, value = """{"time":${base + 60},"calories":2.84}""", sid = "hlth.gen_phone"),
        )
        val out = MiFitnessParsers.parseHourlyActiveCalories(entries)
        assertEquals(1, out.size)
        // Wearable preferred over phone-generated calorie estimate when present in the same window
        assertEquals(2.0, out[0].kilocalories, 0.01)
    }

    @Test
    fun normalizeSleep_deduplicatesOverlappingPhoneSleepKeepingWatchStagedSession() {
        // Real 2026-12-05 scenario: Watch S4 (01:46..09:10, rich stages) vs Phone (02:14..09:29, 1 UNKNOWN stage)
        val watchStart = 1_796_406_360L
        val watchEnd = 1_796_433_000L
        val phoneStart = 1_796_408_083L
        val phoneEnd = 1_796_434_158L
        val napStart = 1_796_450_000L
        val napEnd = 1_796_451_800L

        val watchSession = SleepSession(
            startTime = watchStart,
            endTime = watchEnd,
            stages = listOf(
                SleepStage(watchStart, watchStart + 7_200, 2), // deep
                SleepStage(watchStart + 7_200, watchStart + 20_000, 3), // light
                SleepStage(watchStart + 20_000, watchEnd, 4), // REM
            ),
            sourceSid = "886438714",
        )
        val phoneSession = SleepSession(
            startTime = phoneStart,
            endTime = phoneEnd,
            stages = listOf(
                SleepStage(phoneStart, phoneEnd, 0), // UNKNOWN stage
            ),
            sourceSid = "hlth.gen_119629705904393",
        )
        val afternoonNap = SleepSession(
            startTime = napStart,
            endTime = napEnd,
            stages = listOf(SleepStage(napStart, napEnd, 3)),
            sourceSid = "886438714",
        )

        val out = HealthDataNormalizer.normalizeSleep(
            listOf(phoneSession, watchSession, afternoonNap),
            nowEpochSeconds = napEnd + 3600L,
        )
        // Overlapping phone duplicate dropped; Watch night session + afternoon nap kept!
        assertEquals(2, out.size)
        assertEquals(watchStart, out[0].startTime)
        assertEquals("886438714", out[0].sourceSid)
        assertEquals(napStart, out[1].startTime)
    }
}
