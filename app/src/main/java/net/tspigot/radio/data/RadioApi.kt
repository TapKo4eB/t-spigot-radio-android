package net.tspigot.radio.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.tspigot.radio.AppConfig
import okhttp3.Request
import okhttp3.ResponseBody
import org.json.JSONArray

internal object RadioApi {
    suspend fun slogan(): String = request("/api/slogan", "text/plain, application/json") { body ->
        body.string().trim()
    }.orEmpty()

    suspend fun backgroundImage(): Bitmap? {
        val name = request("/api/image", "text/plain") { body ->
            body.string().trim()
        }.orEmpty()
        if (name.isBlank()) return null
        return request("/images/$name", "image/*") { body ->
            body.byteStream().use { BitmapFactory.decodeStream(it) }
        }
    }

    suspend fun nowPlaying(): NowPlayingResponse = request("/api/nowPlaying", "application/json") { body ->
        val text = body.string()
        if (text.isBlank()) return@request NowPlayingResponse()
        val array = JSONArray(text)
        val tracks = List(array.length()) { index ->
            val trackJson = array.getJSONObject(index)
            NowPlaying(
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
    ): T? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://radio.tspigot.net$path")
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
