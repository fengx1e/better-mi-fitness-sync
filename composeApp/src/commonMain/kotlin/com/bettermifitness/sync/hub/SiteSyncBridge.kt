package com.bettermifitness.sync.hub

/**
 * Platform bridge for securely storing ChatGPT Sites dual credentials
 * (OAI-Sites-Authorization gateway token + Authorization Bearer upload key)
 * and performing gzipped HTTPS uploads to the user's private ChatGPT Site.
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
}
