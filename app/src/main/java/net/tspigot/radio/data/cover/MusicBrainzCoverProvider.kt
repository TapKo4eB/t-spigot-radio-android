package net.tspigot.radio.data.cover

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.tspigot.radio.AppConfig
import net.tspigot.radio.data.NetworkClient
import net.tspigot.radio.data.optIntOrNull
import net.tspigot.radio.data.optNonBlankString
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import kotlin.time.Duration.Companion.milliseconds

private const val MUSICBRAINZ_PROVIDER_ID = "musicbrainz"
private const val MUSICBRAINZ_SEARCH_LIMIT = 5
private const val MUSICBRAINZ_MIN_REQUEST_INTERVAL_MS = 1_100L
private const val MAX_CAA_CANDIDATE_URLS = 5
private const val CAA_RESIZED_SIZE = 500

private val MBID_REGEX = Regex(
    "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
)

/**
 * Resolves song cover art via the MusicBrainz recording search API
 * (`https://musicbrainz.org/ws/2/recording/`) paired with the Cover Art Archive
 * (`https://coverartarchive.org/release/<mbid>/front-500`).
 *
 * Enforces MusicBrainz's 1 request/second rate limit and sends the configured
 * song API `User-Agent` header ([AppConfig.songApiUserAgent]).
 */
class MusicBrainzCoverProvider(
    private val client: OkHttpClient = NetworkClient.okHttpClient,
    private val limit: Int = MUSICBRAINZ_SEARCH_LIMIT,
    private val minRequestIntervalMs: Long = MUSICBRAINZ_MIN_REQUEST_INTERVAL_MS,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
    private val sleepMillis: suspend (Long) -> Unit = { delay(it.milliseconds) },
) : SongCoverProvider {

    override val id: String = MUSICBRAINZ_PROVIDER_ID
    override val displayName: String = "MusicBrainz"

    private val rateLimitMutex = Mutex()
    private var lastRequestAtMs: Long = 0L

    override suspend fun findCover(query: SongCoverQuery): SongCoverResult? {
        val url = buildMusicBrainzSearchUrl(query, limit) ?: run {
            SongCoverLog.d("[musicbrainz] Skipping search: empty title")
            return null
        }

        awaitRateLimit()

        SongCoverLog.d("[musicbrainz] GET $url")
        val bodyText = withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", AppConfig.songApiUserAgent)
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    SongCoverLog.d("[musicbrainz] HTTP ${response.code} for term=\"${query.cleanTitle()}\"")
                    if (!response.isSuccessful) {
                        throw IOException("MusicBrainz API returned HTTP ${response.code}")
                    }
                    response.body.string()
                }
            } catch (e: CancellationException) {
                throw e
            }
        }

        val result = parseMusicBrainzCoverResult(jsonText = bodyText, query = query)
        if (result != null) {
            SongCoverLog.d(
                "[musicbrainz] Matched cover url=${result.imageUrl} " +
                    "(fallbacks=${result.fallbackImageUrls.size})"
            )
        } else {
            SongCoverLog.d(
                "[musicbrainz] No qualifying release found for " +
                    "title=\"${query.cleanTitle()}\" artist=\"${query.cleanArtist()}\""
            )
        }
        return result
    }

    internal suspend fun awaitRateLimit() {
        if (minRequestIntervalMs <= 0L) return
        rateLimitMutex.withLock {
            val now = nowMillis()
            if (lastRequestAtMs != 0L) {
                val elapsed = now - lastRequestAtMs
                if (elapsed in 0 until minRequestIntervalMs) {
                    val waitMs = minRequestIntervalMs - elapsed
                    SongCoverLog.d("[musicbrainz] Rate limit waiting ${waitMs}ms")
                    sleepMillis(waitMs)
                }
            }
            lastRequestAtMs = nowMillis()
        }
    }
}

internal fun escapeMusicBrainzPhrase(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")

internal fun buildMusicBrainzSearchUrl(
    query: SongCoverQuery,
    limit: Int = MUSICBRAINZ_SEARCH_LIMIT,
): HttpUrl? {
    val cleanTitle = query.cleanTitle()
    if (cleanTitle.isEmpty()) return null

    val cleanArtist = query.cleanArtist()
    val luceneQuery = buildString {
        append("recording:\"")
        append(escapeMusicBrainzPhrase(cleanTitle))
        append("\"")
        if (cleanArtist.isNotEmpty()) {
            append(" AND artist:\"")
            append(escapeMusicBrainzPhrase(cleanArtist))
            append("\"")
        }
    }

    return HttpUrl.Builder()
        .scheme("https")
        .host("musicbrainz.org")
        .addPathSegment("ws")
        .addPathSegment("2")
        .addPathSegment("recording")
        .addPathSegment("")
        .addQueryParameter("query", luceneQuery)
        .addQueryParameter("fmt", "json")
        .addQueryParameter("limit", limit.coerceIn(1, 25).toString())
        .build()
}

private data class MusicBrainzReleaseCandidate(
    val releaseId: String,
    val releaseGroupId: String?,
    val score: Double,
)

internal fun parseMusicBrainzCoverResult(
    jsonText: String,
    query: SongCoverQuery,
): SongCoverResult? {
    if (jsonText.isBlank()) return null

    val root = try {
        JSONObject(jsonText)
    } catch (e: Exception) {
        SongCoverLog.w("[musicbrainz] Failed to parse JSON response", e)
        return null
    }

    val recordings = root.optJSONArray("recordings") ?: return null
    if (recordings.length() == 0) return null

    val normQueryTitle = normalizeForCoverMatch(query.cleanTitle())
    val normQueryArtist = normalizeForCoverMatch(query.cleanArtist())
    val normQueryAlbum = query.cleanAlbum()?.let(::normalizeForCoverMatch)?.takeIf { it.isNotEmpty() }
    if (normQueryTitle.isEmpty()) return null

    val candidates = mutableListOf<MusicBrainzReleaseCandidate>()

    for (i in 0 until recordings.length()) {
        val recording = recordings.optJSONObject(i) ?: continue
        val recordingTitle = recording.optNonBlankString("title").orEmpty()
        val titleScore = textMatchScore(normQueryTitle, normalizeForCoverMatch(recordingTitle))

        val artistScore = if (normQueryArtist.isNotEmpty()) {
            bestArtistCreditScore(normQueryArtist, recording.optJSONArray("artist-credit"))
        } else {
            0.0
        }

        val recordingMatches = if (normQueryArtist.isNotEmpty()) {
            (artistScore >= 0.5) && (titleScore >= 0.5)
        } else {
            titleScore >= 0.8
        }
        if (!recordingMatches) continue

        val mbScore = (recording.optIntOrNull("score") ?: 0).coerceIn(0, 100) / 100.0
        val releases = recording.optJSONArray("releases") ?: continue

        for (r in 0 until releases.length()) {
            val release = releases.optJSONObject(r) ?: continue
            val releaseId = release.optNonBlankString("id")?.takeIf { MBID_REGEX.matches(it) } ?: continue
            val releaseTitle = release.optNonBlankString("title").orEmpty()
            val status = release.optNonBlankString("status")
            val releaseGroup = release.optJSONObject("release-group")
            val releaseGroupId = releaseGroup?.optNonBlankString("id")?.takeIf { MBID_REGEX.matches(it) }
            val primaryType = releaseGroup?.optNonBlankString("primary-type")

            val statusBonus = if (status.equals("Official", ignoreCase = true)) 0.6 else 0.0
            val typeBonus = when {
                primaryType.equals("Album", ignoreCase = true) -> 0.3
                primaryType.equals("Single", ignoreCase = true) -> 0.2
                primaryType.equals("EP", ignoreCase = true) -> 0.2
                else -> 0.0
            }
            val albumBonus = if (normQueryAlbum != null) {
                textMatchScore(normQueryAlbum, normalizeForCoverMatch(releaseTitle))
            } else {
                0.0
            }
            val rankBonus = ((recordings.length() - i) * 0.01) + ((releases.length() - r) * 0.001)

            val totalScore = (titleScore * 2.0) +
                (artistScore * 2.0) +
                (mbScore * 0.5) +
                statusBonus +
                typeBonus +
                albumBonus +
                rankBonus

            candidates += MusicBrainzReleaseCandidate(
                releaseId = releaseId,
                releaseGroupId = releaseGroupId,
                score = totalScore,
            )
        }
    }

    if (candidates.isEmpty()) return null

    val sorted = candidates.sortedByDescending { it.score }
    val urls = buildCoverArtArchiveCandidateUrls(sorted)
    if (urls.isEmpty()) return null

    return SongCoverResult(
        imageUrl = urls.first(),
        source = MUSICBRAINZ_PROVIDER_ID,
        fallbackImageUrls = urls.drop(1),
    )
}

private fun bestArtistCreditScore(normQueryArtist: String, artistCredit: JSONArray?): Double {
    if (artistCredit == null || artistCredit.length() == 0) return 0.0

    var best = 0.0
    val combined = StringBuilder()

    for (i in 0 until artistCredit.length()) {
        val credit = artistCredit.optJSONObject(i) ?: continue
        val displayName = credit.optNonBlankString("name")
        val artistName = credit.optJSONObject("artist")?.optNonBlankString("name")
        val joinPhrase = credit.optString("joinphrase", "")

        displayName?.let {
            best = maxOf(best, textMatchScore(normQueryArtist, normalizeForCoverMatch(it)))
            combined.append(it)
        }
        artistName?.let {
            best = maxOf(best, textMatchScore(normQueryArtist, normalizeForCoverMatch(it)))
            if (displayName == null) combined.append(it)
        }
        if (joinPhrase.isNotEmpty()) {
            combined.append(joinPhrase)
        }
    }

    if (combined.isNotEmpty()) {
        best = maxOf(best, textMatchScore(normQueryArtist, normalizeForCoverMatch(combined.toString())))
    }
    return best
}

private fun buildCoverArtArchiveCandidateUrls(
    sortedReleases: List<MusicBrainzReleaseCandidate>,
): List<String> {
    val urls = LinkedHashSet<String>()
    val distinctReleaseIds = sortedReleases.map { it.releaseId }.distinct()
    val distinctReleaseGroupIds = sortedReleases.mapNotNull { it.releaseGroupId }.distinct()

    // Try up to 3 top releases' 500px front covers first.
    for (releaseId in distinctReleaseIds.take(3)) {
        urls += "https://coverartarchive.org/release/$releaseId/front-$CAA_RESIZED_SIZE"
    }

    // Fall back to the top release-group's 500px front cover (often has art when a specific edition does not).
    distinctReleaseGroupIds.firstOrNull()?.let { rgId ->
        urls += "https://coverartarchive.org/release-group/$rgId/front-$CAA_RESIZED_SIZE"
    }

    // Final fallback: unresized front cover for the best release.
    distinctReleaseIds.firstOrNull()?.let { topReleaseId ->
        urls += "https://coverartarchive.org/release/$topReleaseId/front"
    }

    return urls.take(MAX_CAA_CANDIDATE_URLS)
}
