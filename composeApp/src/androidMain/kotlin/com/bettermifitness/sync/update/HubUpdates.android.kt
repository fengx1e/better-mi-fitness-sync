package com.bettermifitness.sync.update

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal enum class UpdateStep { Idle, Checking, Current, Available, Downloading, Verifying, Ready, Failed }
internal enum class UpdateProblem { Network, RateLimit, InvalidRelease, InvalidFile, InstallAccess, Installer, Download }

internal data class UpdateState(
    val step: UpdateStep = UpdateStep.Idle,
    val release: HubRelease? = null,
    val percent: Int = 0,
    val problem: UpdateProblem? = null,
)

/** Activity-scoped so switching tabs, rotating or visiting the system settings keeps progress. */
internal class HubUpdates(private val app: Application) : AndroidViewModel(app) {
    private val mutableState = MutableStateFlow(UpdateState())
    val state = mutableState.asStateFlow()
    private var work: Job? = null
    private val files = Mutex()

    @Suppress("DEPRECATION")
    private val installed = app.packageManager.getPackageInfo(app.packageName, 0)
    val version: String = installed.versionName.orEmpty()

    fun check() {
        runTask(UpdateState(UpdateStep.Checking)) {
            val release = withTimeout(35_000L) {
                withContext(Dispatchers.IO) { findUpdate(installed.longVersionCode) }
            }
            mutableState.value = if (release == null) UpdateState(UpdateStep.Current)
            else UpdateState(UpdateStep.Available, release)
        }
    }

    fun download() {
        val release = state.value.release ?: return
        val start = UpdateState(UpdateStep.Downloading, release)
        runTask(start) {
            withTimeout(20 * 60_000L) {
                files.withLock {
                    withContext(Dispatchers.IO) {
                        var last = -1
                        app.downloadRelease(release) { percent ->
                            ensureActive()
                            if (percent != last) {
                                mutableState.compareAndSet(start.copy(percent = last.coerceAtLeast(0)), start.copy(percent = percent))
                                last = percent
                            }
                        }
                    }
                    mutableState.value = UpdateState(UpdateStep.Verifying, release)
                    withContext(Dispatchers.IO) { app.verifiedPackage(release) }
                }
            }
            mutableState.value = UpdateState(UpdateStep.Ready, release)
        }
    }

    fun cancel() {
        work?.cancel()
        work = null
        val release = state.value.release
        mutableState.value = if (release == null) UpdateState() else UpdateState(UpdateStep.Available, release)
    }

    private fun runTask(initial: UpdateState, block: suspend () -> Unit) {
        if (work?.isActive == true) return
        mutableState.value = initial
        work = viewModelScope.launch {
            try {
                block()
            } catch (e: TimeoutCancellationException) {
                ensureActive()
                fail(initial, UpdateProblem.Network)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                val reason = when {
                    e is ReleaseHttpError && e.status in setOf(403, 429) -> UpdateProblem.RateLimit
                    e is IllegalArgumentException && initial.release != null -> UpdateProblem.InvalidFile
                    e is IllegalArgumentException -> UpdateProblem.InvalidRelease
                    initial.release != null -> UpdateProblem.Download
                    else -> UpdateProblem.Network
                }
                fail(initial, reason)
            }
        }
    }

    private fun fail(initial: UpdateState, problem: UpdateProblem) {
        mutableState.value = initial.copy(step = UpdateStep.Failed, problem = problem)
    }

    fun installAccessIntent() = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
    fun hasInstallAccess() = app.packageManager.canRequestPackageInstalls()
    fun installProblem(reason: UpdateProblem) {
        val now = state.value
        if (now.step == UpdateStep.Ready) mutableState.value = now.copy(problem = reason)
    }

    /** Called by the foreground composable only, never by a worker or a background check. */
    suspend fun prepareInstall(): Intent? {
        val before = state.value
        if (before.step != UpdateStep.Ready) return null
        val release = before.release ?: return null
        val verifying = UpdateState(UpdateStep.Verifying, release)
        mutableState.value = verifying
        try {
            val file = withContext(Dispatchers.IO) { files.withLock { app.verifiedPackage(release) } }
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
            return Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            fail(before, UpdateProblem.InvalidFile)
            return null
        } finally {
            mutableState.compareAndSet(verifying, before.copy(problem = null))
        }
    }
}
