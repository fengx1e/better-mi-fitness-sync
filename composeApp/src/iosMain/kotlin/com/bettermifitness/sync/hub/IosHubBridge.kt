package com.bettermifitness.sync.hub

class IosHubLocalStore : HubLocalStore {
    private val days = linkedMapOf<String, HubDayRecord>()
    private val workouts = linkedMapOf<String, HubFitnessWorkout>()
    private var meta: HubGangjiMeta? = null

    override suspend fun upsertDays(days: List<HubDayRecord>) {
        days.forEach { this.days[it.date] = it }
    }

    override suspend fun loadDays(fromDate: String?, toDate: String?): List<HubDayRecord> =
        days.values
            .filter { (fromDate == null || it.date >= fromDate) && (toDate == null || it.date <= toDate) }
            .sortedBy { it.date }

    override suspend fun upsertWorkouts(workouts: List<HubFitnessWorkout>) {
        workouts.forEach { this.workouts[it.id] = it }
    }

    override suspend fun loadWorkouts(limit: Int): List<HubFitnessWorkout> =
        workouts.values.sortedByDescending { it.startedAtSec }.take(limit)

    override suspend fun saveGangjiMeta(meta: HubGangjiMeta) {
        this.meta = meta
    }

    override suspend fun loadGangjiMeta(): HubGangjiMeta? = meta

    override suspend fun stats(): HubLocalStats {
        val sorted = days.keys.sorted()
        return HubLocalStats(
            healthDaysCount = days.size,
            earliestDate = sorted.firstOrNull(),
            latestDate = sorted.lastOrNull(),
            totalHrSamples = days.values.sumOf { it.heartRate?.samples?.size ?: 0 },
            fitnessWorkoutsCount = workouts.size,
            bodyMeasurementsCount = meta?.bodyMeasurements?.size ?: 0,
            plansCount = meta?.plans?.size ?: 0,
            activeGymName = meta?.activeGymName,
        )
    }

    override suspend fun clearAll() {
        days.clear()
        workouts.clear()
        meta = null
    }
}

class IosSiteSyncBridge : SiteSyncBridge {
    override suspend fun loadStatus(): HubSiteConfigStatus = HubSiteConfigStatus()
    override suspend fun saveConfig(
        siteUrl: String,
        gatewayToken: String,
        uploadKey: String,
        enabled: Boolean,
        autoUploadAfterSync: Boolean,
    ): Result<HubSiteConfigStatus> = Result.failure(UnsupportedOperationException("Android-only"))
    override suspend fun clearConfig() = Unit
    override suspend fun testConnection(): SiteSyncResult = SiteSyncResult(false, message = "Android-only")
    override suspend fun uploadHealthSnapshot(payloadJson: String, exportedAtMs: Long, daysCount: Int): SiteSyncResult =
        SiteSyncResult(false, message = "Android-only")
    override suspend fun uploadGangjiBackup(rawJson: String, exportedAtMs: Long): SiteSyncResult =
        SiteSyncResult(false, message = "Android-only")
    override suspend fun pullGangjiBackup(): GangjiPullResult = GangjiPullResult(false, message = "Android-only")
}
