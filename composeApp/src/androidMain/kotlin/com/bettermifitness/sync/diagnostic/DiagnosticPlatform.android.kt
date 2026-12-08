package com.bettermifitness.sync.diagnostic

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.core.content.FileProvider
import com.bettermifitness.sync.di.androidAppContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

actual object DiagnosticPlatform {
    private const val TAG = "BMFS_DIAG"
    private val localDateTimeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val timeOnlyFmt = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val blockedKeys = listOf("token", "cookie", "password", "passwd", "secret", "ssecurity", "auth")

    actual fun isDebugBuild(): Boolean = try {
        val ctx = androidAppContext()
        (ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 ||
            ctx.packageName.endsWith(".debug")
    } catch (_: Exception) {
        false
    }

    actual fun appPackageName(): String = try {
        androidAppContext().packageName
    } catch (_: Exception) {
        "com.bettermifitness.sync"
    }

    actual fun localTimeZoneId(): String = ZoneId.systemDefault().id

    actual fun currentLocalDate(): String = LocalDate.now(ZoneId.systemDefault()).toString()

    actual fun shiftLocalDate(dateStr: String, deltaDays: Int): String = try {
        LocalDate.parse(dateStr).plusDays(deltaDays.toLong()).toString()
    } catch (_: Exception) {
        LocalDate.now(ZoneId.systemDefault()).plusDays(deltaDays.toLong()).toString()
    }

    actual fun localDateRangeToEpochSeconds(fromDate: String, toDate: String): Pair<Long, Long> {
        val zone = ZoneId.systemDefault()
        val startLocal = try {
            LocalDate.parse(fromDate)
        } catch (_: Exception) {
            LocalDate.now(zone)
        }
        val endLocal = try {
            LocalDate.parse(toDate)
        } catch (_: Exception) {
            startLocal
        }
        val orderedStart = if (endLocal.isBefore(startLocal)) endLocal else startLocal
        val orderedEnd = if (endLocal.isBefore(startLocal)) startLocal else endLocal
        val startSec = orderedStart.atStartOfDay(zone).toEpochSecond()
        val endSec = orderedEnd.plusDays(1).atStartOfDay(zone).toEpochSecond()
        return startSec to endSec
    }

    actual fun formatEpochLocal(epochSec: Long): String = try {
        Instant.ofEpochSecond(epochSec).atZone(ZoneId.systemDefault()).format(localDateTimeFmt)
    } catch (_: Exception) {
        epochSec.toString()
    }

    actual fun formatEpochTimeOnly(epochSec: Long): String = try {
        Instant.ofEpochSecond(epochSec).atZone(ZoneId.systemDefault()).format(timeOnlyFmt)
    } catch (_: Exception) {
        epochSec.toString()
    }

    actual fun formatEpochIsoUtc(epochSec: Long): String = try {
        Instant.ofEpochSecond(epochSec).toString()
    } catch (_: Exception) {
        epochSec.toString()
    }

    actual fun epochToLocalDate(epochSec: Long): String = try {
        Instant.ofEpochSecond(epochSec).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    } catch (_: Exception) {
        ""
    }

    actual fun log(event: String, fields: Map<String, Any?>) {
        val sanitized = fields.entries
            .filterNot { (k, _) ->
                val lower = k.lowercase()
                blockedKeys.any { lower.contains(it) }
            }
            .joinToString(" ") { (k, v) -> "$k=${v.toString().replace('\n', ' ').take(400)}" }
        val line = if (sanitized.isEmpty()) "[$event]" else "[$event] $sanitized"
        try {
            Log.i(TAG, line)
        } catch (_: Exception) {
            // Host JVM unit tests have stubbed android.util.Log.
            println("$TAG: $line")
        }
    }

    actual fun writeExportJson(fileName: String, content: String): DiagnosticExportResult {
        return try {
            val ctx = androidAppContext()
            val dir = ctx.getExternalFilesDir("exports")
                ?: File(ctx.filesDir, "exports")
            if (!dir.exists()) dir.mkdirs()
            val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val file = File(dir, safeName)
            file.writeText(content, Charsets.UTF_8)
            log(
                "EXPORT_JSON",
                mapOf(
                    "file" to file.absolutePath,
                    "bytes" to content.toByteArray(Charsets.UTF_8).size,
                ),
            )
            DiagnosticExportResult(success = true, filePath = file.absolutePath)
        } catch (e: Exception) {
            DiagnosticExportResult(success = false, error = e.message ?: "Export failed")
        }
    }

    actual fun shareExportFile(filePath: String): Boolean {
        return try {
            val ctx = androidAppContext()
            val file = File(filePath)
            if (!file.exists()) return false
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, "Share Diagnostic JSON").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    actual fun copyToClipboard(label: String, text: String) {
        try {
            val ctx = androidAppContext()
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
        } catch (_: Exception) {
            // Ignore in host tests
        }
    }
}
