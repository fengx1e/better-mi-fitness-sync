package com.bettermifitness.sync.diagnostic

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord as HcStepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.bettermifitness.sync.health.HealthConnectPermissionBridge
import java.time.Instant
import kotlin.math.roundToLong
import kotlin.reflect.KClass

class AndroidHealthDiagnosticStore(
    private val context: Context,
) : HealthDiagnosticStore {

    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    private fun isAvailable(): Boolean =
        HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    private fun diagnosticReadPermissions(): Set<String> = linkedSetOf(
        HealthPermission.getReadPermission(HcStepsRecord::class),
        HealthPermission.getReadPermission(DistanceRecord::class),
        HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
        HealthPermission.getReadPermission(BasalMetabolicRateRecord::class),
        HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(RestingHeartRateRecord::class),
        HealthPermission.getReadPermission(OxygenSaturationRecord::class),
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(WeightRecord::class),
        HealthPermission.getReadPermission(BodyFatRecord::class),
        HealthPermission.getReadPermission(BloodPressureRecord::class),
        HealthPermission.getReadPermission(BodyTemperatureRecord::class),
        HealthPermission.getReadPermission(Vo2MaxRecord::class),
        HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
    )

    private fun coreWritePermissions(): Set<String> = linkedSetOf(
        HealthPermission.getWritePermission(HcStepsRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class),
        HealthPermission.getWritePermission(ActiveCaloriesBurnedRecord::class),
        HealthPermission.getWritePermission(SleepSessionRecord::class),
        HealthPermission.getWritePermission(HeartRateRecord::class),
        HealthPermission.getWritePermission(RestingHeartRateRecord::class),
        HealthPermission.getWritePermission(OxygenSaturationRecord::class),
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.PERMISSION_WRITE_EXERCISE_ROUTE,
        HealthPermission.getWritePermission(WeightRecord::class),
        HealthPermission.getWritePermission(BodyFatRecord::class),
        HealthPermission.getWritePermission(BloodPressureRecord::class),
        HealthPermission.getWritePermission(BodyTemperatureRecord::class),
        HealthPermission.getWritePermission(Vo2MaxRecord::class),
        HealthPermission.getWritePermission(HeartRateVariabilityRmssdRecord::class),
    )

    override suspend fun missingDiagnosticReadPermissions(): List<String> {
        if (!isAvailable()) return diagnosticReadPermissions().toList()
        return try {
            val granted = client.permissionController.getGrantedPermissions()
            diagnosticReadPermissions().filter { it !in granted }
        } catch (_: Exception) {
            diagnosticReadPermissions().toList()
        }
    }

    override suspend fun requestAllDiagnosticPermissions(): Set<String> {
        val launcher = HealthConnectPermissionBridge.requestPermissions
            ?: return emptySet()
        return try {
            launcher(coreWritePermissions() + diagnosticReadPermissions())
        } catch (_: Exception) {
            emptySet()
        }
    }

    override suspend fun readDayDiagnostics(
        date: String,
        startEpochSec: Long,
        endEpochSec: Long,
    ): HealthConnectDayReadback {
        if (!isAvailable()) {
            return HealthConnectDayReadback(
                date = date,
                startEpochSec = startEpochSec,
                endEpochSec = endEpochSec,
                currentPackageName = context.packageName,
                hcAvailable = false,
            )
        }
        val granted = try {
            client.permissionController.getGrantedPermissions()
        } catch (_: Exception) {
            emptySet()
        }
        val missing = diagnosticReadPermissions().filter { it !in granted }
        val start = Instant.ofEpochSecond(startEpochSec)
        val end = Instant.ofEpochSecond(endEpochSec)
        val range = TimeRangeFilter.between(start, end)
        val metrics = linkedMapOf<String, HcMetricReadback>()

        metrics["steps"] = readSteps(range, granted)
        metrics["distance"] = readDistance(range, granted)
        metrics["active_calories"] = readActiveCalories(range, granted)
        metrics["basal_metabolism"] = readBasalMetabolism(range, granted)
        metrics["total_calories"] = readTotalCalories(range, granted)
        metrics["sleep"] = readSleep(range, granted)
        metrics["heart_rate"] = readHeartRate(range, granted)
        metrics["resting_heart_rate"] = readRestingHeartRate(range, granted)
        metrics["spo2"] = readSpO2(range, granted)
        metrics["workouts"] = readWorkouts(range, granted)
        metrics["weight"] = readWeight(range, granted)
        metrics["hrv"] = readHrv(range, granted)

        DiagnosticPlatform.log(
            "HC_READBACK",
            mapOf(
                "date" to date,
                "pkg" to context.packageName,
                "stepsRawSum" to metrics["steps"]?.rawSumValue?.roundToLong(),
                "stepsOfficialAgg" to metrics["steps"]?.officialAggregateValue?.roundToLong(),
                "stepsOrigins" to metrics["steps"]?.byOrigin?.joinToString(",") {
                    "${it.packageName}:raw=${it.rawSumValue?.roundToLong()}/agg=${it.officialAggregateValue?.roundToLong()}/n=${it.recordCount}"
                },
                "missingReadPerms" to missing.size,
            ),
        )

        return HealthConnectDayReadback(
            date = date,
            startEpochSec = startEpochSec,
            endEpochSec = endEpochSec,
            currentPackageName = context.packageName,
            hcAvailable = true,
            missingReadPermissions = missing.map { it.substringAfterLast('.') },
            metrics = metrics,
        )
    }

    private suspend fun readSteps(
        range: TimeRangeFilter,
        granted: Set<String>,
    ): HcMetricReadback {
        val perm = HealthPermission.getReadPermission(HcStepsRecord::class)
        if (perm !in granted) {
            return HcMetricReadback(metricKey = "steps", permissionGranted = false, error = "READ_STEPS not granted")
        }
        return try {
            val raw = readAllRecords(HcStepsRecord::class, range)
            val totalAgg = try {
                client.aggregate(
                    AggregateRequest(
                        metrics = setOf(HcStepsRecord.COUNT_TOTAL),
                        timeRangeFilter = range,
                    ),
                )[HcStepsRecord.COUNT_TOTAL]
            } catch (_: Exception) {
                null
            }

            val views = raw.sortedBy { it.startTime }.map { r ->
                HcReadbackRecord(
                    recordType = "StepsRecord",
                    hcUid = r.metadata.id,
                    clientRecordId = r.metadata.clientRecordId,
                    clientRecordVersion = r.metadata.clientRecordVersion,
                    dataOriginPackage = r.metadata.dataOrigin.packageName,
                    recordingMethod = recordingMethodName(r.metadata.recordingMethod),
                    startEpochSec = r.startTime.epochSecond,
                    endEpochSec = r.endTime.epochSecond,
                    startLocal = DiagnosticPlatform.formatEpochLocal(r.startTime.epochSecond),
                    endLocal = DiagnosticPlatform.formatEpochLocal(r.endTime.epochSecond),
                    zoneOffset = r.startZoneOffset?.toString(),
                    numericValue = r.count.toDouble(),
                    valueSummary = "${r.count} steps",
                )
            }

            val byOrigin = views.groupBy { it.dataOriginPackage }.map { (pkg, list) ->
                val originAgg = try {
                    client.aggregate(
                        AggregateRequest(
                            metrics = setOf(HcStepsRecord.COUNT_TOTAL),
                            timeRangeFilter = range,
                            dataOriginFilter = setOf(DataOrigin(pkg)),
                        ),
                    )[HcStepsRecord.COUNT_TOTAL]?.toDouble()
                } catch (_: Exception) {
                    null
                }
                HcOriginBreakdown(
                    packageName = pkg,
                    recordCount = list.size,
                    rawSumValue = list.sumOf { it.numericValue ?: 0.0 },
                    officialAggregateValue = originAgg,
                    valueUnit = "steps",
                    recordingMethods = list.groupingBy { it.recordingMethod }.eachCount(),
                )
            }.sortedByDescending { it.rawSumValue ?: 0.0 }

            val rawSum = views.sumOf { it.numericValue ?: 0.0 }
            HcMetricReadback(
                metricKey = "steps",
                permissionGranted = true,
                recordCount = views.size,
                rawSumValue = rawSum,
                officialAggregateValue = totalAgg?.toDouble(),
                officialAggregateSummary = totalAgg?.let { "$it steps" } ?: "N/A",
                valueUnit = "steps",
                byOrigin = byOrigin,
                records = views,
            )
        } catch (e: Exception) {
            HcMetricReadback(metricKey = "steps", permissionGranted = true, error = e.message ?: "Read failed")
        }
    }

    private suspend fun readDistance(
        range: TimeRangeFilter,
        granted: Set<String>,
    ): HcMetricReadback {
        val perm = HealthPermission.getReadPermission(DistanceRecord::class)
        if (perm !in granted) {
            return HcMetricReadback(metricKey = "distance", permissionGranted = false, error = "READ_DISTANCE not granted")
        }
        return try {
            val raw = readAllRecords(DistanceRecord::class, range)
            val totalAgg = try {
                client.aggregate(
                    AggregateRequest(setOf(DistanceRecord.DISTANCE_TOTAL), range),
                )[DistanceRecord.DISTANCE_TOTAL]?.inMeters
            } catch (_: Exception) {
                null
            }
            val views = raw.sortedBy { it.startTime }.map { r ->
                val m = r.distance.inMeters
                HcReadbackRecord(
                    recordType = "DistanceRecord",
                    hcUid = r.metadata.id,
                    clientRecordId = r.metadata.clientRecordId,
                    clientRecordVersion = r.metadata.clientRecordVersion,
                    dataOriginPackage = r.metadata.dataOrigin.packageName,
                    recordingMethod = recordingMethodName(r.metadata.recordingMethod),
                    startEpochSec = r.startTime.epochSecond,
                    endEpochSec = r.endTime.epochSecond,
                    startLocal = DiagnosticPlatform.formatEpochLocal(r.startTime.epochSecond),
                    endLocal = DiagnosticPlatform.formatEpochLocal(r.endTime.epochSecond),
                    zoneOffset = r.startZoneOffset?.toString(),
                    numericValue = m,
                    valueSummary = "${DiagnosticAnalyzer.formatDouble1(m)} m",
                )
            }
            HcMetricReadback(
                metricKey = "distance",
                recordCount = views.size,
                rawSumValue = views.sumOf { it.numericValue ?: 0.0 },
                officialAggregateValue = totalAgg,
                officialAggregateSummary = totalAgg?.let { "${DiagnosticAnalyzer.formatDouble1(it)} m" } ?: "N/A",
                valueUnit = "m",
                byOrigin = groupOriginSimple(views, "m"),
                records = views,
            )
        } catch (e: Exception) {
            HcMetricReadback(metricKey = "distance", error = e.message)
        }
    }

    private suspend fun readActiveCalories(
        range: TimeRangeFilter,
        granted: Set<String>,
    ): HcMetricReadback {
        val perm = HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class)
        if (perm !in granted) {
            return HcMetricReadback(metricKey = "active_calories", permissionGranted = false, error = "READ_ACTIVE_CALORIES_BURNED not granted")
        }
        return try {
            val raw = readAllRecords(ActiveCaloriesBurnedRecord::class, range)
            val totalAgg = try {
                client.aggregate(
                    AggregateRequest(setOf(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL), range),
                )[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories
            } catch (_: Exception) {
                null
            }
            val views = raw.sortedBy { it.startTime }.map { r ->
                val kcal = r.energy.inKilocalories
                HcReadbackRecord(
                    recordType = "ActiveCaloriesBurnedRecord",
                    hcUid = r.metadata.id,
                    clientRecordId = r.metadata.clientRecordId,
                    clientRecordVersion = r.metadata.clientRecordVersion,
                    dataOriginPackage = r.metadata.dataOrigin.packageName,
                    recordingMethod = recordingMethodName(r.metadata.recordingMethod),
                    startEpochSec = r.startTime.epochSecond,
                    endEpochSec = r.endTime.epochSecond,
                    startLocal = DiagnosticPlatform.formatEpochLocal(r.startTime.epochSecond),
                    endLocal = DiagnosticPlatform.formatEpochLocal(r.endTime.epochSecond),
                    zoneOffset = r.startZoneOffset?.toString(),
                    numericValue = kcal,
                    valueSummary = "${DiagnosticAnalyzer.formatDouble1(kcal)} kcal",
                )
            }
            HcMetricReadback(
                metricKey = "active_calories",
                recordCount = views.size,
                rawSumValue = views.sumOf { it.numericValue ?: 0.0 },
                officialAggregateValue = totalAgg,
                officialAggregateSummary = totalAgg?.let { "${DiagnosticAnalyzer.formatDouble1(it)} kcal" } ?: "N/A",
                valueUnit = "kcal",
                byOrigin = groupOriginSimple(views, "kcal"),
                records = views,
            )
        } catch (e: Exception) {
            HcMetricReadback(metricKey = "active_calories", error = e.message)
        }
    }

    private suspend fun readBasalMetabolism(
        range: TimeRangeFilter,
        granted: Set<String>,
    ): HcMetricReadback {
        val perm = HealthPermission.getReadPermission(BasalMetabolicRateRecord::class)
        if (perm !in granted) {
            return HcMetricReadback(metricKey = "basal_metabolism", permissionGranted = false, error = "READ_BASAL_METABOLIC_RATE not granted")
        }
        return try {
            val raw = readAllRecords(BasalMetabolicRateRecord::class, range)
            val views = raw.sortedBy { it.time }.map { r ->
                val kcalPerDay = r.basalMetabolicRate.inKilocaloriesPerDay
                HcReadbackRecord(
                    recordType = "BasalMetabolicRateRecord",
                    hcUid = r.metadata.id,
                    clientRecordId = r.metadata.clientRecordId,
                    clientRecordVersion = r.metadata.clientRecordVersion,
                    dataOriginPackage = r.metadata.dataOrigin.packageName,
                    recordingMethod = recordingMethodName(r.metadata.recordingMethod),
                    startEpochSec = r.time.epochSecond,
                    endEpochSec = r.time.epochSecond,
                    startLocal = DiagnosticPlatform.formatEpochLocal(r.time.epochSecond),
                    endLocal = DiagnosticPlatform.formatEpochLocal(r.time.epochSecond),
                    zoneOffset = r.zoneOffset?.toString(),
                    numericValue = kcalPerDay,
                    valueSummary = "${DiagnosticAnalyzer.formatDouble1(kcalPerDay)} kcal/day",
                )
            }
            HcMetricReadback(
                metricKey = "basal_metabolism",
                recordCount = views.size,
                rawSumValue = views.lastOrNull()?.numericValue,
                officialAggregateSummary = views.lastOrNull()?.valueSummary ?: "None",
                valueUnit = "kcal/day",
                byOrigin = groupOriginSimple(views, "kcal/day"),
                records = views,
            )
        } catch (e: Exception) {
            HcMetricReadback(metricKey = "basal_metabolism", error = e.message)
        }
    }

    private suspend fun readTotalCalories(
        range: TimeRangeFilter,
        granted: Set<String>,
    ): HcMetricReadback {
        val perm = HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class)
        if (perm !in granted) {
            return HcMetricReadback(metricKey = "total_calories", permissionGranted = false, error = "READ_TOTAL_CALORIES_BURNED not granted")
        }
        return try {
            val raw = readAllRecords(TotalCaloriesBurnedRecord::class, range)
            val totalAgg = try {
                client.aggregate(
                    AggregateRequest(setOf(TotalCaloriesBurnedRecord.ENERGY_TOTAL), range),
                )[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories
            } catch (_: Exception) {
                null
            }
            val views = raw.sortedBy { it.startTime }.map { r ->
                val kcal = r.energy.inKilocalories
                HcReadbackRecord(
                    recordType = "TotalCaloriesBurnedRecord",
                    hcUid = r.metadata.id,
                    clientRecordId = r.metadata.clientRecordId,
                    clientRecordVersion = r.metadata.clientRecordVersion,
                    dataOriginPackage = r.metadata.dataOrigin.packageName,
                    recordingMethod = recordingMethodName(r.metadata.recordingMethod),
                    startEpochSec = r.startTime.epochSecond,
                    endEpochSec = r.endTime.epochSecond,
                    startLocal = DiagnosticPlatform.formatEpochLocal(r.startTime.epochSecond),
                    endLocal = DiagnosticPlatform.formatEpochLocal(r.endTime.epochSecond),
                    zoneOffset = r.startZoneOffset?.toString(),
                    numericValue = kcal,
                    valueSummary = "${DiagnosticAnalyzer.formatDouble1(kcal)} kcal",
                )
            }
            HcMetricReadback(
                metricKey = "total_calories",
                recordCount = views.size,
                rawSumValue = views.sumOf { it.numericValue ?: 0.0 },
                officialAggregateValue = totalAgg,
                officialAggregateSummary = totalAgg?.let { "${DiagnosticAnalyzer.formatDouble1(it)} kcal" } ?: "N/A",
                valueUnit = "kcal",
                byOrigin = groupOriginSimple(views, "kcal"),
                records = views,
            )
        } catch (e: Exception) {
            HcMetricReadback(metricKey = "total_calories", error = e.message)
        }
    }

    private suspend fun readSleep(
        range: TimeRangeFilter,
        granted: Set<String>,
    ): HcMetricReadback {
        val perm = HealthPermission.getReadPermission(SleepSessionRecord::class)
        if (perm !in granted) {
            return HcMetricReadback(metricKey = "sleep", permissionGranted = false, error = "READ_SLEEP not granted")
        }
        return try {
            val raw = readAllRecords(SleepSessionRecord::class, range)
            val totalDurMin = try {
                client.aggregate(
                    AggregateRequest(setOf(SleepSessionRecord.SLEEP_DURATION_TOTAL), range),
                )[SleepSessionRecord.SLEEP_DURATION_TOTAL]?.toMinutes()
            } catch (_: Exception) {
                null
            }
            val views = raw.sortedBy { it.startTime }.map { r ->
                val durMin = (r.endTime.epochSecond - r.startTime.epochSecond) / 60L
                HcReadbackRecord(
                    recordType = "SleepSessionRecord",
                    hcUid = r.metadata.id,
                    clientRecordId = r.metadata.clientRecordId,
                    clientRecordVersion = r.metadata.clientRecordVersion,
                    dataOriginPackage = r.metadata.dataOrigin.packageName,
                    recordingMethod = recordingMethodName(r.metadata.recordingMethod),
                    startEpochSec = r.startTime.epochSecond,
                    endEpochSec = r.endTime.epochSecond,
                    startLocal = DiagnosticPlatform.formatEpochLocal(r.startTime.epochSecond),
                    endLocal = DiagnosticPlatform.formatEpochLocal(r.endTime.epochSecond),
                    zoneOffset = r.startZoneOffset?.toString(),
                    numericValue = durMin.toDouble(),
                    valueSummary = "${durMin}m (${r.stages.size} stages)",
                )
            }
            HcMetricReadback(
                metricKey = "sleep",
                recordCount = views.size,
                rawSumValue = views.sumOf { it.numericValue ?: 0.0 },
                officialAggregateValue = totalDurMin?.toDouble(),
                officialAggregateSummary = totalDurMin?.let { "${it}m" } ?: "N/A",
                valueUnit = "min",
                byOrigin = groupOriginSimple(views, "min"),
                records = views,
            )
        } catch (e: Exception) {
            HcMetricReadback(metricKey = "sleep", error = e.message)
        }
    }

    private suspend fun readHeartRate(
        range: TimeRangeFilter,
        granted: Set<String>,
    ): HcMetricReadback {
        val perm = HealthPermission.getReadPermission(HeartRateRecord::class)
        if (perm !in granted) {
            return HcMetricReadback(metricKey = "heart_rate", permissionGranted = false, error = "READ_HEART_RATE not granted")
        }
        return try {
            val raw = readAllRecords(HeartRateRecord::class, range)
            val agg = try {
                client.aggregate(
                    AggregateRequest(
                        setOf(HeartRateRecord.BPM_AVG, HeartRateRecord.BPM_MIN, HeartRateRecord.BPM_MAX),
                        range,
                    ),
                )
            } catch (_: Exception) {
                null
            }
            val avg = agg?.get(HeartRateRecord.BPM_AVG)
            val min = agg?.get(HeartRateRecord.BPM_MIN)
            val max = agg?.get(HeartRateRecord.BPM_MAX)
            val views = raw.sortedBy { it.startTime }.map { r ->
                val sampleAvg = if (r.samples.isNotEmpty()) r.samples.map { it.beatsPerMinute }.average() else 0.0
                HcReadbackRecord(
                    recordType = "HeartRateRecord",
                    hcUid = r.metadata.id,
                    clientRecordId = r.metadata.clientRecordId,
                    clientRecordVersion = r.metadata.clientRecordVersion,
                    dataOriginPackage = r.metadata.dataOrigin.packageName,
                    recordingMethod = recordingMethodName(r.metadata.recordingMethod),
                    startEpochSec = r.startTime.epochSecond,
                    endEpochSec = r.endTime.epochSecond,
                    startLocal = DiagnosticPlatform.formatEpochLocal(r.startTime.epochSecond),
                    endLocal = DiagnosticPlatform.formatEpochLocal(r.endTime.epochSecond),
                    zoneOffset = r.startZoneOffset?.toString(),
                    numericValue = r.samples.size.toDouble(),
                    valueSummary = "${r.samples.size} samples (avg ${sampleAvg.roundToLong()} bpm)",
                )
            }
            val totalSamples = raw.sumOf { it.samples.size }
            HcMetricReadback(
                metricKey = "heart_rate",
                recordCount = views.size,
                rawSumValue = totalSamples.toDouble(),
                officialAggregateValue = avg?.toDouble(),
                officialAggregateSummary = if (avg != null) "avg $avg / min $min / max $max bpm ($totalSamples samples)" else "$totalSamples samples",
                valueUnit = "samples",
                byOrigin = groupOriginSimple(views, "samples"),
                records = views.take(100),
            )
        } catch (e: Exception) {
            HcMetricReadback(metricKey = "heart_rate", error = e.message)
        }
    }

    private suspend fun readRestingHeartRate(
        range: TimeRangeFilter,
        granted: Set<String>,
    ): HcMetricReadback {
        val perm = HealthPermission.getReadPermission(RestingHeartRateRecord::class)
        if (perm !in granted) {
            return HcMetricReadback(metricKey = "resting_heart_rate", permissionGranted = false, error = "READ_RESTING_HEART_RATE not granted")
        }
        return try {
            val raw = readAllRecords(RestingHeartRateRecord::class, range)
            val views = raw.sortedBy { it.time }.map { r ->
                HcReadbackRecord(
                    recordType = "RestingHeartRateRecord",
                    hcUid = r.metadata.id,
                    clientRecordId = r.metadata.clientRecordId,
                    clientRecordVersion = r.metadata.clientRecordVersion,
                    dataOriginPackage = r.metadata.dataOrigin.packageName,
                    recordingMethod = recordingMethodName(r.metadata.recordingMethod),
                    startEpochSec = r.time.epochSecond,
                    endEpochSec = r.time.epochSecond,
                    startLocal = DiagnosticPlatform.formatEpochLocal(r.time.epochSecond),
                    endLocal = DiagnosticPlatform.formatEpochLocal(r.time.epochSecond),
                    zoneOffset = r.zoneOffset?.toString(),
                    numericValue = r.beatsPerMinute.toDouble(),
                    valueSummary = "${r.beatsPerMinute} bpm",
                )
            }
            val avg = views.mapNotNull { it.numericValue }.takeIf { it.isNotEmpty() }?.average()
            HcMetricReadback(
                metricKey = "resting_heart_rate",
                recordCount = views.size,
                rawSumValue = avg,
                officialAggregateValue = avg,
                officialAggregateSummary = avg?.let { "${it.roundToLong()} bpm" } ?: "None",
                valueUnit = "bpm",
                byOrigin = groupOriginSimple(views, "bpm"),
                records = views,
            )
        } catch (e: Exception) {
            HcMetricReadback(metricKey = "resting_heart_rate", error = e.message)
        }
    }

    private suspend fun readSpO2(
        range: TimeRangeFilter,
        granted: Set<String>,
    ): HcMetricReadback {
        val perm = HealthPermission.getReadPermission(OxygenSaturationRecord::class)
        if (perm !in granted) {
            return HcMetricReadback(metricKey = "spo2", permissionGranted = false, error = "READ_OXYGEN_SATURATION not granted")
        }
        return try {
            val raw = readAllRecords(OxygenSaturationRecord::class, range)
            val views = raw.sortedBy { it.time }.map { r ->
                val pct = r.percentage.value
                HcReadbackRecord(
                    recordType = "OxygenSaturationRecord",
                    hcUid = r.metadata.id,
                    clientRecordId = r.metadata.clientRecordId,
                    clientRecordVersion = r.metadata.clientRecordVersion,
                    dataOriginPackage = r.metadata.dataOrigin.packageName,
                    recordingMethod = recordingMethodName(r.metadata.recordingMethod),
                    startEpochSec = r.time.epochSecond,
                    endEpochSec = r.time.epochSecond,
                    startLocal = DiagnosticPlatform.formatEpochLocal(r.time.epochSecond),
                    endLocal = DiagnosticPlatform.formatEpochLocal(r.time.epochSecond),
                    zoneOffset = r.zoneOffset?.toString(),
                    numericValue = pct,
                    valueSummary = "${DiagnosticAnalyzer.formatDouble1(pct)}%",
                )
            }
            val avg = views.mapNotNull { it.numericValue }.takeIf { it.isNotEmpty() }?.average()
            HcMetricReadback(
                metricKey = "spo2",
                recordCount = views.size,
                rawSumValue = avg,
                officialAggregateValue = avg,
                officialAggregateSummary = avg?.let { "avg ${DiagnosticAnalyzer.formatDouble1(it)}% (${views.size})" } ?: "None",
                valueUnit = "%",
                byOrigin = groupOriginSimple(views, "%"),
                records = views.take(100),
            )
        } catch (e: Exception) {
            HcMetricReadback(metricKey = "spo2", error = e.message)
        }
    }

    private suspend fun readWorkouts(
        range: TimeRangeFilter,
        granted: Set<String>,
    ): HcMetricReadback {
        val perm = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
        if (perm !in granted) {
            return HcMetricReadback(metricKey = "workouts", permissionGranted = false, error = "READ_EXERCISE not granted")
        }
        return try {
            val raw = readAllRecords(ExerciseSessionRecord::class, range)
            val views = raw.sortedBy { it.startTime }.map { r ->
                val durMin = (r.endTime.epochSecond - r.startTime.epochSecond) / 60L
                HcReadbackRecord(
                    recordType = "ExerciseSessionRecord",
                    hcUid = r.metadata.id,
                    clientRecordId = r.metadata.clientRecordId,
                    clientRecordVersion = r.metadata.clientRecordVersion,
                    dataOriginPackage = r.metadata.dataOrigin.packageName,
                    recordingMethod = recordingMethodName(r.metadata.recordingMethod),
                    startEpochSec = r.startTime.epochSecond,
                    endEpochSec = r.endTime.epochSecond,
                    startLocal = DiagnosticPlatform.formatEpochLocal(r.startTime.epochSecond),
                    endLocal = DiagnosticPlatform.formatEpochLocal(r.endTime.epochSecond),
                    zoneOffset = r.startZoneOffset?.toString(),
                    numericValue = durMin.toDouble(),
                    valueSummary = "${r.title ?: "type=${r.exerciseType}"} · ${durMin}m",
                    extra = r.notes?.take(120),
                )
            }
            HcMetricReadback(
                metricKey = "workouts",
                recordCount = views.size,
                rawSumValue = views.sumOf { it.numericValue ?: 0.0 },
                officialAggregateSummary = "${views.size} sessions (${views.sumOf { it.numericValue?.roundToLong() ?: 0L }}m)",
                valueUnit = "min",
                byOrigin = groupOriginSimple(views, "min"),
                records = views,
            )
        } catch (e: Exception) {
            HcMetricReadback(metricKey = "workouts", error = e.message)
        }
    }

    private suspend fun readWeight(
        range: TimeRangeFilter,
        granted: Set<String>,
    ): HcMetricReadback {
        val perm = HealthPermission.getReadPermission(WeightRecord::class)
        if (perm !in granted) {
            return HcMetricReadback(metricKey = "weight", permissionGranted = false, error = "READ_WEIGHT not granted")
        }
        return try {
            val raw = readAllRecords(WeightRecord::class, range)
            val views = raw.sortedBy { it.time }.map { r ->
                val kg = r.weight.inKilograms
                HcReadbackRecord(
                    recordType = "WeightRecord",
                    hcUid = r.metadata.id,
                    clientRecordId = r.metadata.clientRecordId,
                    clientRecordVersion = r.metadata.clientRecordVersion,
                    dataOriginPackage = r.metadata.dataOrigin.packageName,
                    recordingMethod = recordingMethodName(r.metadata.recordingMethod),
                    startEpochSec = r.time.epochSecond,
                    endEpochSec = r.time.epochSecond,
                    startLocal = DiagnosticPlatform.formatEpochLocal(r.time.epochSecond),
                    endLocal = DiagnosticPlatform.formatEpochLocal(r.time.epochSecond),
                    zoneOffset = r.zoneOffset?.toString(),
                    numericValue = kg,
                    valueSummary = "${DiagnosticAnalyzer.formatDouble1(kg)} kg",
                )
            }
            HcMetricReadback(
                metricKey = "weight",
                recordCount = views.size,
                rawSumValue = views.lastOrNull()?.numericValue,
                officialAggregateSummary = views.lastOrNull()?.valueSummary ?: "None",
                valueUnit = "kg",
                byOrigin = groupOriginSimple(views, "kg"),
                records = views,
            )
        } catch (e: Exception) {
            HcMetricReadback(metricKey = "weight", error = e.message)
        }
    }

    private suspend fun readHrv(
        range: TimeRangeFilter,
        granted: Set<String>,
    ): HcMetricReadback {
        val perm = HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)
        if (perm !in granted) {
            return HcMetricReadback(metricKey = "hrv", permissionGranted = false, error = "READ_HEART_RATE_VARIABILITY not granted")
        }
        return try {
            val raw = readAllRecords(HeartRateVariabilityRmssdRecord::class, range)
            val views = raw.sortedBy { it.time }.map { r ->
                HcReadbackRecord(
                    recordType = "HeartRateVariabilityRmssdRecord",
                    hcUid = r.metadata.id,
                    clientRecordId = r.metadata.clientRecordId,
                    clientRecordVersion = r.metadata.clientRecordVersion,
                    dataOriginPackage = r.metadata.dataOrigin.packageName,
                    recordingMethod = recordingMethodName(r.metadata.recordingMethod),
                    startEpochSec = r.time.epochSecond,
                    endEpochSec = r.time.epochSecond,
                    startLocal = DiagnosticPlatform.formatEpochLocal(r.time.epochSecond),
                    endLocal = DiagnosticPlatform.formatEpochLocal(r.time.epochSecond),
                    zoneOffset = r.zoneOffset?.toString(),
                    numericValue = r.heartRateVariabilityMillis,
                    valueSummary = "${DiagnosticAnalyzer.formatDouble1(r.heartRateVariabilityMillis)} ms",
                )
            }
            HcMetricReadback(
                metricKey = "hrv",
                recordCount = views.size,
                rawSumValue = views.lastOrNull()?.numericValue,
                officialAggregateSummary = views.lastOrNull()?.valueSummary ?: "None",
                valueUnit = "ms",
                byOrigin = groupOriginSimple(views, "ms"),
                records = views,
            )
        } catch (e: Exception) {
            HcMetricReadback(metricKey = "hrv", error = e.message)
        }
    }

    override suspend fun deleteSelfRecordsForRange(
        metricKeys: Set<String>,
        startEpochSec: Long,
        endEpochSec: Long,
    ): SelfDeleteResult {
        if (!isAvailable()) {
            return SelfDeleteResult(false, 0, context.packageName, "Health Connect unavailable")
        }
        val selfPkg = context.packageName
        val range = TimeRangeFilter.between(
            Instant.ofEpochSecond(startEpochSec),
            Instant.ofEpochSecond(endEpochSec),
        )
        var totalDeleted = 0
        val errors = mutableListOf<String>()

        suspend fun <T : Record> deleteSelfType(clazz: KClass<T>) {
            try {
                val ownIds = readAllRecords(clazz, range)
                    .filter { it.metadata.dataOrigin.packageName == selfPkg }
                    .map { it.metadata.id }
                if (ownIds.isNotEmpty()) {
                    ownIds.chunked(100).forEach { chunk ->
                        client.deleteRecords(clazz, recordIdsList = chunk, clientRecordIdsList = emptyList())
                    }
                    totalDeleted += ownIds.size
                }
            } catch (e: Exception) {
                errors += "${clazz.simpleName}: ${e.message}"
            }
        }

        if ("steps" in metricKeys) deleteSelfType(HcStepsRecord::class)
        if ("distance" in metricKeys) deleteSelfType(DistanceRecord::class)
        if ("active_calories" in metricKeys) deleteSelfType(ActiveCaloriesBurnedRecord::class)
        if ("sleep" in metricKeys) deleteSelfType(SleepSessionRecord::class)
        if ("heart_rate" in metricKeys) deleteSelfType(HeartRateRecord::class)
        if ("resting_heart_rate" in metricKeys) deleteSelfType(RestingHeartRateRecord::class)
        if ("spo2" in metricKeys) deleteSelfType(OxygenSaturationRecord::class)
        if ("workouts" in metricKeys) deleteSelfType(ExerciseSessionRecord::class)
        if ("weight" in metricKeys) {
            deleteSelfType(WeightRecord::class)
            deleteSelfType(BodyFatRecord::class)
        }
        if ("hrv" in metricKeys) deleteSelfType(HeartRateVariabilityRmssdRecord::class)

        DiagnosticPlatform.log(
            "HC_SELF_DELETE",
            mapOf(
                "pkg" to selfPkg,
                "deleted" to totalDeleted,
                "metrics" to metricKeys.joinToString(","),
                "errors" to errors.joinToString("; "),
            ),
        )

        return SelfDeleteResult(
            success = errors.isEmpty(),
            deletedCount = totalDeleted,
            packageName = selfPkg,
            message = if (errors.isEmpty()) {
                "Deleted $totalDeleted records owned by $selfPkg"
            } else {
                "Deleted $totalDeleted records; errors: ${errors.joinToString("; ")}"
            },
        )
    }

    private suspend fun <T : Record> readAllRecords(
        clazz: KClass<T>,
        range: TimeRangeFilter,
    ): List<T> {
        val out = mutableListOf<T>()
        var pageToken: String? = null
        var pages = 0
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = clazz,
                    timeRangeFilter = range,
                    pageToken = pageToken,
                ),
            )
            out += response.records
            pageToken = response.pageToken
            pages++
        } while (pageToken != null && pages < 50)
        return out
    }

    private fun groupOriginSimple(
        views: List<HcReadbackRecord>,
        unit: String,
    ): List<HcOriginBreakdown> =
        views.groupBy { it.dataOriginPackage }.map { (pkg, list) ->
            HcOriginBreakdown(
                packageName = pkg,
                recordCount = list.size,
                rawSumValue = list.sumOf { it.numericValue ?: 0.0 },
                valueUnit = unit,
                recordingMethods = list.groupingBy { it.recordingMethod }.eachCount(),
            )
        }.sortedByDescending { it.recordCount }

    private fun recordingMethodName(method: Int): String = when (method) {
        Metadata.RECORDING_METHOD_ACTIVELY_RECORDED -> "ACTIVELY_RECORDED"
        Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED -> "AUTOMATICALLY_RECORDED"
        Metadata.RECORDING_METHOD_MANUAL_ENTRY -> "MANUAL_ENTRY"
        else -> "UNKNOWN($method)"
    }
}
