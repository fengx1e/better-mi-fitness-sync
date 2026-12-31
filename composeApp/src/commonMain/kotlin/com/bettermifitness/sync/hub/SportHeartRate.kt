package com.bettermifitness.sync.hub

import com.bettermifitness.sync.data.api.WorkoutSession
import com.bettermifitness.sync.data.api.WorkoutTimedSample

internal fun WorkoutSession.toSportRuns(): List<HubHeartRateRun> {
    if (sportHeartRateSeries.isEmpty()) return emptyList()
    val runs = mutableListOf<HubHeartRateRun>()
    var previous = Long.MIN_VALUE
    var values = mutableListOf<Int>()
    for ((second, value) in sportHeartRateSeries) {
        if (second !in startTime..endTime || second <= previous || value !in 25.0..240.0) continue
        if (second != previous + 1) {
            values = mutableListOf()
            runs.add(HubHeartRateRun(second, values))
        }
        values.add(value.toInt())
        previous = second
    }
    return runs
}

internal fun HubMiWorkoutRecord.matches(session: WorkoutSession) =
    startEpochSec == session.startTime && endEpochSec == session.endTime &&
        sportType == session.activityType && avgHr == session.avgHeartRateBpm && maxHr == session.maxHeartRateBpm

internal inline fun HubMiWorkoutRecord.forEachReading(from: Long, to: Long, visit: (Long, Int) -> Unit) {
    val start = maxOf(from, startEpochSec)
    val end = minOf(to, endEpochSec)
    if (start > end) return
    for (run in heartRateRuns.orEmpty()) {
        val offset = run.startEpochSec
        if (offset <= 0 || offset > end || offset < startEpochSec) continue
        val first = maxOf(0L, start - offset)
        val last = minOf(run.bpm.lastIndex.toLong(), end - offset)
        if (first > last) continue
        for (i in first.toInt()..last.toInt()) {
            val bpm = run.bpm[i]
            if (bpm in 25..240) visit(offset + i, bpm)
        }
    }
}

internal fun HubMiWorkoutRecord.withCachedHeartRate(session: WorkoutSession): WorkoutSession? {
    if (heartRateRuns.isNullOrEmpty() || !matches(session)) return null
    val series = buildList {
        forEachReading(startEpochSec, endEpochSec) { second, bpm -> add(WorkoutTimedSample(second, bpm.toDouble())) }
    }
    return if (series.isEmpty()) null else session.copy(sportHeartRateSeries = series)
}

/** Take only overlapping time. A pause, a split between files or a failed fetch stays empty. */
internal fun List<HubMiWorkoutRecord>.sportSamples(workout: HubFitnessWorkout): List<Pair<Long, Int>> {
    val a = workout.startedAtSec
    val b = workout.endedAtSec
    if (b <= a) return emptyList()
    val readings = mutableMapOf<Long, Int>()
    for (record in this) {
        if (record.endEpochSec <= a || record.startEpochSec >= b) continue
        if (workout.source == "mi_fitness" && record.id != workout.id) continue
        record.forEachReading(a, b) { second, bpm -> readings[second] = bpm }
    }
    return readings.toList().sortedBy { it.first }
}
