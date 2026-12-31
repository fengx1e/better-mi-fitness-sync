package com.bettermifitness.sync.ui.dashboard

import com.bettermifitness.sync.hub.HubBodyMeasurement
import com.bettermifitness.sync.hub.HubDayRecord
import com.bettermifitness.sync.hub.HubHeartRateRecord
import com.bettermifitness.sync.hub.HubSiteConfigStatus
import com.bettermifitness.sync.hub.HubSleepRecord
import com.bettermifitness.sync.hub.configured
import com.bettermifitness.sync.ui.hub.SiteHubUiState
import com.bettermifitness.sync.ui.hub.hasEdits
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DashboardDateTest {
    private val date = "2025-01-02"
    private val selected = HubDayRecord(
        date, steps = 5000, restingHeartRateBpm = 54,
        sleep = HubSleepRecord(1000, 28000, 450, 100, 250, 100, 0),
    )
    private val baseline = HubDayRecord("2024-12-27", steps = 1000, restingHeartRateBpm = 56)
    private val body = HubBodyMeasurement("2025-01-01", weightKg = 72.0)
    private val initial = HealthDashboardUiState(selectedDate = date)

    @Test fun dateChangesUseCalendarWindowsEndingOnSelection() {
        val days = listOf(
            selected.copy(date = "2025-01-03", steps = 30000, restingHeartRateBpm = 80),
            selected, baseline, selected.copy(date = "2024-12-26", steps = 20000, restingHeartRateBpm = 70),
        )
        val state = initial.withDateRecords(date, days, listOf(body.copy(date = "2025-01-04"), body))
        assertEquals(3000, state.avgSteps7d)
        assertEquals(55, state.avgRhr7d)
        assertEquals(450, state.avgSleepMin7d)
        assertEquals(listOf(baseline, selected), state.recentDays.daysThrough(date, 7))
        assertEquals(listOf(body), state.allBodyMeasurements)
        assertEquals(body, state.latestBodyMeasurement)
        val previous = state.withDateRecords("2024-12-27", days, listOf(body))
        assertEquals(10500, previous.avgSteps7d)
        assertNull(previous.latestBodyMeasurement)
        assertNull(previous.readiness)
    }

    @Test fun noScoreFromMissingSleepOrSingleHeartReading() {
        assertNull(initial.withDateRecords(date, listOf(selected), emptyList()).readiness)
        assertNull(initial.withDateRecords(date, listOf(baseline, selected.copy(sleep = null)), emptyList()).readiness)
        val empty = initial.withDateRecords("2025-04-01", listOf(baseline, selected), emptyList())
        assertNull(empty.avgSteps7d)
        assertNull(empty.dayRecord)
        assertTrue(empty.recentDays.isEmpty())
    }

    @Test fun missingFactorsDoNotInventPreviousStepsOrRecovery() {
        val result = assertNotNull(initial.withDateRecords(date, listOf(baseline, selected), emptyList()).readiness)
        assertEquals(2, result.factors.size)
        assertEquals(-1, result.rhrDeltaBpm)
        assertNull(result.recoveryScore)
        assertNull(result.activityScore)
        val days = listOf(baseline.copy(date = "2025-01-01"), selected.copy(hrvAvgMs = 60.0))
        val full = assertNotNull(initial.withDateRecords(date, days, emptyList()).readiness)
        assertEquals(4, full.factors.size)
        assertEquals(74, full.activityScore)
        assertTrue(full.factors.last().detail.contains("1000"))
    }

    @Test fun dailyChartKeepsGapsAndCountsSamplesInsteadOfMinutes() {
        val points = listOf(89, 90, 119, 120, 149, 150, 179, 180).mapIndexed { i, bpm ->
            listOf(1000L + 60L * i + (if (i > 3) 300L else 0L), bpm.toLong())
        }
        val input = points.reversed() + listOf(points[2], listOf(2400L, 0L), emptyList())
        val trace = assertNotNull(HubHeartRateRecord(samples = input).dailyTimeline())
        assertEquals(8, trace.samples.size)
        assertEquals(listOf(1180L to 1540L), trace.gaps)
        assertEquals(listOf(1, 2, 2, 2, 1), dailyZoneCounts(trace.samples))
        assertNull(HubHeartRateRecord().dailyTimeline())
    }

    @Test fun statusRequiresBothSavedCredentialsAndReflectsEdits() {
        val cfg = HubSiteConfigStatus(true, "https://example.org", hasGatewayToken = true, hasUploadKey = true)
        assertTrue(cfg.configured)
        assertFalse(cfg.copy(hasGatewayToken = false).configured)
        assertFalse(cfg.copy(hasUploadKey = false).configured)
        assertFalse(cfg.copy(siteUrl = "").configured)
        assertFalse(cfg.copy(enabled = false).configured)
        val stored = SiteHubUiState(configStatus = cfg, siteUrlInput = cfg.siteUrl, enabledInput = true)
        assertFalse(stored.hasEdits)
        assertTrue(stored.copy(enabledInput = false).hasEdits)
        assertTrue(stored.copy(uploadKeyInput = "updated").hasEdits)
    }
}
