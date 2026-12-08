package com.bettermifitness.sync.data.repository

import kotlinx.coroutines.flow.StateFlow

/**
 * ISP: multi-metric sync orchestration (fetch → write → progress).
 * [HealthRepository] is the production implementation; tests use fakes.
 */
interface HealthSyncRunner {
    val syncProgress: StateFlow<SyncProgress>

    suspend fun syncAll(
        from: String,
        to: String,
        enabled: Set<String>,
    ): SyncRunResult

    /** Extended sync entry supporting Dry Run mode and diagnostic trigger metadata. */
    suspend fun syncAllWithOptions(
        from: String,
        to: String,
        enabled: Set<String>,
        dryRun: Boolean = false,
        trigger: String = "MANUAL",
        dateLabel: String? = null,
    ): SyncRunResult = syncAll(from, to, enabled)

    fun resetProgress()
}
