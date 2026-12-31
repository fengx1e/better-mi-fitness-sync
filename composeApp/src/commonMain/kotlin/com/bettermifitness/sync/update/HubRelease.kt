package com.bettermifitness.sync.update

import androidx.compose.runtime.Composable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Only the standalone Android distribution offers APK installation. */
@Composable
internal expect fun UpdateEntry(compact: Boolean)

internal const val RELEASE_REPOSITORY = "fengx1e/better-mi-fitness-sync"
internal const val RELEASE_API = "https://api.github.com/repos/$RELEASE_REPOSITORY/releases/latest"
internal const val RELEASE_APK = "BetterMiFitnessSync.apk"

internal data class HubRelease(
    val version: String,
    val code: Long,
    val bytes: Long,
    val sha256: String,
    val notes: String,
) {
    val url get() = "https://github.com/$RELEASE_REPOSITORY/releases/download/v$version/$RELEASE_APK"
}

// Ignore unrelated assets (e.g. an unsigned iOS archive), never fall back to a debug build.
@Serializable
private data class ReleaseInfo(
    @SerialName("tag_name") val tagName: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val assets: List<ReleaseAsset>,
    val body: String? = null,
)

@Serializable
private data class ReleaseAsset(
    val name: String,
    val state: String? = null,
    val size: Long? = null,
    val digest: String? = null,
    @SerialName("browser_download_url") val downloadUrl: String? = null,
)

private val releaseJson = Json { ignoreUnknownKeys = true }
private val releaseTag = Regex("""v(0|[1-9]\d{0,3})\.(0|[1-9]\d{0,2})\.(0|[1-9]\d{0,2})""")
private val assetDigest = Regex("""sha256:[a-fA-F0-9]{64}""")

/** Keep in sync with scripts/resolve-version.sh. An old release never offers a downgrade. */
internal fun newerHubRelease(json: String, installedCode: Long): HubRelease? {
    val info = releaseJson.decodeFromString<ReleaseInfo>(json)
    require(!info.draft && !info.prerelease)
    val tag = requireNotNull(releaseTag.matchEntire(info.tagName))
    val (major, minor, patch) = tag.destructured
    val code = major.toLong() * 1_000_000L + minor.toLong() * 1000L + patch.toLong()
    require(code in 1L..2_100_000_000L && installedCode > 0L)
    if (code <= installedCode) return null
    val asset = requireNotNull(info.assets.singleOrNull { it.name == RELEASE_APK })
    val size = requireNotNull(asset.size)
    val digest = requireNotNull(asset.digest)
    require(asset.state == "uploaded" && size in 1L..150L * 1024 * 1024 && assetDigest.matches(digest))
    return HubRelease(
        version = info.tagName.removePrefix("v"),
        code = code,
        bytes = size,
        sha256 = digest.substringAfter(':').lowercase(),
        notes = info.body.orEmpty().trim().take(1500),
    ).also { require(asset.downloadUrl == it.url) }
}
