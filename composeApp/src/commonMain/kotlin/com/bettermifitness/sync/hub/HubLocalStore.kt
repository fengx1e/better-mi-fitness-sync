package com.bettermifitness.sync.hub

/**
 * Persistent local SQLite database for the Personal Sports & Health Data Hub.
 * Acts as the device's Source of Truth for Mi Fitness physiological records
 * and imported Gangji (来硬的) strength workouts, body composition, plans & schedule.
 */
interface HubLocalStore {
    suspend fun upsertDays(days: List<HubDayRecord>)
    suspend fun loadDays(fromDate: String? = null, toDate: String? = null): List<HubDayRecord>
    suspend fun upsertWorkouts(workouts: List<HubFitnessWorkout>)
    suspend fun loadWorkouts(limit: Int = 100): List<HubFitnessWorkout>
    suspend fun saveGangjiMeta(meta: HubGangjiMeta)
    suspend fun loadGangjiMeta(): HubGangjiMeta?
    suspend fun stats(): HubLocalStats
    suspend fun clearAll()
}
