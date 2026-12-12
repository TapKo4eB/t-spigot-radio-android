package net.tspigot.radio.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.tspigot.radio.AppConfig
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.ResponseBody
import org.json.JSONArray

private const val MAX_IMAGE_DIMENSION = 2048

internal object RadioApi {
    suspend fun slogan(): String = request("/api/slogan", "text/plain, application/json") { body ->
        body.string().trim()
    }.orEmpty()

    suspend fun backgroundImage(): Bitmap? {
        val name = request("/api/image", "text/plain") { body ->
            body.string().trim()
        }.orEmpty()
        val url = buildImageUrl(name) ?: return null
        return request(url, "image/*") { body ->
            val bytes = body.bytes()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@request null

            val options = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(
                    width = bounds.outWidth,
                    height = bounds.outHeight,
                    maxDimension = MAX_IMAGE_DIMENSION
                )
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }
    }

    suspend fun nowPlaying(): NowPlayingResponse = request("/api/nowPlaying", "application/json") { body ->
        val text = body.string()
        if (text.isBlank()) return@request NowPlayingResponse()
        val array = JSONArray(text)
        val tracks = List(array.length()) { index ->
            val trackJson = array.getJSONObject(index)
            NowPlaying(
                id = trackJson.optIntOrNull("id"),
                album = trackJson.optNonBlankString("album"),
                lastPlayEpoch = trackJson.optLongOrNull("lastPlayEpoch"),
                title = trackJson.optNonBlankString("title") ?: "Unknown track",
                artist = trackJson.optNonBlankString("artist") ?: "Unknown artist",
                type = trackJson.optNonBlankString("type")
            )
        }
        NowPlayingResponse(tracks = tracks)
    } ?: NowPlayingResponse()

    suspend fun history(): List<NowPlaying>? = request("/api/history", "application/json") { body ->
        val text = body.string()
        val array = JSONArray(text)
        List(array.length()) { NowPlaying.fromJson(array.getJSONObject(it)) }
    }

    private suspend fun <T> request(
        path: String,
        accept: String,
        read: (ResponseBody) -> T
    ): T? {
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("radio.tspigot.net")
            .encodedPath(path)
            .build()
        return request(url, accept, read)
    }

    private suspend fun <T> request(
        url: HttpUrl,
        accept: String,
        read: (ResponseBody) -> T
    ): T? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", accept)
                .header("User-Agent", AppConfig.userAgent)
                .build()

            NetworkClient.okHttpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                read(response.body)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}

internal fun buildImageUrl(name: String): HttpUrl? {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return null
    val segments = trimmed.split('/')
    if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
    return HttpUrl.Builder()
        .scheme("https")
        .host("radio.tspigot.net")
        .addPathSegment("images")
        .apply { segments.forEach { addPathSegment(it) } }
        .build()
}

internal fun calculateInSampleSize(width: Int, height: Int, maxDimension: Int): Int {
    if (width <= 0 || height <= 0 || maxDimension <= 0) return 1
    var inSampleSize = 1
    while (width / inSampleSize > maxDimension || height / inSampleSize > maxDimension) {
        inSampleSize *= 2
    }
    return inSampleSize
}
