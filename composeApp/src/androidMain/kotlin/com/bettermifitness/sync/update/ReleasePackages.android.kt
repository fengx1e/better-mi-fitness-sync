package com.bettermifitness.sync.update

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val MAX_RESPONSE_BYTES = 1024 * 1024
private const val APPLICATION_ID = "com.bettermifitness.sync"
private val downloadHosts = setOf(
    "github.com",
    "release-assets.githubusercontent.com",
    "objects.githubusercontent.com",
)

internal fun isReleaseDownload(url: URL): Boolean =
    url.protocol == "https" && url.host in downloadHosts && url.port in listOf(-1, 443) &&
        url.userInfo == null && url.ref == null

internal class ReleaseHttpError(val status: Int) : IOException()

/** No account, site, tracking or health headers. The metadata endpoint never follows redirects. */
private suspend fun <T> request(
    address: String,
    apk: Boolean,
    consume: suspend (InputStream, Long) -> T,
): T {
    var url = URL(address)
    repeat(5) {
        currentCoroutineContext().ensureActive()
        require(if (apk) isReleaseDownload(url) else url.toString() == RELEASE_API)
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.apply {
                connectTimeout = 12_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("User-Agent", "BetterMiFitnessSync-Android")
                setRequestProperty("Accept", if (apk) "application/octet-stream" else "application/vnd.github+json")
                setRequestProperty("Accept-Encoding", "identity")
            }
            val status = connection.responseCode
            when {
                status == 200 -> return connection.inputStream.use { consume(it, connection.contentLengthLong) }
                apk && status in setOf(301, 302, 303, 307, 308) ->
                    url = URL(url, requireNotNull(connection.getHeaderField("Location")))
                else -> throw ReleaseHttpError(status)
            }
        } finally {
            connection.disconnect()
        }
    }
    throw IOException("Redirect limit")
}

internal suspend fun findUpdate(code: Long): HubRelease? =
    request(RELEASE_API, apk = false) { input, length ->
        require(length <= MAX_RESPONSE_BYTES)
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count == -1) break
            require(output.size() + count <= MAX_RESPONSE_BYTES)
            output.write(buffer, 0, count)
        }
        newerHubRelease(output.toString("UTF-8"), code)
    }

private fun Context.updateDir() = File(cacheDir, "hub-updates")
internal fun Context.updateFile(release: HubRelease) = File(updateDir(), "${release.sha256}.apk")

internal suspend fun Context.downloadRelease(release: HubRelease, progress: (Int) -> Unit): File {
    val dir = updateDir()
    if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cache unavailable")
    val file = updateFile(release)
    if (file.isFile && file.length() == release.bytes) return file // Always verified by the caller.
    dir.listFiles()?.forEach { it.delete() }
    val part = File.createTempFile("hub", ".part", dir)
    try {
        request(release.url, apk = true) { input, length ->
            require(length == -1L || length == release.bytes)
            part.outputStream().buffered().use { output ->
                val buffer = ByteArray(64 * 1024)
                var written = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count == -1) break
                    written += count
                    require(written <= release.bytes)
                    output.write(buffer, 0, count)
                    progress((written * 100 / release.bytes).toInt())
                }
                require(written == release.bytes)
            }
        }
        currentCoroutineContext().ensureActive()
        if (!part.renameTo(file)) throw IOException("Cache unavailable")
        return file
    } finally {
        part.delete()
    }
}

private suspend fun File.sha256(): String {
    val md = MessageDigest.getInstance("SHA-256")
    inputStream().use { stream ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = stream.read(buffer)
            if (count == -1) break
            md.update(buffer, 0, count)
        }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
}

private fun PackageInfo.signers() =
    requireNotNull(signingInfo?.apkContentsSigners).toSet().also { require(it.isNotEmpty()) }

// This project historically uses a shared signing key. The digest from GitHub is mandatory
// even when Android would accept the signer. Check again immediately before granting read access.
@Suppress("DEPRECATION")
internal suspend fun Context.verifiedPackage(release: HubRelease): File {
    val file = updateFile(release)
    try {
        require(file.isFile && file.length() == release.bytes && file.sha256() == release.sha256)
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val current = packageManager.getPackageInfo(packageName, flags)
        val candidate = requireNotNull(packageManager.getPackageArchiveInfo(file.absolutePath, flags))
        require(packageName == APPLICATION_ID && candidate.packageName == packageName)
        require(candidate.versionName == release.version && candidate.longVersionCode == release.code)
        require(candidate.longVersionCode > current.longVersionCode)
        require(requireNotNull(candidate.applicationInfo).flags and ApplicationInfo.FLAG_DEBUGGABLE == 0)
        require(candidate.signers() == current.signers())
        return file
    } catch (e: IllegalArgumentException) {
        file.delete()
        throw e
    }
}
