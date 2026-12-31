package com.bettermifitness.sync.ui.dashboard

import com.bettermifitness.sync.hub.HubHeartRateRecord
import com.bettermifitness.sync.hub.WorkoutHeartTimeline

/** These are observations, not elapsed minutes. A missing sample must not extend its neighbor. */
internal fun HubHeartRateRecord?.dailyTimeline(): WorkoutHeartTimeline? {
    val points = this?.samples.orEmpty().mapNotNull { tuple ->
        val time = tuple.getOrNull(0)?.takeIf { it > 0L } ?: return@mapNotNull null
        val bpm = tuple.getOrNull(1)?.takeIf { it in 1L..300L } ?: return@mapNotNull null
        time to bpm.toInt()
    }.sortedBy { it.first }.distinctBy { it.first }
    if (points.isEmpty()) return null
    return WorkoutHeartTimeline(points.first().first, points.last().first, points)
}

internal fun dailyZoneCounts(samples: List<Pair<Long, Int>>): List<Int> {
    val counts = IntArray(5)
    for ((_, bpm) in samples) {
        val zone = when {
            bpm < 90 -> 0
            bpm < 120 -> 1
            bpm < 150 -> 2
            bpm < 180 -> 3
            else -> 4
        }
        counts[zone]++
    }
    return counts.toList()
}
