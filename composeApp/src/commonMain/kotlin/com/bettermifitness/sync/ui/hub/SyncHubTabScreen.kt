package com.bettermifitness.sync.ui.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bettermifitness.sync.i18n.L10n
import com.bettermifitness.sync.ui.components.GlassMetricBadge
import com.bettermifitness.sync.ui.components.GlassSectionTitle
import com.bettermifitness.sync.ui.components.HealthPalette
import com.bettermifitness.sync.ui.components.LiquidGlassCard
import com.bettermifitness.sync.ui.components.LiquidGlassPill
import com.bettermifitness.sync.ui.home.HomeViewModel
import com.bettermifitness.sync.ui.icons.AppIcon
import com.bettermifitness.sync.ui.icons.AppIcons

/**
 * Tab 2 ("同步"): Consumer-grade Liquid Glass Sync & ChatGPT Sites Control Center.
 */
@Composable
fun SyncHubTabScreen(
    homeViewModel: HomeViewModel,
    onReLogin: (() -> Unit)?,
    siteHubViewModel: SiteHubViewModel,
    bottomPadding: PaddingValues = PaddingValues(bottom = 104.dp),
    onOpenAdvancedSync: () -> Unit,
    onOpenSiteHubConfig: () -> Unit,
    onOpenHealthCompare: () -> Unit,
) {
    val homeState by homeViewModel.uiState.collectAsState()
    val hubState by siteHubViewModel.uiState.collectAsState()
    val healthName = homeState.healthServiceName.ifBlank { L10n.string(L10n.healthFallback) }

    LaunchedEffect(Unit) {
        homeViewModel.refreshHealthReadiness()
        siteHubViewModel.refreshAll()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = 12.dp)
            .padding(bottomPadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column {
            Text(
                text = "同步中心",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "小米健康云端 · Health Connect · 私有 ChatGPT Sites",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 1. Primary Sync Card
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            accentColor = HealthPalette.StepsCoral,
            contentPadding = 20.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        GlassMetricBadge(icon = AppIcons.Sync, color = HealthPalette.StepsCoral, size = 40.dp)
                        Column {
                            Text("小米健康云端同步", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "${homeState.enabledMetricsCount} 项指标 · 最近 ${homeState.rangeDays} 天 · " +
                                    if (homeState.autoSync) "自动同步已开启" else "手动模式",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (homeState.dryRunMode) {
                        LiquidGlassPill(selected = true, accentColor = HealthPalette.CaloriesAmber) {
                            Text(
                                "Dry Run",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = HealthPalette.CaloriesAmber,
                            )
                        }
                    }
                }

                Button(
                    onClick = onReLogin ?: {
                        homeViewModel.startSyncIfIdle()
                        onOpenAdvancedSync()
                    },
                    enabled = !homeState.isSyncing && (onReLogin != null || homeState.enabledMetricsCount > 0),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = HealthPalette.StepsCoral),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    if (homeState.isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.size(8.dp))
                        Text("正在同步...", fontWeight = FontWeight.SemiBold)
                    } else {
                        Text(
                            if (onReLogin != null) "重新登录小米账号" else "立即同步全部数据",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onOpenAdvancedSync,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("指定日期 / 范围同步")
                    }
                    OutlinedButton(
                        onClick = onOpenHealthCompare,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("多阶段数据对照")
                    }
                }
            }
        }

        // 2. ChatGPT Sites Hub Card
        GlassSectionTitle(title = "双向数据中枢", subtitle = "私有 ChatGPT Sites")
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            accentColor = HealthPalette.HubEmerald,
            onClick = onOpenSiteHubConfig,
            contentPadding = 18.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        GlassMetricBadge(icon = AppIcons.FitnessCenter, color = HealthPalette.HubEmerald)
                        Column {
                            Text("私有 ChatGPT Sites 中枢", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                if (hubState.configStatus.enabled && hubState.configStatus.hasUploadKey) {
                                    "已连接 · ${hubState.localStats.healthDaysCount} 天健康 · ${hubState.localStats.fitnessWorkoutsCount} 次训练"
                                } else {
                                    "未连接 · 本地已缓存 ${hubState.localStats.healthDaysCount} 天"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    AppIcon(
                        icon = AppIcons.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }

                if (!hubState.statusBanner.isNullOrBlank()) {
                    Text(
                        text = hubState.statusBanner!!,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (hubState.statusIsError) MaterialTheme.colorScheme.error else HealthPalette.HubEmerald,
                    )
                }

                if (hubState.configStatus.enabled && hubState.configStatus.hasUploadKey) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = siteHubViewModel::uploadNow,
                            enabled = hubState.busyAction == null,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (hubState.busyAction != null) "同步中..." else "上传小米数据")
                        }
                        OutlinedButton(
                            onClick = siteHubViewModel::pullGangjiNow,
                            enabled = hubState.busyAction == null,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("拉取「来硬的」数据")
                        }
                    }
                }
            }
        }

        // 3. Health Connect & Activity Status Card
        GlassSectionTitle(title = "通道与最近记录")
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = 16.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StatusInfoRow(
                    title = healthName,
                    value = if (homeState.healthReady) "权限就绪" else "需要授权",
                    highlight = !homeState.healthReady,
                    onClick = if (homeState.healthNeedsAction) homeViewModel::openHealthService else null,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                StatusInfoRow(
                    title = "最近一次同步",
                    value = "${homeState.lastSyncStatusTitle} · ${homeState.lastSyncLabel}",
                    highlight = homeState.lastSyncIsError,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                StatusInfoRow(
                    title = "后台自动同步",
                    value = homeState.lastBackgroundLabel,
                    highlight = homeState.lastBackgroundIsError,
                )
            }
        }
    }
}

@Composable
private fun StatusInfoRow(
    title: String,
    value: String,
    highlight: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (onClick != null) {
            LiquidGlassPill(selected = true, accentColor = MaterialTheme.colorScheme.error, onClick = onClick) {
                Text(
                    text = value,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        } else {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (highlight) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
