package com.bettermifitness.sync.diagnostic

/** Result of writing a local JSON diagnostic report. */
data class DiagnosticExportResult(
    val success: Boolean,
    val filePath: String? = null,
    val error: String? = null,
)

/**
 * Platform utilities for diagnostics: local date/time formatting, build metadata,
 * structured logcat logging, and local JSON export / share.
 */
expect object DiagnosticPlatform {
    fun isDebugBuild(): Boolean
    fun appPackageName(): String
    fun localTimeZoneId(): String
    fun currentLocalDate(): String
    fun shiftLocalDate(dateStr: String, deltaDays: Int): String

    /**
     * Converts an inclusive local date range (`YYYY-MM-DD`..`YYYY-MM-DD`) into
     * `[startEpochSec, endEpochSec)` in UTC epoch seconds (end is start of day after [toDate]).
     */
    fun localDateRangeToEpochSeconds(fromDate: String, toDate: String): Pair<Long, Long>

    fun formatEpochLocal(epochSec: Long): String
    fun formatEpochTimeOnly(epochSec: Long): String
    fun formatEpochIsoUtc(epochSec: Long): String
    fun epochToLocalDate(epochSec: Long): String

    /** Emits a structured diagnostic log line (ADB logcat tag: BMFS_DIAG). Never logs secrets. */
    fun log(event: String, fields: Map<String, Any?> = emptyMap())

    /** Writes sanitized JSON into app local exports directory. */
    fun writeExportJson(fileName: String, content: String): DiagnosticExportResult

    /** Opens platform share sheet for an exported JSON file. */
    fun shareExportFile(filePath: String): Boolean

    /** Copies plain text to system clipboard. */
    fun copyToClipboard(label: String, text: String)
}
