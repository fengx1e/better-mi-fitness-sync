package com.bettermifitness.sync.hub

/**
 * Platform bridge for securely storing ChatGPT Sites dual credentials
 * (OAI-Sites-Authorization gateway token + Authorization Bearer upload key)
 * and performing bidirectional sync with the user's private ChatGPT Site.
 */
interface SiteSyncBridge {
    suspend fun loadStatus(): HubSiteConfigStatus

    /**
     * Saves URL, optional new gateway token, optional new upload key, and toggles.
     * Blank token/key keeps the previously encrypted value if present.
     */
    suspend fun saveConfig(
        siteUrl: String,
        gatewayToken: String,
        uploadKey: String,
        enabled: Boolean,
        autoUploadAfterSync: Boolean,
    ): Result<HubSiteConfigStatus>

    suspend fun clearConfig()

    suspend fun testConnection(): SiteSyncResult

    suspend fun uploadHealthSnapshot(payloadJson: String, exportedAtMs: Long, daysCount: Int): SiteSyncResult

    suspend fun uploadGangjiBackup(rawJson: String, exportedAtMs: Long): SiteSyncResult

    /** Pulls the latest LaiYingDe (`gangji-backup` v2) snapshot from the shared Super Unified Private Site. */
    suspend fun pullGangjiBackup(): GangjiPullResult
}
