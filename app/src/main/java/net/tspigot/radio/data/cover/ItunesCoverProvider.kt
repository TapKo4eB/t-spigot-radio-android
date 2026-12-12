package net.tspigot.radio.data.cover

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.tspigot.radio.AppConfig
import net.tspigot.radio.data.NetworkClient
import net.tspigot.radio.data.optNonBlankString
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

private const val ITUNES_PROVIDER_ID = "itunes"
private const val ITUNES_SEARCH_LIMIT = 5
private const val ITUNES_TARGET_ARTWORK_PX = 600

private val ITUNES_SIZE_SUFFIX_REGEX = Regex("""/(\d+)x(\d+)(?:bb|-\d+)?(\.[^./?]+)(\?.*)?$""")

/**
 * Resolves song cover art via the Apple iTunes Search API
 * (`https://itunes.apple.com/search`).
 */
class ItunesCoverProvider(
    private val client: OkHttpClient = NetworkClient.okHttpClient,
    private val limit: Int = ITUNES_SEARCH_LIMIT,
    private val targetArtworkSizePx: Int = ITUNES_TARGET_ARTWORK_PX,
) : SongCoverProvider {

    override val id: String = ITUNES_PROVIDER_ID
    override val displayName: String = "iTunes"

    override suspend fun findCover(query: SongCoverQuery): SongCoverResult? {
        val url = buildItunesSearchUrl(query, limit) ?: run {
            SongCoverLog.d("[itunes] Skipping search: empty title")
            return null
        }

        SongCoverLog.d("[itunes] GET $url")
        val bodyText = withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", AppConfig.songApiUserAgent)
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    SongCoverLog.d("[itunes] HTTP ${response.code} for term=\"${query.cleanTitle()}\"")
                    if (!response.isSuccessful) {
                        throw IOException("iTunes Search API returned HTTP ${response.code}")
                    }
                    response.body.string()
                }
            } catch (e: CancellationException) {
                throw e
            }
        }

        val result = parseItunesCoverResult(
            jsonText = bodyText,
            query = query,
            targetSizePx = targetArtworkSizePx
        )
        if (result != null) {
            SongCoverLog.d(
                "[itunes] Matched cover url=${result.imageUrl} " +
                    "(fallbacks=${result.fallbackImageUrls.size})"
            )
        } else {
            SongCoverLog.d(
                "[itunes] No qualifying match found for " +
                    "title=\"${query.cleanTitle()}\" artist=\"${query.cleanArtist()}\""
            )
        }
        return result
    }
}

internal fun buildItunesSearchUrl(
    query: SongCoverQuery,
    limit: Int = ITUNES_SEARCH_LIMIT,
): HttpUrl? {
    val cleanTitle = query.cleanTitle()
    if (cleanTitle.isEmpty()) return null

    val cleanArtist = query.cleanArtist()
    val term = when {
        cleanArtist.isEmpty() -> cleanTitle
        cleanTitle.contains(cleanArtist, ignoreCase = true) -> cleanTitle
        else -> "$cleanArtist $cleanTitle"
    }

    return HttpUrl.Builder()
        .scheme("https")
        .host("itunes.apple.com")
        .addPathSegment("search")
        .addQueryParameter("term", term)
        .addQueryParameter("media", "music")
        .addQueryParameter("entity", "song")
        .addQueryParameter("limit", limit.coerceIn(1, 25).toString())
        .build()
}

internal fun parseItunesCoverResult(
    jsonText: String,
    query: SongCoverQuery,
    targetSizePx: Int = ITUNES_TARGET_ARTWORK_PX,
): SongCoverResult? {
    if (jsonText.isBlank()) return null

    val root = try {
        JSONObject(jsonText)
    } catch (e: Exception) {
        SongCoverLog.w("[itunes] Failed to parse JSON response", e)
        return null
    }
    val results = root.optJSONArray("results") ?: return null
    if (results.length() == 0) return null

    val normQueryTitle = normalizeForCoverMatch(query.cleanTitle())
    val normQueryArtist = normalizeForCoverMatch(query.cleanArtist())
    val normQueryAlbum = query.cleanAlbum()?.let(::normalizeForCoverMatch)?.takeIf { it.isNotEmpty() }
    if (normQueryTitle.isEmpty()) return null

    var bestUrl: String? = null
    var bestScore = Double.NEGATIVE_INFINITY

    for (index in 0 until results.length()) {
        val item = results.optJSONObject(index) ?: continue
        val rawArtworkUrl = item.optNonBlankString("artworkUrl100")
            ?: item.optNonBlankString("artworkUrl60")
            ?: item.optNonBlankString("artworkUrl30")
            ?: continue

        val trackName = item.optNonBlankString("trackName").orEmpty()
        val artistName = item.optNonBlankString("artistName").orEmpty()
        val collectionName = item.optNonBlankString("collectionName").orEmpty()

        val titleScore = textMatchScore(normQueryTitle, normalizeForCoverMatch(trackName))
        val artistScore = if (normQueryArtist.isNotEmpty()) {
            textMatchScore(normQueryArtist, normalizeForCoverMatch(artistName))
        } else {
            0.0
        }
        val albumScore = if (normQueryAlbum != null) {
            textMatchScore(normQueryAlbum, normalizeForCoverMatch(collectionName))
        } else {
            0.0
        }

        val matches = if (normQueryArtist.isNotEmpty()) {
            ((artistScore >= 0.5) && (titleScore >= 0.5)) ||
                ((normQueryAlbum != null) && (artistScore >= 0.8) && (albumScore >= 0.8))
        } else {
            titleScore >= 0.8
        }
        if (!matches) continue

        // Slight tie-breaker favoring earlier results returned by iTunes relevance ranking.
        val rankBonus = (results.length() - index) * 0.01
        val totalScore = (titleScore * 2.0) + (artistScore * 2.0) + (albumScore * 0.5) + rankBonus
        if (totalScore > bestScore) {
            bestScore = totalScore
            bestUrl = rawArtworkUrl
        }
    }

    val chosenRawUrl = bestUrl ?: return null
    val httpsRawUrl = ensureHttpsUrl(chosenRawUrl)
    val upgradedUrl = upgradeItunesArtworkUrl(httpsRawUrl, targetSizePx)
    val fallbacks = if (upgradedUrl != httpsRawUrl) listOf(httpsRawUrl) else emptyList()

    return SongCoverResult(
        imageUrl = upgradedUrl,
        source = ITUNES_PROVIDER_ID,
        fallbackImageUrls = fallbacks
    )
}

internal fun upgradeItunesArtworkUrl(
    url: String,
    sizePx: Int = ITUNES_TARGET_ARTWORK_PX,
): String {
    val httpsUrl = ensureHttpsUrl(url.trim())
    if (sizePx <= 0) return httpsUrl
    return ITUNES_SIZE_SUFFIX_REGEX.replace(httpsUrl) { match ->
        val extension = match.groupValues[3]
        val query = match.groupValues[4]
        "/${sizePx}x${sizePx}bb$extension$query"
    }
}

private fun ensureHttpsUrl(url: String): String =
    if (url.startsWith("http://", ignoreCase = true)) {
        "https://" + url.substring("http://".length)
    } else {
        url
    }
