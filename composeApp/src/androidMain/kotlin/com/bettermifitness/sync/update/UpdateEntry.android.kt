package com.bettermifitness.sync.update

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bettermifitness.sync.shared.R
import com.bettermifitness.sync.ui.components.GlassPair
import com.bettermifitness.sync.ui.components.HealthPalette
import com.bettermifitness.sync.ui.components.LiquidGlassCard
import com.bettermifitness.sync.ui.icons.AppIcon
import com.bettermifitness.sync.ui.icons.AppIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal actual fun UpdateEntry(compact: Boolean) {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    if (activity.packageName.endsWith(".debug")) return
    val updates: HubUpdates = viewModel(
        viewModelStoreOwner = activity,
        factory = ViewModelProvider.AndroidViewModelFactory.getInstance(activity.application),
    )
    val state by updates.state.collectAsState()
    var show by rememberSaveable { mutableStateOf(false) }
    val open = {
        show = true
        if (state.step in listOf(UpdateStep.Idle, UpdateStep.Current, UpdateStep.Failed)) updates.check()
    }
    val label = stringResource(R.string.hub_update_check)
    if (compact) {
        TextButton(onClick = open, modifier = Modifier.padding(top = 8.dp)) {
            Text("$label · ${updates.version}")
        }
    } else {
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            accentColor = HealthPalette.HubEmerald,
            contentPadding = 16.dp,
            onClick = open,
        ) {
            GlassPair {
                Column(Modifier.padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        stringResource(R.string.hub_update_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        stringResource(R.string.hub_update_current, updates.version),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    AppIcon(AppIcons.ChevronRight, contentDescription = null)
                }
            }
        }
    }
    if (show) UpdateDialog(updates, state) { show = false }
}

@Composable
private fun UpdateDialog(updates: HubUpdates, state: UpdateState, close: () -> Unit) {
    val activity = LocalActivity.current ?: return
    val scope = rememberCoroutineScope()
    fun install() {
        scope.launch {
            try {
                val intent: Intent = updates.prepareInstall() ?: return@launch
                if (!activity.isFinishing && !activity.isDestroyed) activity.startActivity(intent)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                updates.installProblem(UpdateProblem.Installer)
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (updates.hasInstallAccess()) install() else updates.installProblem(UpdateProblem.InstallAccess)
    }
    val downloading = state.step == UpdateStep.Downloading
    val checking = state.step == UpdateStep.Checking
    val verifying = state.step == UpdateStep.Verifying
    val dismiss = {
        if (checking || downloading) updates.cancel()
        if (!verifying) close()
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.hub_update_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.hub_update_current, updates.version))
                when (state.step) {
                    UpdateStep.Idle, UpdateStep.Checking -> {
                        Text(stringResource(R.string.hub_update_checking))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    UpdateStep.Current -> Text(stringResource(R.string.hub_update_latest))
                    UpdateStep.Available -> state.release?.let { release ->
                        Text(stringResource(R.string.hub_update_available, release.version), fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.hub_update_size, "%.1f".format(release.bytes / 1_000_000.0)))
                        val notes = release.notes.lineSequence().joinToString("\n") { it.trimStart('#', ' ') }
                        if (notes.isNotBlank()) Text(notes.replace("`", ""))
                    }
                    UpdateStep.Downloading -> {
                        Text(stringResource(R.string.hub_update_progress, state.percent))
                        LinearProgressIndicator(
                            progress = { state.percent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    UpdateStep.Verifying -> {
                        Text(stringResource(R.string.hub_update_verify))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    UpdateStep.Ready -> {
                        Text(stringResource(R.string.hub_update_verified) + " · " + state.release?.version)
                        Text(stringResource(R.string.hub_update_explain))
                    }
                    UpdateStep.Failed -> Unit
                }
                state.problem?.let { problem ->
                    val reason = when (problem) {
                        UpdateProblem.RateLimit -> R.string.hub_update_rate
                        UpdateProblem.Network -> R.string.hub_update_network
                        UpdateProblem.InvalidRelease -> R.string.hub_update_invalid
                        UpdateProblem.InvalidFile -> R.string.hub_update_bad_apk
                        UpdateProblem.Download -> R.string.hub_update_download_error
                        UpdateProblem.InstallAccess -> R.string.hub_update_access
                        UpdateProblem.Installer -> R.string.hub_update_installer
                    }
                    Text(stringResource(reason), color = MaterialTheme.colorScheme.error)
                }
                Text(
                    stringResource(R.string.hub_update_source),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            when (state.step) {
                UpdateStep.Current -> TextButton(onClick = close) { Text(stringResource(R.string.hub_update_ok)) }
                UpdateStep.Available -> TextButton(onClick = updates::download) {
                    Text(stringResource(R.string.hub_update_download))
                }
                UpdateStep.Failed -> TextButton(onClick = updates::check) { Text(stringResource(R.string.hub_update_retry)) }
                UpdateStep.Ready -> TextButton(onClick = {
                    try {
                        if (updates.hasInstallAccess()) install() else permission.launch(updates.installAccessIntent())
                    } catch (_: Exception) {
                        updates.installProblem(UpdateProblem.Installer)
                    }
                }) { Text(stringResource(R.string.hub_update_install)) }
                else -> Unit
            }
        },
        dismissButton = {
            if (!verifying && state.step != UpdateStep.Current) {
                TextButton(onClick = dismiss) {
                    Text(stringResource(when {
                        downloading -> R.string.hub_update_cancel
                        checking || state.step == UpdateStep.Failed -> R.string.hub_update_close
                        else -> R.string.hub_update_later
                    }))
                }
            }
        },
    )
}
