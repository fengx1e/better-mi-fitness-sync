package com.bettermifitness.sync.diagnostic

import kotlinx.serialization.Serializable

/** Mode of a sync or diagnostic run. */
@Serializable
enum class DiagnosticSyncMode {
    DRY_RUN,
    LIVE,
}

/** Raw row fetched from Mi Cloud with top-level device/source metadata preserved. */
@Serializable
data class RawCloudRow(
    val key: String? = null,
    val sid: String? = null,
    val entryTime: Long = 0L,
    val entryTimeLocal: String = "",
    val innerTime: Long? = null,
    val innerTimeLocal: String? = null,
    val zoneOffset: Int? = null,
    val updateTime: Long? = null,
    val valueJson: String = "",
    val rawEnvelopeJson: String? = null,
    val parsedSteps: Int? = null,
    val parsedDistanceM: Double? = null,
    val parsedCaloriesKcal: Double? = null,
    val parsedTzIn15Min: Int? = null,
    val parsedMode: Int? = null,
)

/** Per-Mi-device (`sid`) aggregate statistics for a raw stream. */
@Serializable
data class MiSourceStat(
    val sid: String,
    val rowCount: Int,
    val totalSteps: Int = 0,
    val totalDistanceM: Double = 0.0,
    val totalCaloriesKcal: Double = 0.0,
    val distinctTimestamps: Int = 0,
    val minTimestamp: Long? = null,
    val maxTimestamp: Long? = null,
    val minTimeLocal: String? = null,
    val maxTimeLocal: String? = null,
)

/** Minute-level conflict where multiple rows share the same timestamp (same or different `sid`). */
@Serializable
data class StepTimestampOverlap(
    val timestamp: Long,
    val timeLocal: String,
    val rowCount: Int,
    val distinctSids: List<String>,
    val stepValues: List<Int>,
    val sumSteps: Int,
    val maxSteps: Int,
)

/** Hourly bucket trace comparing before and after workout-overlap subtraction. */
@Serializable
data class HourlyStepBucketTrace(
    val hourStartSec: Long,
    val hourStartLocal: String,
    val hourEndLocal: String,
    val rawRowCount: Int,
    val distinctSids: List<String>,
    val rawSumSteps: Int,
    val dedupMaxPerMinuteSteps: Int,
    val currentParserSteps: Int,
    val afterWorkoutAdjustSteps: Int,
    val workoutAdjusted: Boolean,
    val tzIn15Min: Int? = null,
    val clientRecordId: String,
    val clientRecordVersion: Long,
)

/** Full step pipeline diagnostic breakdown for a date or range. */
@Serializable
data class StepsPipelineBreakdown(
    val rawRowCount: Int = 0,
    val rawValidStepRows: Int = 0,
    val rawSumSteps: Int = 0,
    val distinctTimestampCount: Int = 0,
    val overlappingTimestampCount: Int = 0,
    val crossSidOverlapTimestampCount: Int = 0,
    val sameSidDuplicateTimestampCount: Int = 0,
    /** Diagnostic-only preview: taking max(steps) per distinct timestamp across all rows. */
    val previewMaxPerTimestampSum: Int = 0,
    /** Diagnostic-only preview: taking max(steps) per (timestamp) after deduping identical (sid, timestamp). */
    val previewDedupSameSidSum: Int = 0,
    val hourlyBucketCount: Int = 0,
    val hourlySumBeforeWorkoutAdjust: Int = 0,
    val hourlySumAfterWorkoutAdjust: Int = 0,
    val workoutRecordCount: Int = 0,
    val workoutTotalStepsSum: Int = 0,
    val combinedHourlyPlusWorkoutSteps: Int = 0,
    val bySource: List<MiSourceStat> = emptyList(),
    val hourlyBuckets: List<HourlyStepBucketTrace> = emptyList(),
    val overlapSamples: List<StepTimestampOverlap> = emptyList(),
    val rawSampleRows: List<RawCloudRow> = emptyList(),
)

/** A record planned for or executed against Health Connect. */
@Serializable
data class PlannedHcRecord(
    val metricKey: String,
    val recordType: String,
    val clientRecordId: String,
    val clientRecordVersion: Long,
    val startEpochSec: Long,
    val endEpochSec: Long,
    val startLocal: String,
    val endLocal: String,
    val zoneOffset: String = "",
    val numericValue: Double? = null,
    val valueSummary: String,
    val status: String, // PLANNED / DRY_RUN / UPSERTED / SKIPPED / FAILED
    val note: String? = null,
)

/** Per-metric write execution report. */
@Serializable
data class MetricSyncTrace(
    val metricKey: String,
    val rawCount: Int = 0,
    val parsedCount: Int = 0,
    val normalizedCount: Int = 0,
    val plannedCount: Int = 0,
    val upsertedCount: Int = 0,
    val skippedCount: Int = 0,
    val failedCount: Int = 0,
    val dryRun: Boolean = false,
    val durationMs: Long = 0L,
    val error: String? = null,
    val summaryValue: String = "",
    val plannedRecords: List<PlannedHcRecord> = emptyList(),
)

/** Raw record read back from Health Connect. */
@Serializable
data class HcReadbackRecord(
    val recordType: String,
    val hcUid: String,
    val clientRecordId: String? = null,
    val clientRecordVersion: Long = 0L,
    val dataOriginPackage: String,
    val recordingMethod: String,
    val startEpochSec: Long,
    val endEpochSec: Long,
    val startLocal: String,
    val endLocal: String,
    val zoneOffset: String? = null,
    val numericValue: Double? = null,
    val valueSummary: String,
    val extra: String? = null,
)

/** Per-app (`dataOrigin.packageName`) breakdown in Health Connect. */
@Serializable
data class HcOriginBreakdown(
    val packageName: String,
    val recordCount: Int,
    val rawSumValue: Double? = null,
    val officialAggregateValue: Double? = null,
    val valueUnit: String = "",
    val recordingMethods: Map<String, Int> = emptyMap(),
)

/** Health Connect readback for one metric over a date/range. */
@Serializable
data class HcMetricReadback(
    val metricKey: String,
    val permissionGranted: Boolean = true,
    val recordCount: Int = 0,
    val rawSumValue: Double? = null,
    val officialAggregateValue: Double? = null,
    val officialAggregateSummary: String = "",
    val valueUnit: String = "",
    val byOrigin: List<HcOriginBreakdown> = emptyList(),
    val records: List<HcReadbackRecord> = emptyList(),
    val error: String? = null,
)

/** Full Health Connect readback for a selected local date. */
@Serializable
data class HealthConnectDayReadback(
    val date: String,
    val startEpochSec: Long,
    val endEpochSec: Long,
    val currentPackageName: String,
    val hcAvailable: Boolean,
    val missingReadPermissions: List<String> = emptyList(),
    val metrics: Map<String, HcMetricReadback> = emptyMap(),
)

/** Side-by-side summary card for one health metric on a single local date. */
@Serializable
data class MetricComparisonRow(
    val metricKey: String,
    val displayTitle: String,
    val miRawSummary: String,
    val transformedSummary: String,
    val hcReadbackSummary: String,
    val hcAggregateSummary: String,
    val deltaNote: String? = null,
    val hasAnomalyWarning: Boolean = false,
)

/** Detailed sleep session preview for the Health Data Viewer. */
@Serializable
data class SleepDetailView(
    val startLocal: String,
    val endLocal: String,
    val totalMinutes: Long,
    val deepMinutes: Long,
    val lightMinutes: Long,
    val remMinutes: Long,
    val awakeMinutes: Long,
    val stageCount: Int,
    val avgHrvMs: Int? = null,
    val sid: String? = null,
)

/** Detailed workout preview for the Health Data Viewer & Debug Inspector. */
@Serializable
data class WorkoutDetailView(
    val startEpochSec: Long,
    val endEpochSec: Long,
    val startLocal: String,
    val endLocal: String,
    val activityType: String,
    val durationMinutes: Long,
    val totalSteps: Int? = null,
    val distanceMeters: Double? = null,
    val caloriesKcal: Double? = null,
    val avgHeartRate: Int? = null,
    val sid: String? = null,
    val clientRecordId: String,
)

/** Complete inspection snapshot for one local date (read-only or post-sync). */
@Serializable
data class DailyDiagnosticSnapshot(
    val capturedAtIso: String,
    val appPackageName: String,
    val isDebugBuild: Boolean,
    val timeZoneId: String,
    val miRegion: String,
    val date: String,
    val rangeStartEpochSec: Long,
    val rangeEndEpochSec: Long,
    val rangeStartLocal: String,
    val rangeEndLocal: String,
    val comparisons: List<MetricComparisonRow> = emptyList(),
    val stepsBreakdown: StepsPipelineBreakdown = StepsPipelineBreakdown(),
    val sleepDetails: List<SleepDetailView> = emptyList(),
    val workoutDetails: List<WorkoutDetailView> = emptyList(),
    val heartRateSummary: String = "",
    val restingHeartRateSummary: String = "",
    val spo2Summary: String = "",
    val activeCaloriesSummary: String = "",
    val basalMetabolismSummary: String = "",
    val distanceSummary: String = "",
    val weightSummary: String = "",
    val extraMiKeysRaw: Map<String, List<RawCloudRow>> = emptyMap(),
    val rawRowsByMetric: Map<String, List<RawCloudRow>> = emptyMap(),
    val plannedRecordsByMetric: Map<String, List<PlannedHcRecord>> = emptyMap(),
    val hcReadback: HealthConnectDayReadback? = null,
    val lastSyncReport: DiagnosticSyncReport? = null,
    val errors: List<String> = emptyList(),
)

/** Record of one sync execution (live or dry-run). */
@Serializable
data class DiagnosticSyncReport(
    val runId: String,
    val startedAtIso: String,
    val finishedAtIso: String,
    val durationMs: Long,
    val mode: DiagnosticSyncMode,
    val trigger: String,
    val fromIso: String,
    val toIso: String,
    val dateLabel: String? = null,
    val enabledMetrics: List<String>,
    val status: String,
    val errorSummary: String? = null,
    val failedMetrics: List<String> = emptyList(),
    val metricTraces: Map<String, MetricSyncTrace> = emptyMap(),
    val stepsBreakdown: StepsPipelineBreakdown? = null,
)
