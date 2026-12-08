package com.bettermifitness.sync.diagnostic

/** Result of deleting self-written test records from Health Connect. */
data class SelfDeleteResult(
    val success: Boolean,
    val deletedCount: Int = 0,
    val packageName: String = "",
    val message: String = "",
)

/**
 * Platform diagnostic surface for Health Connect readback, official aggregate queries,
 * read-permission management, and safe self-package-only test cleanup.
 */
interface HealthDiagnosticStore {
    suspend fun readDayDiagnostics(
        date: String,
        startEpochSec: Long,
        endEpochSec: Long,
    ): HealthConnectDayReadback

    suspend fun missingDiagnosticReadPermissions(): List<String>

    /** Requests both write permissions and diagnostic read permissions from Health Connect. */
    suspend fun requestAllDiagnosticPermissions(): Set<String>

    /**
     * Deletes ONLY records owned by THIS app's package name (`context.packageName`)
     * within `[startEpochSec, endEpochSec)`. Never touches other apps' data.
     */
    suspend fun deleteSelfRecordsForRange(
        metricKeys: Set<String>,
        startEpochSec: Long,
        endEpochSec: Long,
    ): SelfDeleteResult
}
