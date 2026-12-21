package com.bettermifitness.sync.ui.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.bettermifitness.sync.diagnostic.DiagnosticPlatform
import com.bettermifitness.sync.ui.icons.AppIcon
import com.bettermifitness.sync.ui.icons.AppIcons

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SiteHubScreen(
    viewModel: SiteHubViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.refreshAll()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("个人健康中枢 · ChatGPT Sites") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        AppIcon(AppIcons.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state.busyAction != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.height(20.dp).width(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(state.busyAction!!, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            if (state.statusBanner != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = if (state.statusIsError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        Color(0xFF1B5E20).copy(alpha = 0.14f)
                    },
                ) {
                    Text(
                        text = state.statusBanner!!,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.statusIsError) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }

            // 1. Local SQLite Hub stats card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("本地 SQLite 数据主库（UTC+8）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val s = state.localStats
                    Text("已缓存小米健康天数：${s.healthDaysCount} 天" +
                        (if (s.earliestDate != null && s.latestDate != null) "（${s.earliestDate} ~ ${s.latestDate}）" else ""))
                    Text("本地逐分钟心率样本：${s.totalHrSamples} 条")
                    Text("本地力量训练记录：${s.fitnessWorkoutsCount} 次")
                    val cfg = state.configStatus
                    if (cfg.lastUploadAtMs > 0L) {
                        Text(
                            "最近上传至 ChatGPT Site：${DiagnosticPlatform.formatEpochLocal(cfg.lastUploadAtMs / 1000L)}（${cfg.lastUploadDays} 天）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (!cfg.lastError.isNullOrBlank()) {
                        Text(
                            "最近上传错误：${cfg.lastError}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                        OutlinedButton(onClick = viewModel::exportHubJson, enabled = state.busyAction == null) {
                            Text("导出融合 JSON")
                        }
                        if (state.lastExportPath != null) {
                            OutlinedButton(onClick = viewModel::shareExport) {
                                Text("分享文件")
                            }
                        }
                    }
                }
            }

            // 2. ChatGPT Sites config card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("私有 ChatGPT Sites 同步配置", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "与杠迹私有 Sites 采用相同双层鉴权（OAI-Sites-Authorization 网关令牌 + /manage/sync 上传密钥），凭据由 Android Keystore 加密存储。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    OutlinedTextField(
                        value = state.siteUrlInput,
                        onValueChange = viewModel::onSiteUrlChanged,
                        label = { Text("私有 Site HTTPS 地址") },
                        placeholder = { Text("https://your-site.oaiusercontent.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = state.gatewayTokenInput,
                        onValueChange = viewModel::onGatewayTokenChanged,
                        label = {
                            Text(
                                if (state.configStatus.hasGatewayToken) {
                                    "Sites 网关令牌（已保存，留空保持不变）"
                                } else {
                                    "Sites 网关令牌（OAI-Sites-Authorization）"
                                },
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = state.uploadKeyInput,
                        onValueChange = viewModel::onUploadKeyChanged,
                        label = {
                            Text(
                                if (state.configStatus.hasUploadKey) {
                                    "站点上传密钥（已保存，留空保持不变）"
                                } else {
                                    "站点上传密钥（/manage/sync 生成）"
                                },
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("启用 ChatGPT Sites 同步")
                        Switch(checked = state.enabledInput, onCheckedChange = viewModel::onEnabledChanged)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("每次小米同步后自动上传")
                        Switch(checked = state.autoUploadInput, onCheckedChange = viewModel::onAutoUploadChanged)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = viewModel::saveConfig,
                            enabled = state.busyAction == null,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("保存配置")
                        }
                        OutlinedButton(
                            onClick = viewModel::testConnection,
                            enabled = state.busyAction == null,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("测试连接")
                        }
                    }

                    Button(
                        onClick = viewModel::uploadNow,
                        enabled = state.busyAction == null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("立即上传健康快照至 ChatGPT Site")
                    }

                    if (state.configStatus.hasGatewayToken || state.configStatus.hasUploadKey || state.configStatus.siteUrl.isNotBlank()) {
                        OutlinedButton(
                            onClick = viewModel::clearConfig,
                            enabled = state.busyAction == null,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("清除本地同步配置与密钥", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            // 3. Local Workout × HR Fusion Preview
            if (state.workoutPreviews.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("本地训练 × 心率融合预览", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        state.workoutPreviews.forEachIndexed { idx, item ->
                            if (idx > 0) HorizontalDivider()
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "${item.date} · ${item.name} (${item.durationMinutes}m)",
                                    fontWeight = FontWeight.Medium,
                                )
                                val hrText = if (item.avgHr != null) {
                                    "匹配心率 ${item.matchedHrSamples} 点 · 均值 ${item.avgHr} / 峰值 ${item.maxHr} bpm"
                                } else {
                                    "未匹配到手表心率点"
                                }
                                val sleepText = item.sameDaySleepMinutes?.let { "当日睡眠 ${it}m" } ?: ""
                                val rhrText = item.sameDayRhr?.let { "RHR ${it}bpm" } ?: ""
                                Text(
                                    listOf(hrText, sleepText, rhrText).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
