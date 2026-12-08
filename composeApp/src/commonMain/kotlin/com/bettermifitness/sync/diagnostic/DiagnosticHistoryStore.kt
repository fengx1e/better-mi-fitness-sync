package com.bettermifitness.sync.diagnostic

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * In-memory store for diagnostic snapshots and sync execution history.
 * Shared across Health Data Viewer, Debug Inspector, and Sync screens.
 */
class DiagnosticHistoryStore {
    val syncHistory: StateFlow<List<DiagnosticSyncReport>>
        field = MutableStateFlow(emptyList())

    val latestSyncReport: StateFlow<DiagnosticSyncReport?>
        field = MutableStateFlow(null)

    val latestDailySnapshot: StateFlow<DailyDiagnosticSnapshot?>
        field = MutableStateFlow(null)

    fun recordSyncReport(report: DiagnosticSyncReport) {
        latestSyncReport.value = report
        syncHistory.update { existing ->
            (listOf(report) + existing).take(MAX_HISTORY)
        }
    }

    fun updateDailySnapshot(snapshot: DailyDiagnosticSnapshot) {
        latestDailySnapshot.value = snapshot
    }

    companion object {
        private const val MAX_HISTORY = 50
    }
}
