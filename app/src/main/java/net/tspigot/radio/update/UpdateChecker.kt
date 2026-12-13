package net.tspigot.radio.update

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.tspigot.radio.AppConfig
import net.tspigot.radio.data.NetworkClient
import net.tspigot.radio.data.optLongOrNull
import net.tspigot.radio.data.optNonBlankString
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class ReleaseInfo(
    val version: String,
    val tagName: String,
    val publishedAtIso: String,
    val formattedDate: String,
    val apkUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long?,
)

internal object UpdateChecker {
    const val GITHUB_LATEST_RELEASE_URL =
        "https://api.github.com/repos/TapKo4eB/t-spigot-radio-android/releases/latest"

    suspend fun fetchLatestRelease(
        client: OkHttpClient = NetworkClient.okHttpClient,
    ): Result<ReleaseInfo?> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(GITHUB_LATEST_RELEASE_URL)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", AppConfig.userAgent)
                .build()

            client.newCall(request).execute().use { response ->
                if (response.code == 404) {
                    return@withContext Result.success(null)
                }
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("GitHub API returned HTTP ${response.code}")
                    )
                }
                val body = response.body.string()
                Result.success(parseLatestRelease(body))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

internal fun normalizeVersion(raw: String): String {
    val trimmed = raw.trim()
    return if (trimmed.startsWith("v", ignoreCase = true) && trimmed.length > 1 && trimmed[1].isDigit()) {
        trimmed.substring(1)
    } else {
        trimmed
    }
}

internal fun isNewerVersion(remote: String, current: String): Boolean {
    val remoteParsed = parseVersion(remote) ?: return false
    val currentParsed = parseVersion(current) ?: return false

    val maxLen = maxOf(remoteParsed.numbers.size, currentParsed.numbers.size)
    for (i in 0 until maxLen) {
        val r = remoteParsed.numbers.getOrElse(i) { 0 }
        val c = currentParsed.numbers.getOrElse(i) { 0 }
        if (r != c) return r > c
    }

    return when {
        remoteParsed.preRelease == null && currentParsed.preRelease != null -> true
        remoteParsed.preRelease != null && currentParsed.preRelease == null -> false
        remoteParsed.preRelease != null && currentParsed.preRelease != null ->
            remoteParsed.preRelease > currentParsed.preRelease
        else -> false
    }
}

private data class ParsedVersion(
    val numbers: List<Int>,
    val preRelease: String?,
)

private fun parseVersion(raw: String): ParsedVersion? {
    val normalized = normalizeVersion(raw)
    if (normalized.isEmpty()) return null
    val dashIndex = normalized.indexOf('-')
    val core = if (dashIndex >= 0) normalized.substring(0, dashIndex) else normalized
    val preRelease = if (dashIndex >= 0) normalized.substring(dashIndex + 1).ifBlank { null } else null

    val parts = core.split('.')
    if (parts.isEmpty()) return null
    val numbers = parts.map { part -> part.toIntOrNull() ?: return null }
    return ParsedVersion(numbers = numbers, preRelease = preRelease)
}

internal fun formatReleaseDate(
    isoTimestamp: String,
    locale: Locale = Locale.getDefault(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val trimmed = isoTimestamp.trim()
    if (trimmed.isEmpty()) return ""
    return try {
        val localDate = Instant.parse(trimmed).atZone(zoneId).toLocalDate()
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(locale)
            .format(localDate)
    } catch (_: Exception) {
        trimmed.substringBefore('T')
    }
}

internal fun isAllowedDownloadUrl(url: String): Boolean {
    val parsed = url.toHttpUrlOrNull() ?: return false
    if (parsed.scheme != "https") return false
    val host = parsed.host.lowercase(Locale.ROOT)
    return host == "github.com" ||
        host.endsWith(".github.com") ||
        host == "githubusercontent.com" ||
        host.endsWith(".githubusercontent.com")
}

internal fun parseLatestRelease(
    jsonText: String,
    locale: Locale = Locale.getDefault(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): ReleaseInfo? {
    if (jsonText.isBlank()) return null
    val json = try {
        JSONObject(jsonText)
    } catch (_: Exception) {
        return null
    }
    if (json.optBoolean("draft", false) || json.optBoolean("prerelease", false)) {
        return null
    }

    val tagName = json.optNonBlankString("tag_name") ?: return null
    val version = normalizeVersion(tagName)
    if (version.isBlank()) return null

    val publishedAtIso = json.optNonBlankString("published_at")
        ?: json.optNonBlankString("created_at")
        ?: ""

    val assets = json.optJSONArray("assets") ?: return null
    data class ApkCandidate(val name: String, val url: String, val size: Long?)

    val candidates = mutableListOf<ApkCandidate>()
    for (i in 0 until assets.length()) {
        val asset = assets.optJSONObject(i) ?: continue
        val name = asset.optNonBlankString("name") ?: continue
        if (!name.endsWith(".apk", ignoreCase = true)) continue
        val url = asset.optNonBlankString("browser_download_url") ?: continue
        if (!isAllowedDownloadUrl(url)) continue
        val size = asset.optLongOrNull("size")?.takeIf { it > 0L }
        candidates.add(ApkCandidate(name = name, url = url, size = size))
    }

    val chosen = candidates.firstOrNull { candidate ->
        val lower = candidate.name.lowercase(Locale.ROOT)
        "debug" !in lower && "unsigned" !in lower && "fdroid" !in lower
    } ?: candidates.firstOrNull { candidate ->
        "fdroid" !in candidate.name.lowercase(Locale.ROOT)
    } ?: return null

    return ReleaseInfo(
        version = version,
        tagName = tagName,
        publishedAtIso = publishedAtIso,
        formattedDate = formatReleaseDate(publishedAtIso, locale = locale, zoneId = zoneId),
        apkUrl = chosen.url,
        apkFileName = chosen.name,
        apkSizeBytes = chosen.size,
    )
}
