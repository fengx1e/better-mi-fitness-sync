package com.bettermifitness.sync.ui.hub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bettermifitness.sync.diagnostic.DiagnosticPlatform
import com.bettermifitness.sync.hub.HubAggregator
import com.bettermifitness.sync.hub.HubLocalStats
import com.bettermifitness.sync.hub.HubLocalStore
import com.bettermifitness.sync.hub.HubSiteConfigStatus
import com.bettermifitness.sync.hub.HubWorkoutHrPreview
import com.bettermifitness.sync.hub.SiteSyncBridge
import kotlin.time.Clock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SiteHubUiState(
    val loading: Boolean = false,
    val busyAction: String? = null,
    val localStats: HubLocalStats = HubLocalStats(),
    val configStatus: HubSiteConfigStatus = HubSiteConfigStatus(),
    val siteUrlInput: String = "",
    val gatewayTokenInput: String = "",
    val uploadKeyInput: String = "",
    val enabledInput: Boolean = false,
    val autoUploadInput: Boolean = true,
    val workoutPreviews: List<HubWorkoutHrPreview> = emptyList(),
    val statusBanner: String? = null,
    val statusIsError: Boolean = false,
    val lastExportPath: String? = null,
)

internal val SiteHubUiState.hasEdits: Boolean
    get() = siteUrlInput.trim() != configStatus.siteUrl || gatewayTokenInput.isNotBlank() ||
        uploadKeyInput.isNotBlank() || enabledInput != configStatus.enabled ||
        autoUploadInput != configStatus.autoUploadAfterSync

class SiteHubViewModel(
    private val localStore: HubLocalStore,
    private val siteSync: SiteSyncBridge,
    private val aggregator: HubAggregator,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SiteHubUiState())
    val uiState: StateFlow<SiteHubUiState> = _uiState

    init {
        refreshAll()
    }

    fun refreshAll() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true) }
            val stats = localStore.stats()
            val cfg = siteSync.loadStatus()
            val previews = aggregator.buildLocalWorkoutHrPreviews(limit = 10)
            _uiState.update { cur ->
                cur.copy(
                    loading = false,
                    localStats = stats,
                    configStatus = cfg,
                    siteUrlInput = cur.siteUrlInput.ifBlank { cfg.siteUrl },
                    enabledInput = cfg.enabled,
                    autoUploadInput = cfg.autoUploadAfterSync,
                    workoutPreviews = previews,
                )
            }
        }
    }

    fun onSiteUrlChanged(value: String) {
        _uiState.update { it.copy(siteUrlInput = value) }
    }

    fun onGatewayTokenChanged(value: String) {
        _uiState.update { it.copy(gatewayTokenInput = value) }
    }

    fun onUploadKeyChanged(value: String) {
        _uiState.update { it.copy(uploadKeyInput = value) }
    }

    fun onEnabledChanged(enabled: Boolean) {
        _uiState.update { it.copy(enabledInput = enabled) }
    }

    fun onAutoUploadChanged(auto: Boolean) {
        _uiState.update { it.copy(autoUploadInput = auto) }
    }

    fun saveConfig() {
        viewModelScope.launch {
            val s = _uiState.value
            _uiState.update { it.copy(busyAction = "保存加密配置中...", statusBanner = null) }
            val result = siteSync.saveConfig(
                siteUrl = s.siteUrlInput,
                gatewayToken = s.gatewayTokenInput,
                uploadKey = s.uploadKeyInput,
                enabled = s.enabledInput,
                autoUploadAfterSync = s.autoUploadInput,
            )
            result.fold(
                onSuccess = { cfg ->
                    _uiState.update {
                        it.copy(
                            busyAction = null,
                            configStatus = cfg,
                            siteUrlInput = cfg.siteUrl,
                            gatewayTokenInput = "",
                            uploadKeyInput = "",
                            enabledInput = cfg.enabled,
                            autoUploadInput = cfg.autoUploadAfterSync,
                            statusBanner = "已通过 Android Keystore 加密保存 Sites 配置（凭据不回显）",
                            statusIsError = false,
                        )
                    }
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            busyAction = null,
                            statusBanner = e.message ?: "保存配置失败",
                            statusIsError = true,
                        )
                    }
                },
            )
        }
    }

    fun testConnection() {
        viewModelScope.launch {
            _uiState.update { it.copy(busyAction = "测试私有 Sites 连接中...", statusBanner = null) }
            val res = siteSync.testConnection()
            val detail = if (res.success) {
                "连接成功（HTTP ${res.httpCode}）：远端健康 ${res.remoteHealthDays ?: 0} 天 · 「来硬的」训练 ${res.remoteGangjiWorkouts ?: 0} 次"
            } else {
                "连接失败：${res.message}"
            }
            _uiState.update {
                it.copy(
                    busyAction = null,
                    statusBanner = detail,
                    statusIsError = !res.success,
                )
            }
        }
    }

    fun uploadNow() {
        viewModelScope.launch {
            _uiState.update { it.copy(busyAction = "压缩并上传健康快照至 ChatGPT Site...", statusBanner = null) }
            val stats = localStore.stats()
            if (stats.healthDaysCount == 0) {
                _uiState.update {
                    it.copy(
                        busyAction = null,
                        statusBanner = "本地中枢尚无缓存数据，请先在首页执行一次「立即同步」拉取小米数据",
                        statusIsError = true,
                    )
                }
                return@launch
            }
            val res = aggregator.uploadToSiteNow(merge = true)
            val cfg = siteSync.loadStatus()
            val msg = if (res.success) {
                "上传成功（HTTP ${res.httpCode}）：已同步 ${res.daysUploaded.takeIf { it > 0 } ?: stats.healthDaysCount} 天数据（北京时间）"
            } else {
                "上传失败：${res.message}"
            }
            _uiState.update {
                it.copy(
                    busyAction = null,
                    configStatus = cfg,
                    statusBanner = msg,
                    statusIsError = !res.success,
                )
            }
        }
    }

    fun pullGangjiNow() {
        viewModelScope.launch {
            _uiState.update { it.copy(busyAction = "正在从私有 ChatGPT Site 拉取「来硬的」最新数据...", statusBanner = null) }
            val result = aggregator.pullAndImportGangjiFromSite()
            val stats = localStore.stats()
            val previews = aggregator.buildLocalWorkoutHrPreviews(limit = 10)
            result.fold(
                onSuccess = { summary ->
                    val msg = if (summary.workoutsImported == 0 && summary.bodyMeasurementsImported == 0 && summary.plansImported == 0) {
                        "远端站点暂无「来硬的」备份，请先在「来硬的」同步一次"
                    } else {
                        "已汇总「来硬的」数据：${summary.workoutsImported} 次训练 · ${summary.bodyMeasurementsImported} 条体成分 · ${summary.plansImported} 个计划"
                    }
                    _uiState.update {
                        it.copy(
                            busyAction = null,
                            localStats = stats,
                            workoutPreviews = previews,
                            statusBanner = msg,
                            statusIsError = false,
                        )
                    }
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            busyAction = null,
                            statusBanner = e.message ?: "拉取「来硬的」数据失败",
                            statusIsError = true,
                        )
                    }
                },
            )
        }
    }

    fun importLocalGangjiBackup(readResult: Result<String>) {
        viewModelScope.launch {
            _uiState.update { it.copy(busyAction = "正在读取「来硬的」本地备份…", statusBanner = null) }
            val result = readResult.mapCatching { raw ->
                aggregator.importGangjiBackupJson(raw)
            }
            val stats = localStore.stats()
            val previews = aggregator.buildLocalWorkoutHrPreviews(limit = 10)
            result.fold(
                onSuccess = { summary ->
                    _uiState.update {
                        it.copy(
                            busyAction = null,
                            localStats = stats,
                            workoutPreviews = previews,
                            statusBanner = "已离线导入「来硬的」备份：${summary.workoutsImported} 次训练 · ${summary.bodyMeasurementsImported} 条体成分 · ${summary.plansImported} 个计划",
                            statusIsError = false,
                        )
                    }
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            busyAction = null,
                            statusBanner = e.message ?: "导入本地备份失败",
                            statusIsError = true,
                        )
                    }
                },
            )
        }
    }

    fun exportHubJson() {
        viewModelScope.launch {
            _uiState.update { it.copy(busyAction = "导出本地融合 JSON 中...", statusBanner = null) }
            val content = aggregator.exportLocalHubJson()
            val ts = Clock.System.now().epochSeconds
            val res = DiagnosticPlatform.writeExportJson("mi_health_hub_$ts.json", content)
            _uiState.update {
                it.copy(
                    busyAction = null,
                    lastExportPath = res.filePath,
                    statusBanner = if (res.success) {
                        "已导出 ${content.length} 字符至 ${res.filePath}"
                    } else {
                        "导出失败：${res.error}"
                    },
                    statusIsError = !res.success,
                )
            }
        }
    }

    fun shareExport() {
        val path = _uiState.value.lastExportPath ?: return
        DiagnosticPlatform.shareExportFile(path)
    }

    fun clearConfig() {
        viewModelScope.launch {
            siteSync.clearConfig()
            val cfg = siteSync.loadStatus()
            _uiState.update {
                it.copy(
                    configStatus = cfg,
                    siteUrlInput = "",
                    gatewayTokenInput = "",
                    uploadKeyInput = "",
                    enabledInput = false,
                    autoUploadInput = true,
                    statusBanner = "已清除手机端 Sites 同步地址与加密密钥（不影响远端快照）",
                    statusIsError = false,
                )
            }
        }
    }
}
