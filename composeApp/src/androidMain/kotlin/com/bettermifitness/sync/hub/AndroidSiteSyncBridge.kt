package com.bettermifitness.sync.hub

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.bettermifitness.sync.diagnostic.DiagnosticPlatform
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Locale
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Android Keystore (AES-256-GCM) credential storage and HTTPS gzip uploader for
 * the user's private ChatGPT Sites Personal Sports & Health Data Hub (`site-plugin`).
 *
 * Wire protocol matches LaiYingDe's proven Private Sites dual-header authentication:
 * - `OAI-Sites-Authorization: Bearer <Sign in with ChatGPT bypass token>`
 * - `Authorization: Bearer <Plugin upload key from /manage/sync>`
 */
class AndroidSiteSyncBridge(context: Context) : SiteSyncBridge {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override suspend fun loadStatus(): HubSiteConfigStatus = withContext(Dispatchers.IO) {
        HubSiteConfigStatus(
            enabled = prefs.getBoolean("enabled", false),
            siteUrl = prefs.getString("site_url", "") ?: "",
            hasGatewayToken = prefs.contains("gw_data"),
            hasUploadKey = prefs.contains("key_data"),
            autoUploadAfterSync = prefs.getBoolean("auto_upload", true),
            lastUploadAtMs = prefs.getLong("last_upload_at", 0L),
            lastUploadDays = prefs.getInt("last_upload_days", 0),
            lastError = prefs.getString("last_error", null),
        )
    }

    override suspend fun saveConfig(
        siteUrl: String,
        gatewayToken: String,
        uploadKey: String,
        enabled: Boolean,
        autoUploadAfterSync: Boolean,
    ): Result<HubSiteConfigStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = normalizeHttpsBase(siteUrl)
                ?: throw IllegalArgumentException("请填写以 https:// 开头的私有 ChatGPT Site 地址")
            var gw = gatewayToken.trim()
            if (gw.startsWith("Bearer ", ignoreCase = true)) gw = gw.substring(7).trim()
            var key = uploadKey.trim()
            if (key.startsWith("Bearer ", ignoreCase = true)) key = key.substring(7).trim()

            if (gw.isEmpty() && !prefs.contains("gw_data")) {
                throw IllegalArgumentException("请填写 Sites 网关令牌（OAI-Sites-Authorization）")
            }
            if (gw.isNotEmpty() && !gw.matches(Regex("[\\x21-\\x7E]{16,4096}"))) {
                throw IllegalArgumentException("Sites 网关令牌格式无效，请重新复制")
            }
            if (key.isEmpty() && !prefs.contains("key_data")) {
                throw IllegalArgumentException("请填写站点 /manage/sync 生成的上传密钥")
            }
            if (key.isNotEmpty() && !key.matches(Regex("[A-Za-z0-9_-]{32,256}"))) {
                throw IllegalArgumentException("上传密钥格式无效（应为 32~256 位字母/数字/-/_）")
            }

            val edit = prefs.edit()
                .putString("site_url", normalized)
                .putBoolean("enabled", enabled)
                .putBoolean("auto_upload", autoUploadAfterSync)
                .remove("last_error")

            if (gw.isNotEmpty()) {
                val (iv, data) = seal(gw)
                edit.putString("gw_iv", iv).putString("gw_data", data)
            }
            if (key.isNotEmpty()) {
                val (iv, data) = seal(key)
                edit.putString("key_iv", iv).putString("key_data", data)
            }
            edit.apply()
            loadStatus()
        }
    }

    override suspend fun clearConfig() = withContext(Dispatchers.IO) {
        prefs.edit().clear().apply()
        try {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS)
        } catch (_: Exception) {
            // Prefs already cleared
        }
    }

    override suspend fun testConnection(): SiteSyncResult = withContext(Dispatchers.IO) {
        val status = loadStatus()
        if (status.siteUrl.isBlank() || !status.hasGatewayToken || !status.hasUploadKey) {
            return@withContext SiteSyncResult(false, message = "请先保存 Site 地址、网关令牌和上传密钥")
        }
        val (gw, key) = try {
            open("gw") to open("key")
        } catch (_: Exception) {
            return@withContext SiteSyncResult(false, message = "本地加密凭据读取失败，请重新填写并保存")
        }
        executeRequest(
            baseUrl = status.siteUrl,
            method = "GET",
            path = "/hub/v1/status",
            gatewayToken = gw,
            uploadKey = key,
            gzippedBody = null,
            exportedAtHeaderName = null,
            exportedAtMs = 0L,
        )
    }

    override suspend fun uploadHealthSnapshot(
        payloadJson: String,
        exportedAtMs: Long,
        daysCount: Int,
    ): SiteSyncResult = withContext(Dispatchers.IO) {
        val status = loadStatus()
        if (status.siteUrl.isBlank() || !status.hasGatewayToken || !status.hasUploadKey) {
            return@withContext SiteSyncResult(false, message = "未配置 ChatGPT Site 同步参数")
        }
        val (gw, key) = try {
            open("gw") to open("key")
        } catch (_: Exception) {
            return@withContext SiteSyncResult(false, message = "本地凭据解密失败，请重新保存配置")
        }
        val gz = gzip(payloadJson.toByteArray(StandardCharsets.UTF_8))
        val res = executeRequest(
            baseUrl = status.siteUrl,
            method = "PUT",
            path = "/hub/v1/health",
            gatewayToken = gw,
            uploadKey = key,
            gzippedBody = gz,
            exportedAtHeaderName = "X-Hub-Exported-At",
            exportedAtMs = exportedAtMs,
        )
        if (res.success) {
            prefs.edit()
                .putLong("last_upload_at", System.currentTimeMillis())
                .putInt("last_upload_days", res.daysUploaded.takeIf { it > 0 } ?: daysCount)
                .remove("last_error")
                .apply()
        } else {
            prefs.edit().putString("last_error", res.message).apply()
        }
        DiagnosticPlatform.log(
            "SITE_HEALTH_UPLOAD",
            mapOf(
                "ok" to res.success,
                "http" to res.httpCode,
                "days" to daysCount,
                "gzipBytes" to gz.size,
                "msg" to res.message,
            ),
        )
        res
    }

    override suspend fun uploadGangjiBackup(rawJson: String, exportedAtMs: Long): SiteSyncResult = withContext(Dispatchers.IO) {
        val status = loadStatus()
        if (status.siteUrl.isBlank() || !status.hasGatewayToken || !status.hasUploadKey) {
            return@withContext SiteSyncResult(false, message = "未配置 ChatGPT Site 同步参数")
        }
        val (gw, key) = try {
            open("gw") to open("key")
        } catch (_: Exception) {
            return@withContext SiteSyncResult(false, message = "本地凭据解密失败，请重新保存配置")
        }
        val data = try {
            JSONObject(rawJson).apply { optJSONObject("personal")?.remove("name") }
        } catch (_: Exception) {
            return@withContext SiteSyncResult(false, message = "无法解析训练备份")
        }
        if (data.optString("format") !in setOf("gangji-backup", "laiyingde-backup")) {
            return@withContext SiteSyncResult(false, message = "无法识别训练备份格式")
        }
        fun send(legacy: Boolean): SiteSyncResult {
            val name = if (legacy) "gangji" else "laiyingde"
            data.put("format", "$name-backup")
            return executeRequest(
                baseUrl = status.siteUrl,
                method = "PUT",
                path = "/$name/v1/backup",
                gatewayToken = gw,
                uploadKey = key,
                gzippedBody = gzip(data.toString().toByteArray(StandardCharsets.UTF_8)),
                exportedAtHeaderName = if (legacy) "X-Gangji-Exported-At" else "X-LaiYingDe-Exported-At",
                exportedAtMs = exportedAtMs,
            )
        }
        val result = send(legacy = false)
        if (result.httpCode == 404) send(legacy = true) else result
    }

    override suspend fun pullGangjiBackup(): GangjiPullResult = withContext(Dispatchers.IO) {
        val status = loadStatus()
        if (status.siteUrl.isBlank() || !status.hasGatewayToken || !status.hasUploadKey) {
            return@withContext GangjiPullResult(false, message = "请先保存私有 ChatGPT Site 地址与双层密钥")
        }
        val (gw, key) = try {
            open("gw") to open("key")
        } catch (_: Exception) {
            return@withContext GangjiPullResult(false, message = "本地加密凭据读取失败，请重新保存")
        }
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(status.siteUrl + "/hub/v1/gangji/export").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 45_000
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("OAI-Sites-Authorization", "Bearer $gw")
                setRequestProperty("Authorization", "Bearer $key")
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val bodyText = stream?.use { it.readBytes().toString(StandardCharsets.UTF_8) }.orEmpty()
            if (code !in 200..299) {
                val classified = classifyResponse(code, bodyText.take(16 * 1024))
                return@withContext GangjiPullResult(false, httpCode = code, message = classified.message)
            }
            val root = JSONObject(bodyText)
            val hasData = root.optBoolean("hasData", false)
            val backupObj = root.optJSONObject("backup")
            if (!hasData || backupObj == null) {
                return@withContext GangjiPullResult(
                    success = true,
                    httpCode = code,
                    hasData = false,
                    message = "云端站点暂未收到「来硬的」训练快照（请先在「来硬的」同步一次）",
                )
            }
            GangjiPullResult(
                success = true,
                httpCode = code,
                hasData = true,
                backupJson = backupObj.toString(),
                message = "已从云端拉取「来硬的」最新训练快照",
            )
        } catch (e: Exception) {
            GangjiPullResult(false, message = "拉取「来硬的」数据失败：${e.message ?: e::class.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }

    private fun executeRequest(
        baseUrl: String,
        method: String,
        path: String,
        gatewayToken: String,
        uploadKey: String,
        gzippedBody: ByteArray?,
        exportedAtHeaderName: String?,
        exportedAtMs: Long,
    ): SiteSyncResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("OAI-Sites-Authorization", "Bearer $gatewayToken")
                setRequestProperty("Authorization", "Bearer $uploadKey")
                setRequestProperty("Accept", "application/json")
            }
            if (gzippedBody != null) {
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(gzippedBody.size)
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Content-Encoding", "gzip")
                if (exportedAtHeaderName != null && exportedAtMs > 0L) {
                    conn.setRequestProperty(exportedAtHeaderName, exportedAtMs.toString())
                }
                conn.outputStream.use { it.write(gzippedBody) }
            }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val bodyText = stream?.use { it.readBytes().take(16 * 1024).toByteArray().toString(StandardCharsets.UTF_8) }.orEmpty()
            classifyResponse(code, bodyText)
        } catch (e: Exception) {
            SiteSyncResult(false, httpCode = 0, message = "网络连接失败（请检查代理与网络）：${e.message ?: e::class.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }

    private fun classifyResponse(code: Int, text: String): SiteSyncResult {
        val json = try {
            if (text.isBlank()) JSONObject() else JSONObject(text)
        } catch (_: Exception) {
            JSONObject()
        }
        val fromPlugin = json.has("error") || json.has("ok")
        if (code in 200..299) {
            val healthObj = json.optJSONObject("health")
            val gangjiObj = json.optJSONObject("gangji")
            return SiteSyncResult(
                success = true,
                httpCode = code,
                message = "连接与同步成功",
                daysUploaded = json.optInt("days", healthObj?.optInt("days", 0) ?: 0),
                workoutsCount = json.optInt("workouts", gangjiObj?.optInt("workouts", 0) ?: 0),
                remoteHealthDays = healthObj?.optInt("days"),
                remoteGangjiWorkouts = gangjiObj?.optInt("workouts"),
            )
        }
        if (code == 409) {
            return SiteSyncResult(true, httpCode = 409, message = "服务器已有更新的快照（无需覆盖）")
        }
        val msg = when {
            code in 300..399 -> "私有 Sites 网关拦截（HTTP $code），请检查 OAI-Sites-Authorization 网关令牌"
            code == 401 || code == 403 -> if (fromPlugin) {
                "上传密钥无效或已作废，请在站点 /manage/sync 重新生成"
            } else {
                "Sites 网关令牌无效或已过期，请在 ChatGPT Sites 设置中重新复制"
            }
            code == 404 -> "接口不存在（404），请确认站点地址正确且已部署最新版 site-plugin"
            code == 413 -> "上传快照体积超出服务器限制（8 MiB）"
            else -> json.optString("message").ifBlank { "服务器返回 HTTP $code" }
        }
        return SiteSyncResult(false, httpCode = code, message = msg)
    }

    private fun normalizeHttpsBase(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty() || trimmed.length > 240) return null
        return try {
            val uri = URI(trimmed)
            if (!"https".equals(uri.scheme, ignoreCase = true) || uri.host.isNullOrBlank()) return null
            if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
            "https://" + uri.rawAuthority.lowercase(Locale.ROOT) + (uri.rawPath ?: "")
        } catch (_: Exception) {
            null
        }
    }

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun seal(plain: String): Pair<String, String> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) to
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    private fun open(prefix: String): String {
        val iv = prefs.getString("${prefix}_iv", null) ?: error("missing $prefix iv")
        val data = prefs.getString("${prefix}_data", null) ?: error("missing $prefix data")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        return String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), StandardCharsets.UTF_8)
    }

    private fun gzip(raw: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(maxOf(1024, raw.size / 4))
        GZIPOutputStream(out).use { it.write(raw) }
        return out.toByteArray()
    }

    companion object {
        private const val PREFS_NAME = "mi_health_hub_site_sync"
        private const val KEY_ALIAS = "mi-health-hub-site-key"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    }
}
