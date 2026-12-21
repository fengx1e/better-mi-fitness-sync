package com.bettermifitness.sync.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bettermifitness.sync.i18n.L10n
import com.bettermifitness.sync.platform.appVersionLabel
import com.bettermifitness.sync.theme.BrandSpacing
import com.bettermifitness.sync.ui.SyncMetric
import com.bettermifitness.sync.ui.components.GlassMetricBadge
import com.bettermifitness.sync.ui.components.HealthPalette
import com.bettermifitness.sync.ui.components.LiquidGlassBackdrop
import com.bettermifitness.sync.ui.components.LiquidGlassCard
import com.bettermifitness.sync.ui.components.StatusBanner
import com.bettermifitness.sync.ui.components.StatusTone
import com.bettermifitness.sync.ui.icons.AppIcon
import com.bettermifitness.sync.ui.icons.AppIcons

private const val CREDIT_URL = "https://github.com/ilyasaftr"

/**
 * Settings / Profile tab ("我的") with Liquid Glass surfaces.
 * Developer diagnostic & raw comparison entries are cleanly housed inside "关于 (About)".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit = {},
    onLogout: () -> Unit = {},
    showBackButton: Boolean = true,
    bottomPadding: PaddingValues = PaddingValues(bottom = 16.dp),
    profileName: String? = null,
    onOpenDebug: () -> Unit = {},
    onOpenHealthData: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsState()
    val healthName = state.healthServiceName.ifBlank { L10n.string(L10n.healthFallback) }

    LaunchedEffect(state.loggedOut) {
        if (state.loggedOut) {
            viewModel.consumeLoggedOut()
            onLogout()
        }
    }

    val body: @Composable (Modifier) -> Unit = { contentModifier ->
        Column(
            modifier = contentModifier
                .fillMaxSize()
                .padding(horizontal = BrandSpacing.ScreenHorizontal)
                .verticalScroll(rememberScrollState())
                .padding(top = 12.dp)
                .padding(bottomPadding),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Section),
        ) {
            if (!showBackButton) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "我的",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "同步偏好 · 健康指标 · 账号与关于",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AccountHeroGlassCard(profileName = profileName)
            }

            if (state.healthNeedsAction) {
                StatusBanner(
                    title = state.healthStatusTitle,
                    detail = state.healthStatusDetail,
                    tone = StatusTone.Error,
                    actions = {
                        OutlinedButton(
                            onClick = viewModel::openHealthService,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(L10n.stringFmt(L10n.openHealth, healthName))
                        }
                    },
                )
            }

            if (state.prefsReady) {
                HowFarBackCard(
                    rangeDays = state.rangeDays,
                    onRangeSelected = viewModel::setSyncRangeDays,
                )
                AutoSyncCard(
                    state = state,
                    onAutoSyncChange = viewModel::setAutoSync,
                    onTestBg = viewModel::runBackgroundRefreshTest,
                )
                WhatToSyncCard(
                    enabledMetrics = state.enabledMetrics,
                    onToggle = viewModel::setMetricEnabled,
                )
            } else {
                SettingsGroup(title = L10n.string(L10n.settingsSyncOptionsLoading)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 20.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
            }

            StatusCard(state)

            if (state.showShortcutsHelp) {
                ShortcutsHelpCard()
            }

            AboutCard(
                onOpenDebug = onOpenDebug,
                onOpenHealthData = onOpenHealthData,
            )

            AccountCard(onLogout = viewModel::logout)

            Spacer(Modifier.height(8.dp))
        }
    }

    if (showBackButton) {
        LiquidGlassBackdrop {
            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                containerColor = Color.Transparent,
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                L10n.string(L10n.settingsTitle),
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            titleContentColor = MaterialTheme.colorScheme.onBackground,
                        ),
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                AppIcon(AppIcons.ArrowBack, contentDescription = L10n.string(L10n.back))
                            }
                        },
                    )
                },
            ) { padding ->
                body(Modifier.padding(padding))
            }
        }
    } else {
        body(Modifier.statusBarsPadding())
    }
}

@Composable
private fun AccountHeroGlassCard(profileName: String?) {
    val displayName = profileName?.trim()?.takeIf { it.isNotEmpty() } ?: L10n.string(L10n.homeAccount)
    val initial = displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "M"
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = HealthPalette.Spo2Cyan,
        contentPadding = 16.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(HealthPalette.StepsCoral, HealthPalette.Spo2Cyan),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = initial,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "小米运动健康云端 · 会话已连接",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatusCard(state: SettingsUiState) {
    SettingsGroup(title = L10n.string(L10n.settingsSectionStatus)) {
        StatusRow(label = L10n.string(L10n.settingsLastSync), value = state.lastSyncLabel)
        HorizontalDivider(
            Modifier.padding(start = 14.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        )
        StatusRow(
            label = L10n.string(L10n.settingsLastBackgroundSync),
            value = state.lastBackgroundSyncLabel,
        )
    }
}

@Composable
private fun StatusRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun WhatToSyncCard(
    enabledMetrics: Set<String>,
    onToggle: (String, Boolean) -> Unit,
) {
    SettingsGroup(title = L10n.string(L10n.settingsSectionMetrics)) {
        SyncMetric.entries.forEachIndexed { index, metric ->
            MetricRow(
                metric = metric,
                enabled = metric.key in enabledMetrics,
                onToggle = { on -> onToggle(metric.key, on) },
            )
            if (index < SyncMetric.entries.lastIndex) {
                HorizontalDivider(
                    Modifier.padding(start = 52.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
            }
        }
    }
}

@Composable
private fun HowFarBackCard(rangeDays: Int, onRangeSelected: (Int) -> Unit) {
    val options = listOf(1, 7, 14, 30)
    SettingsGroup(title = L10n.string(L10n.settingsSectionSyncRange)) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
        ) {
            options.forEachIndexed { index, days ->
                val label = if (days == 1) {
                    L10n.string(L10n.settingsRange1Day)
                } else {
                    L10n.stringFmt(L10n.settingsRangeNDays, days)
                }
                SegmentedButton(
                    selected = rangeDays == days,
                    onClick = { onRangeSelected(days) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = options.size,
                    ),
                    label = {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun AutoSyncCard(
    state: SettingsUiState,
    onAutoSyncChange: (Boolean) -> Unit,
    onTestBg: () -> Unit,
) {
    SettingsGroup(title = L10n.string(L10n.settingsSectionAutoSync)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                L10n.string(L10n.settingsBackgroundAutoSync),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).padding(end = 12.dp),
            )
            Switch(
                checked = state.autoSync,
                onCheckedChange = onAutoSyncChange,
            )
        }

        if (state.canTestBgRefresh) {
            HorizontalDivider(
                Modifier.padding(start = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            )
            TextButton(
                onClick = onTestBg,
                enabled = state.autoSync && !state.bgTestRunning,
                modifier = Modifier.padding(horizontal = 6.dp),
            ) {
                if (state.bgTestRunning) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(8.dp))
                }
                Text(L10n.string(L10n.settingsTestBackgroundRefresh))
            }
            state.bgTestStatus?.let { status ->
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun ShortcutsHelpCard() {
    SettingsGroup(title = L10n.string(L10n.settingsSectionShortcuts)) {
        Text(
            L10n.string(L10n.settingsShortcutsHelp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun AccountCard(onLogout: () -> Unit) {
    SettingsGroup(title = L10n.string(L10n.settingsSectionAccount)) {
        TextButton(
            onClick = onLogout,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            AppIcon(
                AppIcons.Logout,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.size(8.dp))
            Text(
                L10n.string(L10n.settingsLogOut),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun AboutCard(
    onOpenDebug: () -> Unit,
    onOpenHealthData: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val version = remember { appVersionLabel() }
    SettingsGroup(title = L10n.string(L10n.settingsSectionAbout)) {
        StatusRow(label = L10n.string(L10n.settingsVersion), value = version)
        HorizontalDivider(
            Modifier.padding(start = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { uriHandler.openUri(CREDIT_URL) }
                .padding(horizontal = 16.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                L10n.string(L10n.settingsCredit),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                L10n.string(L10n.settingsCreditName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        HorizontalDivider(
            Modifier.padding(start = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        )
        AboutNavRow(
            title = "开发者链路诊断 (Debug)",
            subtitle = "原始云端 JSON · 步数去重流水线 · 幂等测试与导出",
            accentColor = HealthPalette.SleepIndigo,
            icon = AppIcons.Tune,
            onClick = onOpenDebug,
        )
        HorizontalDivider(
            Modifier.padding(start = 52.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        )
        AboutNavRow(
            title = "多阶段原始数据对照",
            subtitle = "小米云端读取 / 转换聚合 / Health Connect 回读",
            accentColor = HealthPalette.Spo2Cyan,
            icon = AppIcons.MonitorHeart,
            onClick = onOpenHealthData,
        )
    }
}

@Composable
private fun AboutNavRow(
    title: String,
    subtitle: String,
    accentColor: Color,
    icon: org.jetbrains.compose.resources.DrawableResource,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassMetricBadge(icon = icon, color = accentColor, size = 32.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        AppIcon(
            icon = AppIcons.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp),
        )
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 22.dp,
            contentPadding = 0.dp,
        ) {
            Column {
                content()
            }
        }
    }
}

@Composable
private fun MetricRow(metric: SyncMetric, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    val accent = when (metric.key) {
        "steps" -> HealthPalette.StepsCoral
        "active_calories" -> HealthPalette.CaloriesAmber
        "distance" -> HealthPalette.DistanceMint
        "sleep" -> HealthPalette.SleepIndigo
        "heart_rate", "resting_heart_rate" -> HealthPalette.HeartRose
        "spo2" -> HealthPalette.Spo2Cyan
        "weight" -> HealthPalette.WeightViolet
        "workouts" -> HealthPalette.HubEmerald
        else -> MaterialTheme.colorScheme.primary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(
            AppIcons.forMetric(metric.key),
            contentDescription = null,
            tint = if (enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Text(
            L10n.metric(metric.key),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = enabled, onCheckedChange = onToggle)
    }
}
