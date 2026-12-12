package net.tspigot.radio.data.cover

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.tspigot.radio.AppConfig
import net.tspigot.radio.data.NetworkClient
import net.tspigot.radio.data.calculateInSampleSize
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

private const val MAX_COVER_DIMENSION = 600
private const val DEFAULT_METADATA_CACHE_SIZE = 64
private const val DEFAULT_IMAGE_CACHE_SIZE = 6

/**
 * Coordinates cover art lookup across an ordered list of [SongCoverProvider]s with
 * bounded in-memory caching for both API lookup results and decoded images.
 */
internal class SongCoverFetcher<T : Any>(
    providers: List<SongCoverProvider>,
    private val fetchImage: suspend (url: String, headers: Map<String, String>) -> T?,
    private val maxMetadataCacheEntries: Int = DEFAULT_METADATA_CACHE_SIZE,
    private val maxImageCacheEntries: Int = DEFAULT_IMAGE_CACHE_SIZE,
) {
    private data class MetadataCacheEntry(val result: SongCoverResult?)

    private val cacheLock = Any()
    @Volatile
    private var activeProviders: List<SongCoverProvider> = providers.toList()

    private val metadataCache = object : LinkedHashMap<String, MetadataCacheEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, MetadataCacheEntry>?
        ): Boolean = size > maxMetadataCacheEntries
    }
    private val imageCache = object : LinkedHashMap<String, T>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, T>?): Boolean =
            size > maxImageCacheEntries
    }

    fun updateProviders(providers: List<SongCoverProvider>): Boolean {
        val next = providers.toList()
        val changed = synchronized(cacheLock) {
            val previousIds = activeProviders.map { it.id }
            val nextIds = next.map { it.id }
            activeProviders = next
            if (previousIds != nextIds) {
                metadataCache.clear()
                true
            } else {
                false
            }
        }
        if (changed) {
            SongCoverLog.d("[repo] Updated active cover providers: ${next.map { it.id }}")
        }
        return changed
    }

    suspend fun getCover(query: SongCoverQuery): T? {
        if (query.cleanTitle().isEmpty()) {
            SongCoverLog.d("[repo] Ignoring cover lookup: empty title")
            return null
        }
        val providersSnapshot = activeProviders
        if (providersSnapshot.isEmpty()) {
            SongCoverLog.d("[repo] Cover lookup skipped: all cover providers disabled")
            return null
        }

        val key = query.cacheKey()

        val cachedMetadata = synchronized(cacheLock) { metadataCache[key] }
        if (cachedMetadata != null) {
            val result = cachedMetadata.result
            if (result == null) {
                SongCoverLog.d("[repo] Metadata cache hit (confirmed miss) for title=\"${query.cleanTitle()}\"")
                return null
            }
            SongCoverLog.d(
                "[repo] Metadata cache hit (source=${result.source}) for title=\"${query.cleanTitle()}\""
            )
            return fetchOrGetCachedImage(result)
        }

        SongCoverLog.d(
            "[repo] Resolving cover for title=\"${query.cleanTitle()}\" " +
                "artist=\"${query.cleanArtist()}\" album=\"${query.cleanAlbum().orEmpty()}\" " +
                "via ${providersSnapshot.map { it.id }}"
        )

        var hadTransientError = false
        for (provider in providersSnapshot) {
            SongCoverLog.d("[repo] Trying provider=${provider.id}")
            val result = try {
                provider.findCover(query)
            } catch (e: CancellationException) {
                SongCoverLog.d("[repo] Lookup cancelled during provider=${provider.id}")
                throw e
            } catch (e: Exception) {
                SongCoverLog.w("[repo] Provider ${provider.id} failed: ${e.message}", e)
                hadTransientError = true
                null
            } ?: continue

            val image = fetchOrGetCachedImage(result)
            if (image != null) {
                synchronized(cacheLock) {
                    metadataCache[key] = MetadataCacheEntry(result)
                }
                SongCoverLog.d("[repo] Cover resolved by provider=${provider.id}")
                return image
            } else {
                SongCoverLog.w(
                    "[repo] All candidate URLs failed for provider=${provider.id}, trying next provider"
                )
                hadTransientError = true
            }
        }

        if (!hadTransientError) {
            synchronized(cacheLock) {
                metadataCache[key] = MetadataCacheEntry(null)
            }
            SongCoverLog.d("[repo] No provider found cover for title=\"${query.cleanTitle()}\" (cached miss)")
        } else {
            SongCoverLog.w(
                "[repo] No cover obtained for title=\"${query.cleanTitle()}\" " +
                    "after transient error (miss not cached)"
            )
        }
        return null
    }

    private suspend fun fetchOrGetCachedImage(result: SongCoverResult): T? {
        for (url in result.candidateUrls) {
            synchronized(cacheLock) { imageCache[url] }?.let { cached ->
                SongCoverLog.d("[repo] Image cache hit for $url")
                return cached
            }

            SongCoverLog.d("[repo] Downloading cover image ($url)")
            val downloaded = try {
                fetchImage(url, result.headers)
            } catch (e: CancellationException) {
                SongCoverLog.d("[repo] Image download cancelled ($url)")
                throw e
            } catch (e: Exception) {
                SongCoverLog.w("[repo] Image download failed ($url): ${e.message}", e)
                null
            }
            if (downloaded != null) {
                synchronized(cacheLock) {
                    imageCache[url] = downloaded
                }
                return downloaded
            }
        }
        return null
    }
}

/**
 * Fetches song cover art by querying [providers] in order until one succeeds.
 *
 * Add new cover APIs by implementing [SongCoverProvider] and adding them to [defaultProviders].
 */
class SongCoverRepository(
    private val allProviders: List<SongCoverProvider> = defaultProviders,
    private val client: OkHttpClient = NetworkClient.okHttpClient,
) {
    private val fetcher = SongCoverFetcher(
        providers = allProviders,
        fetchImage = ::downloadBitmap
    )

    /**
     * Applies user-configured provider ordering and enabled/disabled flags.
     * Returns `true` if the effective active provider list changed.
     */
    fun applyPreferences(preferences: List<CoverProviderPreference>): Boolean {
        val active = resolveActiveCoverProviders(allProviders, preferences)
        return fetcher.updateProviders(active)
    }

    suspend fun getCover(query: SongCoverQuery): Bitmap? = fetcher.getCover(query)

    private suspend fun downloadBitmap(
        urlString: String,
        headers: Map<String, String>,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val httpUrl = urlString.toHttpUrlOrNull() ?: run {
            SongCoverLog.w("[repo] Invalid cover image URL: $urlString")
            return@withContext null
        }
        if ((httpUrl.scheme != "https") && (httpUrl.scheme != "http")) {
            SongCoverLog.w("[repo] Unsupported URL scheme (${httpUrl.scheme}): $urlString")
            return@withContext null
        }

        try {
            val requestBuilder = Request.Builder()
                .url(httpUrl)
                .header("Accept", "image/*")
                .header("User-Agent", AppConfig.songApiUserAgent)
            headers.forEach { (name, value) -> requestBuilder.header(name, value) }

            client.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    SongCoverLog.w("[repo] Cover image HTTP ${response.code} for $httpUrl")
                    return@withContext null
                }
                val bytes = response.body.bytes()
                val bitmap = decodeSampledBitmap(bytes)
                if (bitmap != null) {
                    SongCoverLog.d(
                        "[repo] Decoded cover image ${bitmap.width}x${bitmap.height} " +
                            "(${bytes.size} bytes) from ${response.request.url}"
                    )
                } else {
                    SongCoverLog.w("[repo] Failed to decode cover bitmap (${bytes.size} bytes) from $httpUrl")
                }
                bitmap
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SongCoverLog.w("[repo] Exception downloading cover image from $httpUrl: ${e.message}", e)
            null
        }
    }

    companion object {
        /**
         * Ordered list of cover art providers tried in sequence.
         * Append additional [SongCoverProvider] implementations here to add fallback APIs.
         */
        val defaultProviders: List<SongCoverProvider> = listOf(
            ItunesCoverProvider(),
            MusicBrainzCoverProvider(),
            DeezerCoverProvider(),
        )

        val default: SongCoverRepository = SongCoverRepository()
    }
}

private fun decodeSampledBitmap(bytes: ByteArray): Bitmap? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    val options = BitmapFactory.Options().apply {
        inSampleSize = calculateInSampleSize(
            width = bounds.outWidth,
            height = bounds.outHeight,
            maxDimension = MAX_COVER_DIMENSION
        )
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}
