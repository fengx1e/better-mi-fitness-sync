package com.bettermifitness.sync.hub

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Local SQLite Source-of-Truth database for Personal Sports & Health Data Hub.
 * Stores Beijing-time Mi Fitness daily records (including minute-level HR) and
 * imported Gangji (来硬的 v2) workouts, body composition measurements, plans & schedule.
 */
class AndroidHubLocalStore(context: Context) : HubLocalStore {
    private val dbHelper = HubDbHelper(context.applicationContext)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override suspend fun upsertDays(days: List<HubDayRecord>) = withContext(Dispatchers.IO) {
        if (days.isEmpty()) return@withContext
        val db = dbHelper.writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            for (day in days) {
                val cv = ContentValues().apply {
                    put("date", day.date)
                    put("steps", day.steps)
                    put("hr_samples_count", day.heartRate?.samples?.size ?: 0)
                    put("payload_json", json.encodeToString(day))
                    put("updated_at", now)
                }
                db.insertWithOnConflict("health_days", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override suspend fun loadDays(fromDate: String?, toDate: String?): List<HubDayRecord> = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (!fromDate.isNullOrBlank()) {
            clauses += "date >= ?"
            args += fromDate
        }
        if (!toDate.isNullOrBlank()) {
            clauses += "date <= ?"
            args += toDate
        }
        val where = if (clauses.isEmpty()) null else clauses.joinToString(" AND ")
        val out = mutableListOf<HubDayRecord>()
        db.query(
            "health_days",
            arrayOf("payload_json"),
            where,
            if (args.isEmpty()) null else args.toTypedArray(),
            null,
            null,
            "date ASC",
        ).use { c ->
            while (c.moveToNext()) {
                try {
                    out += json.decodeFromString<HubDayRecord>(c.getString(0))
                } catch (_: Exception) {
                    // Skip corrupted row rather than breaking the whole read
                }
            }
        }
        out
    }

    override suspend fun upsertWorkouts(workouts: List<HubFitnessWorkout>) = withContext(Dispatchers.IO) {
        if (workouts.isEmpty()) return@withContext
        val db = dbHelper.writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            for (w in workouts) {
                val cv = ContentValues().apply {
                    put("id", w.id)
                    put("source", w.source)
                    put("date", w.date)
                    put("started_at_sec", w.startedAtSec)
                    put("payload_json", json.encodeToString(w))
                    put("updated_at", now)
                }
                db.insertWithOnConflict("fitness_workouts", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override suspend fun loadWorkouts(limit: Int): List<HubFitnessWorkout> = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        val out = mutableListOf<HubFitnessWorkout>()
        db.query(
            "fitness_workouts",
            arrayOf("payload_json"),
            null,
            null,
            null,
            null,
            "started_at_sec DESC",
            limit.coerceAtLeast(1).toString(),
        ).use { c ->
            while (c.moveToNext()) {
                try {
                    out += json.decodeFromString<HubFitnessWorkout>(c.getString(0))
                } catch (_: Exception) {
                    // Skip malformed row
                }
            }
        }
        out
    }

    override suspend fun saveGangjiMeta(meta: HubGangjiMeta): Unit = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val cv = ContentValues().apply {
            put("key", KEY_GANGJI_META)
            put("value_json", json.encodeToString(meta))
            put("updated_at", System.currentTimeMillis())
        }
        db.insertWithOnConflict("hub_kv", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        Unit
    }

    override suspend fun loadGangjiMeta(): HubGangjiMeta? = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        db.query(
            "hub_kv",
            arrayOf("value_json"),
            "key = ?",
            arrayOf(KEY_GANGJI_META),
            null,
            null,
            null,
            "1",
        ).use { c ->
            if (!c.moveToFirst()) return@withContext null
            try {
                json.decodeFromString<HubGangjiMeta>(c.getString(0))
            } catch (_: Exception) {
                null
            }
        }
    }

    override suspend fun stats(): HubLocalStats = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        var daysCount = 0
        var earliest: String? = null
        var latest: String? = null
        var totalHr = 0
        db.rawQuery(
            "SELECT COUNT(*), MIN(date), MAX(date), COALESCE(SUM(hr_samples_count), 0) FROM health_days",
            null,
        ).use { c ->
            if (c.moveToFirst()) {
                daysCount = c.getInt(0)
                earliest = if (c.isNull(1)) null else c.getString(1)
                latest = if (c.isNull(2)) null else c.getString(2)
                totalHr = c.getInt(3)
            }
        }
        var workoutsCount = 0
        db.rawQuery("SELECT COUNT(*) FROM fitness_workouts", null).use { c ->
            if (c.moveToFirst()) workoutsCount = c.getInt(0)
        }
        val meta = loadGangjiMeta()
        HubLocalStats(
            healthDaysCount = daysCount,
            earliestDate = earliest,
            latestDate = latest,
            totalHrSamples = totalHr,
            fitnessWorkoutsCount = workoutsCount,
            bodyMeasurementsCount = meta?.bodyMeasurements?.size ?: 0,
            plansCount = meta?.plans?.size ?: 0,
            activeGymName = meta?.activeGymName,
        )
    }

    override suspend fun clearAll() = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            db.delete("health_days", null, null)
            db.delete("fitness_workouts", null, null)
            db.delete("hub_kv", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private class HubDbHelper(context: Context) : SQLiteOpenHelper(context, "mi_health_hub.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE health_days (" +
                    "date TEXT PRIMARY KEY, " +
                    "steps INTEGER, " +
                    "hr_samples_count INTEGER NOT NULL DEFAULT 0, " +
                    "payload_json TEXT NOT NULL, " +
                    "updated_at INTEGER NOT NULL)",
            )
            db.execSQL(
                "CREATE TABLE fitness_workouts (" +
                    "id TEXT PRIMARY KEY, " +
                    "source TEXT NOT NULL, " +
                    "date TEXT NOT NULL, " +
                    "started_at_sec INTEGER NOT NULL, " +
                    "payload_json TEXT NOT NULL, " +
                    "updated_at INTEGER NOT NULL)",
            )
            db.execSQL("CREATE INDEX idx_fitness_workouts_start ON fitness_workouts(started_at_sec DESC)")
            createKvTable(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                createKvTable(db)
            }
        }

        private fun createKvTable(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS hub_kv (" +
                    "key TEXT PRIMARY KEY, " +
                    "value_json TEXT NOT NULL, " +
                    "updated_at INTEGER NOT NULL)",
            )
        }
    }

    companion object {
        private const val KEY_GANGJI_META = "gangji_meta_v2"
    }
}
