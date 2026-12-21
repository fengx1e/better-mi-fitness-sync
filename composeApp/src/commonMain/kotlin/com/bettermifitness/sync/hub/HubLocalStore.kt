package com.bettermifitness.sync.hub

/**
 * Persistent local SQLite database for the Personal Sports & Health Data Hub.
 * Acts as the device's Source of Truth for Mi Fitness physiological records
 * and imported fitness-app workouts (Gangji / Xunji / custom).
 */
interface HubLocalStore {
    suspend fun upsertDays(days: List<HubDayRecord>)
    suspend fun loadDays(fromDate: String? = null, toDate: String? = null): List<HubDayRecord>
    suspend fun upsertWorkouts(workouts: List<HubFitnessWorkout>)
    suspend fun loadWorkouts(limit: Int = 100): List<HubFitnessWorkout>
    suspend fun stats(): HubLocalStats
    suspend fun clearAll()
}
