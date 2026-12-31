package com.bettermifitness.sync.hub

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/** The grant is for one read-only endpoint. No file, database or general health URI is shared. */
private const val TRAINING_APP = "com.laiyingde.training"
private const val TRAINING_CERT = "4136478cf1cab2f03bd8b15f4fdbf6053c467bafae61e92caa5abc4de5b16c86"
private val trainingDigest = TRAINING_CERT.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
private fun Context.isTrainingApp(caller: String?) =
    caller == TRAINING_APP && packageManager.hasSigningCertificate(
        TRAINING_APP, trainingDigest, PackageManager.CERT_INPUT_SHA256,
    )

private fun Context.workoutUri() = Uri.parse("content://$packageName.workout/v1/heart-rate")

/** Launched for result by an explicit tap on the workout HR setting in the signed training app. */
class GrantWorkoutHeartRateActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isTrainingApp(callingPackage)) {
            val grant = Intent().setData(workoutUri()).addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
            )
            setResult(RESULT_OK, grant)
        }
        finish()
    }
}

/** Private provider. Both a URI grant and the expected signed caller are required. */
class WorkoutHeartRateProvider : ContentProvider() {
    private val store by lazy { AndroidHubLocalStore(requireNotNull(context)) }
    override fun onCreate() = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val app = requireNotNull(context)
        if (uri != app.workoutUri() || !app.isTrainingApp(callingPackage)) throw SecurityException()
        require(selection == null && sortOrder == null && projection == null && selectionArgs?.size == 2)
        val args = requireNotNull(selectionArgs)
        val from = args[0].toLong()
        val to = args[1].toLong()
        require(from > 0 && to > from && to - from <= 86_400 && to <= 253402214399L)

        // Records are stored under their start date, including sessions crossing midnight.
        val zone = ZoneId.of("Asia/Shanghai")
        val first = Instant.ofEpochSecond(from).atZone(zone).toLocalDate().minusDays(1)
        val last = Instant.ofEpochSecond(to).atZone(zone).toLocalDate()
        val days = runBlocking(Dispatchers.IO) { store.loadDays(first.toString(), last.toString()) }
        val rows = MatrixCursor(arrayOf("startEpochSec", "bpm"))
        for (day in days) for (record in day.miWorkouts) {
            if (record.startEpochSec >= to || record.endEpochSec <= from) continue
            val left = maxOf(from, record.startEpochSec)
            val right = minOf(to, record.endEpochSec)
            for (run in record.heartRateRuns.orEmpty()) {
                if (run.startEpochSec !in record.startEpochSec..right) continue
                val a = maxOf(left - run.startEpochSec, 0L)
                val b = minOf(right - run.startEpochSec, run.bpm.lastIndex.toLong())
                if (a > b) continue
                val readings = ByteArray((b - a + 1).toInt()) { i ->
                    run.bpm[a.toInt() + i].takeIf { it in 25..240 }?.toByte() ?: 0
                }
                rows.addRow(arrayOf(run.startEpochSec + a, readings))
            }
        }
        return rows
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
}
