package com.bettermifitness.sync.ui.sync

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bettermifitness.sync.data.repository.SyncState
import com.bettermifitness.sync.i18n.L10n
import com.bettermifitness.sync.theme.BrandSpacing
import com.bettermifitness.sync.ui.SyncMetric
import com.bettermifitness.sync.ui.components.HealthPalette
import com.bettermifitness.sync.ui.components.LiquidGlassBackdrop
import com.bettermifitness.sync.ui.components.LiquidGlassCard
import com.bettermifitness.sync.ui.components.LiquidGlassPill
import com.bettermifitness.sync.ui.components.LiquidGlassSegmentedTrack
import com.bettermifitness.sync.ui.components.PrimaryButton
import com.bettermifitness.sync.ui.components.StickyCtaBar
import com.bettermifitness.sync.ui.icons.AppIcon
import com.bettermifitness.sync.ui.icons.AppIcons

/**
 * Advanced Sync screen: custom date/range, dry-run toggle, per-metric progress & recent history.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncScreen(viewModel: SyncViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsState()

    val healthName = state.healthServiceName.ifBlank { L10n.string(L10n.healthFallback) }
    val metrics = state.visibleMetrics
    val daysLabel = if (state.rangeDays == 1) L10n.string(L10n.syncLastOneDay) else L10n.stringFmt(L10n.syncLastNDays, state.rangeDays)

    LiquidGlassBackdrop {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = { Text(L10n.string(L10n.syncTitle), fontWeight = FontWeight.SemiBold) },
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
            bottomBar = {
                StickyCtaBar(modifier = Modifier.navigationBarsPadding()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = when {
                                state.isSyncing -> L10n.string(L10n.homeSyncing)
                                state.dryRunMode -> "执行 Dry Run 演练 · 不写入 HC"
                                else -> L10n.string(L10n.syncNow)
                            },
                            onClick = viewModel::startSync,
                            enabled = (state.healthAvailable || state.dryRunMode) && metrics.isNotEmpty() && !state.isSyncing,
                            loading = state.isSyncing,
                            icon = AppIcons.Sync,
                        )
                        if (!state.healthAvailable) {
                            TextButton(
                                onClick = viewModel::openHealthService,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(L10n.textFmt(L10n.syncOpenHealth, healthName))
                            }
                        }
                    }
                }
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = BrandSpacing.ScreenHorizontal)
                    .padding(top = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Dry Run + Custom Date Range Control Card
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentColor = if (state.dryRunMode) HealthPalette.CaloriesAmber else HealthPalette.StepsCoral,
                    contentPadding = 16.dp,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Dry Run 演练模式", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (state.dryRunMode) "仅读取与解析转换，不写入 Health Connect" else "关闭状态将正常写入 Health Connect",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = state.dryRunMode,
                                onCheckedChange = viewModel::setDryRun,
                                enabled = !state.isSyncing,
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        LiquidGlassSegmentedTrack(
                            options = SyncRangeMode.entries,
                            selected = state.rangeMode,
                            labelFor = { it.label },
                            onSelect = { viewModel.setRangeMode(it) },
                        )

                        when (state.rangeMode) {
                            SyncRangeMode.ROLLING_DAYS -> {
                                Text(
                                    daysLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            SyncRangeMode.SINGLE_DATE -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OutlinedButton(
                                        onClick = { viewModel.shiftFromDate(-1) },
                                        enabled = !state.isSyncing,
                                        shape = RoundedCornerShape(14.dp),
                                    ) {
                                        Text("‹ 前一天")
                                    }
                                    Text(state.fromDate, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    OutlinedButton(
                                        onClick = { viewModel.shiftFromDate(1) },
                                        enabled = !state.isSyncing,
                                        shape = RoundedCornerShape(14.dp),
                                    ) {
                                        Text("后一天 ›")
                                    }
                                }
                            }
                            SyncRangeMode.DATE_RANGE -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OutlinedButton(
                                        onClick = { viewModel.shiftFromDate(-1) },
                                        enabled = !state.isSyncing,
                                        shape = RoundedCornerShape(14.dp),
                                    ) { Text("起 -1") }
                                    Text(
                                        text = "起 ${state.fromDate}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    OutlinedButton(
                                        onClick = { viewModel.shiftFromDate(1) },
                                        enabled = !state.isSyncing,
                                        shape = RoundedCornerShape(14.dp),
                                    ) { Text("起 +1") }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OutlinedButton(
                                        onClick = { viewModel.shiftToDate(-1) },
                                        enabled = !state.isSyncing,
                                        shape = RoundedCornerShape(14.dp),
                                    ) { Text("止 -1") }
                                    Text(
                                        text = "止 ${state.toDate}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    OutlinedButton(
                                        onClick = { viewModel.shiftToDate(1) },
                                        enabled = !state.isSyncing,
                                        shape = RoundedCornerShape(14.dp),
                                    ) { Text("止 +1") }
                                }
                            }
                        }
                    }
                }

                // Quick metric selector pills
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SyncMetric.entries.forEach { metric ->
                        val selected = metric.key in state.enabledMetrics
                        LiquidGlassPill(
                            selected = selected,
                            accentColor = HealthPalette.StepsCoral,
                            onClick = { viewModel.toggleMetric(metric.key, !selected) },
                        ) {
                            Text(
                                text = L10n.metric(metric.key),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) HealthPalette.StepsCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (state.latestFailedMetrics.isNotEmpty() && !state.isSyncing) {
                    OutlinedButton(
                        onClick = viewModel::retryFailedMetrics,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("重试失败指标 · ${state.latestFailedMetrics.joinToString()}")
                    }
                }

                state.permissionError?.let { err ->
                    CompactBanner(err, isError = true)
                }
                state.availabilityHint?.let { hint ->
                    CompactBanner(hint, isError = false)
                }
                if (state.outcomeIsWarning) {
                    state.outcomeMessage?.let { CompactBanner(it, isError = false) }
                }

                if (!state.prefsReady) {
                    LiquidGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 20.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    }
                } else if (metrics.isEmpty()) {
                    Text(
                        if (state.healthAvailable) {
                            L10n.string(L10n.syncNoMetrics)
                        } else {
                            L10n.string(L10n.syncPreparing)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp),
                    )
                } else {
                    LiquidGlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 22.dp, contentPadding = 0.dp) {
                        Column {
                            metrics.forEachIndexed { index, metric ->
                                MetricRow(
                                    metric = metric,
                                    syncState = viewModel.stateFor(state.progress, metric.key),
                                )
                                if (index < metrics.lastIndex) {
                                    HorizontalDivider(
                                        Modifier.padding(start = 52.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    )
                                }
                            }
                        }
                    }
                }

                if (state.recentHistory.isNotEmpty()) {
                    LiquidGlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp, contentPadding = 16.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("最近同步历史", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            state.recentHistory.take(5).forEach { rep ->
                                Text(
                                    "${rep.mode} · ${rep.dateLabel ?: "rolling"} · ${rep.status} · ${rep.durationMs}ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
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

@Composable
private fun CompactBanner(text: String, isError: Boolean) {
    val color = if (isError) MaterialTheme.colorScheme.error else HealthPalette.CaloriesAmber
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        accentColor = color,
        contentPadding = 14.dp,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = color,
        )
    }
}

@Composable
private fun MetricRow(metric: SyncMetric, syncState: SyncState) {
    val (label, color) = when (syncState) {
        is SyncState.InProgress -> L10n.string(L10n.syncStatusSyncing) to MaterialTheme.colorScheme.primary
        is SyncState.Success -> L10n.string(L10n.syncStatusDone) to HealthPalette.HubEmerald
        is SyncState.Error -> L10n.string(L10n.syncStatusFailed) to MaterialTheme.colorScheme.error
        is SyncState.Idle -> L10n.string(L10n.syncStatusWaiting) to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppIcon(
            AppIcons.forMetric(metric.key),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            modifier = Modifier.width(88.dp),
        ) {
            when (syncState) {
                is SyncState.InProgress ->
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                is SyncState.Success ->
                    AppIcon(
                        AppIcons.CheckCircle,
                        null,
                        Modifier.size(16.dp),
                        tint = HealthPalette.HubEmerald,
                    )
                is SyncState.Error ->
                    AppIcon(
                        AppIcons.ErrorOutline,
                        null,
                        Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.error,
                    )
                is SyncState.Idle -> { }
            }
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = color,
                maxLines = 1,
            )
        }
    }
}
