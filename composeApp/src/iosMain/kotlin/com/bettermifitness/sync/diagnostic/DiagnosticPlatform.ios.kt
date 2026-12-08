package com.bettermifitness.sync.diagnostic

import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

actual object DiagnosticPlatform {
    actual fun isDebugBuild(): Boolean = false
    actual fun appPackageName(): String = "com.bettermifitness.sync.ios"
    actual fun localTimeZoneId(): String = TimeZone.currentSystemDefault().id

    actual fun currentLocalDate(): String =
        Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date.toString()

    actual fun shiftLocalDate(dateStr: String, deltaDays: Int): String = try {
        LocalDate.parse(dateStr).plus(deltaDays, DateTimeUnit.DAY).toString()
    } catch (_: Exception) {
        currentLocalDate()
    }

    actual fun localDateRangeToEpochSeconds(fromDate: String, toDate: String): Pair<Long, Long> {
        val tz = TimeZone.currentSystemDefault()
        val s = try {
            LocalDate.parse(fromDate)
        } catch (_: Exception) {
            LocalDate.parse(currentLocalDate())
        }
        val e = try {
            LocalDate.parse(toDate)
        } catch (_: Exception) {
            s
        }
        val start = minOf(s, e)
        val end = maxOf(s, e)
        return start.atStartOfDayIn(tz).epochSeconds to
            end.plus(1, DateTimeUnit.DAY).atStartOfDayIn(tz).epochSeconds
    }

    actual fun formatEpochLocal(epochSec: Long): String = try {
        val dt = Instant.fromEpochSeconds(epochSec).toLocalDateTime(TimeZone.currentSystemDefault())
        "${dt.date} ${dt.hour.toString().padStart(2, '0')}:${dt.minute.toString().padStart(2, '0')}:${dt.second.toString().padStart(2, '0')}"
    } catch (_: Exception) {
        epochSec.toString()
    }

    actual fun formatEpochTimeOnly(epochSec: Long): String = try {
        val dt = Instant.fromEpochSeconds(epochSec).toLocalDateTime(TimeZone.currentSystemDefault())
        "${dt.hour.toString().padStart(2, '0')}:${dt.minute.toString().padStart(2, '0')}:${dt.second.toString().padStart(2, '0')}"
    } catch (_: Exception) {
        epochSec.toString()
    }

    actual fun formatEpochIsoUtc(epochSec: Long): String =
        Instant.fromEpochSeconds(epochSec).toString()

    actual fun epochToLocalDate(epochSec: Long): String = try {
        Instant.fromEpochSeconds(epochSec).toLocalDateTime(TimeZone.currentSystemDefault()).date.toString()
    } catch (_: Exception) {
        ""
    }

    actual fun log(event: String, fields: Map<String, Any?>) {
        println("BMFS_DIAG [$event] $fields")
    }

    actual fun writeExportJson(fileName: String, content: String): DiagnosticExportResult =
        DiagnosticExportResult(success = false, error = "File export is Android-only")

    actual fun shareExportFile(filePath: String): Boolean = false

    actual fun copyToClipboard(label: String, text: String) = Unit
}
