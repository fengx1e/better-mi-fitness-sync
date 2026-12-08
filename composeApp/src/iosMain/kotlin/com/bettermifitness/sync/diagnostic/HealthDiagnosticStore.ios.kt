package com.bettermifitness.sync.diagnostic

class IosHealthDiagnosticStore : HealthDiagnosticStore {
    override suspend fun readDayDiagnostics(
        date: String,
        startEpochSec: Long,
        endEpochSec: Long,
    ): HealthConnectDayReadback = HealthConnectDayReadback(
        date = date,
        startEpochSec = startEpochSec,
        endEpochSec = endEpochSec,
        currentPackageName = DiagnosticPlatform.appPackageName(),
        hcAvailable = false,
    )

    override suspend fun missingDiagnosticReadPermissions(): List<String> = emptyList()

    override suspend fun requestAllDiagnosticPermissions(): Set<String> = emptySet()

    override suspend fun deleteSelfRecordsForRange(
        metricKeys: Set<String>,
        startEpochSec: Long,
        endEpochSec: Long,
    ): SelfDeleteResult = SelfDeleteResult(false, 0, DiagnosticPlatform.appPackageName(), "Android only")
}
