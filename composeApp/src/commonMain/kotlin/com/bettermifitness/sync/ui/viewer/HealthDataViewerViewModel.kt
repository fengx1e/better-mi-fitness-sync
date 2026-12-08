package com.bettermifitness.sync.ui.viewer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bettermifitness.sync.diagnostic.DailyDiagnosticSnapshot
import com.bettermifitness.sync.diagnostic.DiagnosticExportResult
import com.bettermifitness.sync.diagnostic.DiagnosticHistoryStore
import com.bettermifitness.sync.diagnostic.DiagnosticInspector
import com.bettermifitness.sync.diagnostic.DiagnosticPlatform
import com.bettermifitness.sync.diagnostic.HealthDiagnosticStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ViewerCategory(val key: String, val label: String) {
    OVERVIEW("overview", "总览"),
    STEPS("steps", "步数"),
    SLEEP("sleep", "睡眠"),
    HEART_RATE("heart_rate", "心率"),
    SPO2("spo2", "血氧"),
    CALORIES("calories", "热量/代谢"),
    WORKOUTS("workouts", "运动"),
    OTHER("other", "其他"),
}

data class HealthDataViewerUiState(
    val selectedDate: String = DiagnosticPlatform.shiftLocalDate(DiagnosticPlatform.currentLocalDate(), -1),
    val selectedCategory: ViewerCategory = ViewerCategory.OVERVIEW,
    val isLoading: Boolean = false,
    val snapshot: DailyDiagnosticSnapshot? = null,
    val error: String? = null,
    val missingReadPerms: List<String> = emptyList(),
    val exportResult: DiagnosticExportResult? = null,
    val statusBanner: String? = null,
)

class HealthDataViewerViewModel(
    private val inspector: DiagnosticInspector,
    private val diagnosticStore: HealthDiagnosticStore,
    private val historyStore: DiagnosticHistoryStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        HealthDataViewerUiState(
            snapshot = historyStore.latestDailySnapshot.value,
        ),
    )
    val uiState: StateFlow<HealthDataViewerUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            refreshPermissions()
            if (_uiState.value.snapshot == null) {
                loadSelectedDate()
            }
        }
    }

    fun selectCategory(category: ViewerCategory) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    fun selectDate(dateStr: String) {
        _uiState.update { it.copy(selectedDate = dateStr, statusBanner = null) }
        loadSelectedDate()
    }

    fun shiftDate(deltaDays: Int) {
        val next = DiagnosticPlatform.shiftLocalDate(_uiState.value.selectedDate, deltaDays)
        selectDate(next)
    }

    fun loadSelectedDate() {
        val targetDate = _uiState.value.selectedDate
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, statusBanner = null) }
            try {
                val snap = inspector.inspectDate(targetDate)
                val missing = diagnosticStore.missingDiagnosticReadPermissions()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        snapshot = snap,
                        missingReadPerms = missing.map { p -> p.substringAfterLast('.') },
                        error = snap.errors.takeIf { errs -> errs.isNotEmpty() }?.joinToString("\n"),
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = e.message ?: "Failed to load daily health data",
                    )
                }
            }
        }
    }

    fun requestReadPermissions() {
        viewModelScope.launch {
            diagnosticStore.requestAllDiagnosticPermissions()
            refreshPermissions()
            loadSelectedDate()
        }
    }

    fun exportJson() {
        val snap = _uiState.value.snapshot ?: return
        val res = inspector.exportSnapshotToJsonFile(snap)
        _uiState.update {
            it.copy(
                exportResult = res,
                statusBanner = if (res.success) {
                    "已导出 JSON: ${res.filePath}"
                } else {
                    "导出失败: ${res.error}"
                },
            )
        }
    }

    fun shareLastExport() {
        val path = _uiState.value.exportResult?.filePath ?: return
        DiagnosticPlatform.shareExportFile(path)
    }

    private suspend fun refreshPermissions() {
        val missing = try {
            diagnosticStore.missingDiagnosticReadPermissions()
        } catch (_: Exception) {
            emptyList()
        }
        _uiState.update {
            it.copy(missingReadPerms = missing.map { p -> p.substringAfterLast('.') })
        }
    }
}
