package com.bettermifitness.sync.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class HubReleaseTest {
    private val hash = "5a".repeat(32)
    private val url = "https://github.com/fengx1e/better-mi-fitness-sync/releases/download/v2.5.0/BetterMiFitnessSync.apk"
    private val asset = """{"name":"BetterMiFitnessSync.apk","size":44370000,"state":"uploaded",
        "browser_download_url":"$url","digest":"sha256:$hash"}"""
    private val valid = """{"tag_name":"v2.5.0","prerelease":false,"draft":false,"body":"Release notes",
        "assets":[{"name":"debug.apk","digest":null},$asset],"unrelated":"ignored"}"""

    private fun reject(input: String) {
        assertFailsWith<IllegalArgumentException> { newerHubRelease(input, 2_004_002) }
    }

    @Test fun stableApkUsesTagVersionAndItsOwnDigest() {
        val r = assertNotNull(newerHubRelease(valid, 2_004_002))
        assertEquals(2_005_000L, r.code)
        assertEquals("2.5.0", r.version)
        assertEquals(hash, r.sha256)
        assertEquals(44_370_000L, r.bytes)
        assertEquals(url, r.url)
        assertEquals("Release notes", r.notes)
    }

    @Test fun noReinstallOrDowngrade() {
        assertNull(newerHubRelease(valid, 2_005_000))
        assertNull(newerHubRelease(valid, 2_005_001))
        assertNull(newerHubRelease(valid.replace("2.5.0", "1.0.7"), 2_004_002))
    }

    @Test fun rejectAmbiguousBuildsAndInvalidTags() {
        for (invalid in listOf("2.5.0", "v02.5.0", "v2.5.0-rc1", "v2.1000.0", "v2.5.1234", "v9999.1.0")) {
            reject(valid.replace("v2.5.0", invalid))
        }
        reject(valid.replace("false", "true"))
        reject(valid.replace("$asset", "$asset,$asset"))
        reject(valid.replace("BetterMiFitnessSync.apk", "BetterMiFitnessSync-debug.apk"))
        reject(valid.replace("uploaded", "new"))
        reject("{}")
    }

    @Test fun requireKnownHostCorrectTagSizeAndDigest() {
        reject(valid.replace("github.com", "example.org"))
        reject(valid.replace("/download/v2.5.0/", "/download/v2.4.3/"))
        reject(valid.replace("https:", "http:"))
        reject(valid.replace("44370000", "0"))
        reject(valid.replace("44370000", "200000000"))
        reject(valid.replace(hash, "a".repeat(63)))
        reject(valid.replace(hash, "z".repeat(64)))
        reject(valid.replace("sha256:", "sha1:"))
        reject(valid.replace("\"sha256:$hash\"", "null"))
    }
}
