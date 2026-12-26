package com.bettermifitness.sync.hub

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

class SiteRoundTripTest {
    @Test fun consumeSiteExports() = runTest {
        val json = Json { ignoreUnknownKeys = true }
        val fixture = File(System.getenv("HUB_FIXTURE_DIR"), "fixture.json")
        val input = json.parseToJsonElement(fixture.readText()).jsonObject
        val store = HubAggregatorTest.InMemoryHubStore()
        store.upsertDays(json.decodeFromJsonElement<List<HubDayRecord>>(input.getValue("days")))
        for (key in listOf("modernBackup", "legacyBackup")) {
            val sync = HubAggregatorTest.NoOpSiteSync(input.getValue(key).toString())
            val agg = HubAggregator(store, sync)
            agg.pullAndImportGangjiFromSite().getOrThrow()
            val preview = agg.buildLocalWorkoutHrPreviews().single()
            val timeline = assertNotNull(preview.timeline)
            assertEquals(3, timeline.markers.size)
            if ("sport" in input) {
                assertEquals(true, timeline.fromSportRecord)
                assertEquals(listOf(94, 153, 141, 97, 149, 103), timeline.samples.map { it.second })
                assertEquals(153, preview.maxHr)
                assertEquals(HubSetHeartRate(147.0, 153, 97, 56), preview.setHeartRates[1])
                assertEquals(HubSetHeartRate(null, null, null, null), preview.setHeartRates[2])
                assertEquals(149, preview.setHeartRates[3]?.peakHr)
                assertNull(timeline.points.single { it.set.setId == 2 }.bpm)
                assertEquals(4, timeline.gaps.size)
            } else {
                assertEquals(166, preview.maxHr)
                assertEquals(HubSetHeartRate(166.0, 166, 128, 38), preview.setHeartRates[2])
                assertEquals(30, preview.setHeartRates[3]?.hrRecoveryDropBpm)
                assertEquals(1, timeline.gaps.size)
            }
            assertEquals(1, store.stats().bodyMeasurementsCount)
            assertEquals(1, store.stats().plansCount)
            assertNotNull(store.loadGangjiMeta()?.schedule)
        }
    }
}
