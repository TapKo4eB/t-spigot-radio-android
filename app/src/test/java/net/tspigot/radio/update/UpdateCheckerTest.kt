package net.tspigot.radio.update

import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun normalizeVersion_stripsLeadingV() {
        assertEquals("0.0.16", normalizeVersion("v0.0.16"))
        assertEquals("1.2.3", normalizeVersion("V1.2.3"))
        assertEquals("0.0.16", normalizeVersion("  0.0.16  "))
    }

    @Test
    fun isNewerVersion_comparesSemanticVersions() {
        assertTrue(isNewerVersion("v0.0.16", "0.0.15"))
        assertTrue(isNewerVersion("0.1.0", "0.0.15"))
        assertTrue(isNewerVersion("1.0.0", "0.9.99"))
        assertTrue(isNewerVersion("0.0.16", "0.0.16-beta1"))
        assertTrue(isNewerVersion("0.0.15.1", "0.0.15"))

        assertFalse(isNewerVersion("v0.0.15", "0.0.15"))
        assertFalse(isNewerVersion("0.0.14", "0.0.15"))
        assertFalse(isNewerVersion("0.0.15-beta1", "0.0.15"))
        assertFalse(isNewerVersion("invalid", "0.0.15"))
        assertFalse(isNewerVersion("0.0.16", "invalid"))
    }

    @Test
    fun formatReleaseDate_formatsIsoTimestamp() {
        val formatted = formatReleaseDate(
            isoTimestamp = "2026-12-13T15:00:00Z",
            locale = Locale.US,
            zoneId = ZoneOffset.UTC
        )
        assertEquals("Dec 13, 2026", formatted)
    }

    @Test
    fun isAllowedDownloadUrl_restrictsToGithubHttps() {
        assertTrue(
            isAllowedDownloadUrl(
                "https://github.com/TapKo4eB/t-spigot-radio-android/releases/download/v0.0.16/tspigotradio-v0.0.16.apk"
            )
        )
        assertTrue(
            isAllowedDownloadUrl(
                "https://objects.githubusercontent.com/github-production-release-asset-2e65be/app.apk"
            )
        )
        assertFalse(isAllowedDownloadUrl("http://github.com/TapKo4eB/repo/app.apk"))
        assertFalse(isAllowedDownloadUrl("https://evil.example.com/app.apk"))
    }

    @Test
    fun parseLatestRelease_prefersReleaseApkOverDebugAndNonApk() {
        val json = """
            {
              "tag_name": "v0.0.16",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-12-13T15:00:00Z",
              "assets": [
                {
                  "name": "checksums.txt",
                  "size": 128,
                  "browser_download_url": "https://github.com/TapKo4eB/t-spigot-radio-android/releases/download/v0.0.16/checksums.txt"
                },
                {
                  "name": "tspigotradio-debug.apk",
                  "size": 4000000,
                  "browser_download_url": "https://github.com/TapKo4eB/t-spigot-radio-android/releases/download/v0.0.16/tspigotradio-debug.apk"
                },
                {
                  "name": "tspigotradio-v0.0.16.apk",
                  "size": 5242880,
                  "browser_download_url": "https://github.com/TapKo4eB/t-spigot-radio-android/releases/download/v0.0.16/tspigotradio-v0.0.16.apk"
                }
              ]
            }
        """.trimIndent()

        val release = parseLatestRelease(json, locale = Locale.US, zoneId = ZoneOffset.UTC)
        assertNotNull(release)
        release!!
        assertEquals("0.0.16", release.version)
        assertEquals("v0.0.16", release.tagName)
        assertEquals("Dec 13, 2026", release.formattedDate)
        assertEquals("tspigotradio-v0.0.16.apk", release.apkFileName)
        assertEquals(5242880L, release.apkSizeBytes)
        assertTrue(release.apkUrl.endsWith("tspigotradio-v0.0.16.apk"))
    }

    @Test
    fun parseLatestRelease_ignoresDraftsPrereleasesAndMissingApk() {
        val draftJson = """
            {
              "tag_name": "v0.0.16",
              "draft": true,
              "prerelease": false,
              "published_at": "2026-12-13T15:00:00Z",
              "assets": [
                {
                  "name": "tspigotradio-v0.0.16.apk",
                  "size": 5242880,
                  "browser_download_url": "https://github.com/TapKo4eB/t-spigot-radio-android/releases/download/v0.0.16/tspigotradio-v0.0.16.apk"
                }
              ]
            }
        """.trimIndent()
        assertNull(parseLatestRelease(draftJson))

        val noApkJson = """
            {
              "tag_name": "v0.0.16",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-12-13T15:00:00Z",
              "assets": [
                {
                  "name": "notes.txt",
                  "size": 10,
                  "browser_download_url": "https://github.com/TapKo4eB/t-spigot-radio-android/releases/download/v0.0.16/notes.txt"
                }
              ]
            }
        """.trimIndent()
        assertNull(parseLatestRelease(noApkJson))
    }

    @Test
    fun parseLatestRelease_skipsFdroidApkForGithubUpdates() {
        val mixedAssetsJson = """
            {
              "tag_name": "v0.0.16",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-12-13T15:00:00Z",
              "assets": [
                {
                  "name": "tspigotradio-fdroid-v0.0.16.apk",
                  "size": 5100000,
                  "browser_download_url": "https://github.com/TapKo4eB/t-spigot-radio-android/releases/download/v0.0.16/tspigotradio-fdroid-v0.0.16.apk"
                },
                {
                  "name": "tspigotradio-v0.0.16.apk",
                  "size": 5242880,
                  "browser_download_url": "https://github.com/TapKo4eB/t-spigot-radio-android/releases/download/v0.0.16/tspigotradio-v0.0.16.apk"
                }
              ]
            }
        """.trimIndent()

        val release = parseLatestRelease(mixedAssetsJson, locale = Locale.US, zoneId = ZoneOffset.UTC)
        assertNotNull(release)
        assertEquals("tspigotradio-v0.0.16.apk", release!!.apkFileName)

        val fdroidOnlyJson = """
            {
              "tag_name": "v0.0.16",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-12-13T15:00:00Z",
              "assets": [
                {
                  "name": "tspigotradio-fdroid-v0.0.16.apk",
                  "size": 5100000,
                  "browser_download_url": "https://github.com/TapKo4eB/t-spigot-radio-android/releases/download/v0.0.16/tspigotradio-fdroid-v0.0.16.apk"
                }
              ]
            }
        """.trimIndent()
        assertNull(parseLatestRelease(fdroidOnlyJson))
    }
}
