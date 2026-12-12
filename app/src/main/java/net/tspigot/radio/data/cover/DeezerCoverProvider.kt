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

private const val DEEZER_PROVIDER_ID = "deezer"
private const val DEEZER_SEARCH_LIMIT = 5

/**
 * Resolves song cover art via the Deezer Public Search API
 * (`https://api.deezer.com/search/track`).
 */
class DeezerCoverProvider(
    private val client: OkHttpClient = NetworkClient.okHttpClient,
    private val limit: Int = DEEZER_SEARCH_LIMIT,
) : SongCoverProvider {

    override val id: String = DEEZER_PROVIDER_ID
    override val displayName: String = "Deezer"

    override suspend fun findCover(query: SongCoverQuery): SongCoverResult? {
        val url = buildDeezerSearchUrl(query, limit) ?: run {
            SongCoverLog.d("[deezer] Skipping search: empty title")
            return null
        }

        SongCoverLog.d("[deezer] GET $url")
        val bodyText = withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", AppConfig.songApiUserAgent)
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    SongCoverLog.d("[deezer] HTTP ${response.code} for term=\"${query.cleanTitle()}\"")
                    if (!response.isSuccessful) {
                        throw IOException("Deezer Search API returned HTTP ${response.code}")
                    }
                    response.body.string()
                }
            } catch (e: CancellationException) {
                throw e
            }
        }

        val result = parseDeezerCoverResult(jsonText = bodyText, query = query)
        if (result != null) {
            SongCoverLog.d(
                "[deezer] Matched cover url=${result.imageUrl} " +
                    "(fallbacks=${result.fallbackImageUrls.size})"
            )
        } else {
            SongCoverLog.d(
                "[deezer] No qualifying match found for " +
                    "title=\"${query.cleanTitle()}\" artist=\"${query.cleanArtist()}\""
            )
        }
        return result
    }
}

internal fun buildDeezerSearchUrl(
    query: SongCoverQuery,
    limit: Int = DEEZER_SEARCH_LIMIT,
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
        .host("api.deezer.com")
        .addPathSegment("search")
        .addPathSegment("track")
        .addQueryParameter("q", term)
        .addQueryParameter("limit", limit.coerceIn(1, 25).toString())
        .build()
}

internal fun parseDeezerCoverResult(
    jsonText: String,
    query: SongCoverQuery,
): SongCoverResult? {
    if (jsonText.isBlank()) return null

    val root = try {
        JSONObject(jsonText)
    } catch (e: Exception) {
        SongCoverLog.w("[deezer] Failed to parse JSON response", e)
        return null
    }

    // Deezer signals quota/service errors in-band with HTTP 200 + an "error" JSON object.
    root.optJSONObject("error")?.let { errorObj ->
        val code = errorObj.optInt("code", -1)
        val message = errorObj.optNonBlankString("message") ?: "Unknown Deezer API error"
        SongCoverLog.w("[deezer] API error payload (code=$code): $message")
        throw IOException("Deezer API error (code=$code): $message")
    }

    val data = root.optJSONArray("data") ?: return null
    if (data.length() == 0) return null

    val normQueryTitle = normalizeForCoverMatch(query.cleanTitle())
    val normQueryArtist = normalizeForCoverMatch(query.cleanArtist())
    val normQueryAlbum = query.cleanAlbum()?.let(::normalizeForCoverMatch)?.takeIf { it.isNotEmpty() }
    if (normQueryTitle.isEmpty()) return null

    var bestUrls: List<String>? = null
    var bestScore = Double.NEGATIVE_INFINITY

    for (index in 0 until data.length()) {
        val item = data.optJSONObject(index) ?: continue
        val albumObj = item.optJSONObject("album") ?: continue
        val coverUrls = extractDeezerCoverUrls(albumObj)
        if (coverUrls.isEmpty()) continue

        val title = item.optNonBlankString("title").orEmpty()
        val titleShort = item.optNonBlankString("title_short").orEmpty()
        val artistName = item.optJSONObject("artist")?.optNonBlankString("name").orEmpty()
        val albumTitle = albumObj.optNonBlankString("title").orEmpty()

        val titleScore = maxOf(
            textMatchScore(normQueryTitle, normalizeForCoverMatch(title)),
            textMatchScore(normQueryTitle, normalizeForCoverMatch(titleShort))
        )
        val artistScore = if (normQueryArtist.isNotEmpty()) {
            textMatchScore(normQueryArtist, normalizeForCoverMatch(artistName))
        } else {
            0.0
        }
        val albumScore = if (normQueryAlbum != null) {
            textMatchScore(normQueryAlbum, normalizeForCoverMatch(albumTitle))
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

        val rankBonus = (data.length() - index) * 0.01
        val totalScore = (titleScore * 2.0) + (artistScore * 2.0) + (albumScore * 0.5) + rankBonus
        if (totalScore > bestScore) {
            bestScore = totalScore
            bestUrls = coverUrls
        }
    }

    val chosenUrls = bestUrls ?: return null
    return SongCoverResult(
        imageUrl = chosenUrls.first(),
        source = DEEZER_PROVIDER_ID,
        fallbackImageUrls = chosenUrls.drop(1)
    )
}

private fun extractDeezerCoverUrls(albumObj: JSONObject): List<String> =
    listOfNotNull(
        albumObj.optNonBlankString("cover_big"),
        albumObj.optNonBlankString("cover_xl"),
        albumObj.optNonBlankString("cover_medium"),
        albumObj.optNonBlankString("cover"),
    ).map { url ->
        if (url.startsWith("http://", ignoreCase = true)) {
            "https://" + url.substring("http://".length)
        } else {
            url
        }
    }.distinct()
