package net.tspigot.radio.data.cover

import java.util.Locale
import net.tspigot.radio.data.optNonBlankString
import net.tspigot.radio.util.parseSongTitle
import org.json.JSONArray
import org.json.JSONObject

/**
 * Search parameters describing a track whose cover art should be resolved.
 */
data class SongCoverQuery(
    val title: String,
    val artist: String,
    val album: String? = null,
) {
    /**
     * Track title with any trailing station annotation such as "(1972 Poland)" stripped.
     */
    fun cleanTitle(): String = parseSongTitle(title).first.trim()

    fun cleanArtist(): String = artist.trim()

    fun cleanAlbum(): String? = album?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * Stable case-insensitive key for caching lookups across equivalent queries.
     */
    internal fun cacheKey(): String {
        val titleKey = cleanTitle().lowercase(Locale.ROOT)
        val artistKey = cleanArtist().lowercase(Locale.ROOT)
        val albumKey = cleanAlbum()?.lowercase(Locale.ROOT).orEmpty()
        return "$titleKey\u0000$artistKey\u0000$albumKey"
    }
}

/**
 * Cover art location resolved by a [SongCoverProvider].
 *
 * [fallbackImageUrls] are tried in order if downloading [imageUrl] fails (for example,
 * falling back from an upscaled CDN variant to the original thumbnail URL).
 */
data class SongCoverResult(
    val imageUrl: String,
    val source: String,
    val fallbackImageUrls: List<String> = emptyList(),
    val headers: Map<String, String> = emptyMap(),
) {
    val candidateUrls: List<String>
        get() = buildList {
            if (imageUrl.isNotBlank()) add(imageUrl)
            for (url in fallbackImageUrls) {
                if (url.isNotBlank() && (url !in this)) add(url)
            }
        }
}

/**
 * Pluggable cover art API source.
 *
 * To add a new cover art API, implement this interface and register the provider in
 * [SongCoverRepository.defaultProviders] (or pass a custom provider list to [SongCoverRepository]).
 */
interface SongCoverProvider {
    /** Stable identifier for this provider (for example, `"itunes"`). */
    val id: String

    /** Human-readable provider name displayed in settings (for example, `"iTunes"`). */
    val displayName: String

    /**
     * Resolves a cover art URL for [query].
     *
     * Return `null` when the provider responded normally but had no matching artwork.
     * Throw an exception (such as `IOException`) on transient network or server errors
     * so the repository can fall back to other providers without caching a negative result.
     */
    suspend fun findCover(query: SongCoverQuery): SongCoverResult?
}

/**
 * Persisted ordering and enable/disable preference for a single [SongCoverProvider].
 */
data class CoverProviderPreference(
    val id: String,
    val enabled: Boolean = true,
)

internal fun serializeCoverProviderPreferences(
    preferences: List<CoverProviderPreference>,
): String {
    val array = JSONArray()
    for (pref in preferences) {
        array.put(
            JSONObject()
                .put("id", pref.id)
                .put("enabled", pref.enabled)
        )
    }
    return array.toString()
}

internal fun parseCoverProviderPreferences(raw: String?): List<CoverProviderPreference> {
    if (raw.isNullOrBlank()) return emptyList()
    return try {
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optNonBlankString("id") ?: continue
                val enabled = obj.optBoolean("enabled", true)
                add(CoverProviderPreference(id = id, enabled = enabled))
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

/**
 * Reconciles persisted [saved] preferences against the currently registered [availableIds]:
 * - Keeps saved order and enabled state for known IDs (deduplicating duplicates)
 * - Drops IDs that no longer exist
 * - Appends any newly added provider IDs at the end as enabled by default
 */
internal fun reconcileCoverProviderPreferences(
    saved: List<CoverProviderPreference>,
    availableIds: List<String>,
): List<CoverProviderPreference> {
    val availableSet = availableIds.toSet()
    val seen = HashSet<String>()
    val reconciled = mutableListOf<CoverProviderPreference>()

    for (pref in saved) {
        if ((pref.id in availableSet) && seen.add(pref.id)) {
            reconciled += pref
        }
    }
    for (id in availableIds) {
        if (seen.add(id)) {
            reconciled += CoverProviderPreference(id = id, enabled = true)
        }
    }
    return reconciled
}

internal fun resolveActiveCoverProviders(
    allProviders: List<SongCoverProvider>,
    preferences: List<CoverProviderPreference>,
): List<SongCoverProvider> {
    val byId = allProviders.associateBy { it.id }
    val reconciled = reconcileCoverProviderPreferences(
        saved = preferences,
        availableIds = allProviders.map { it.id },
    )
    return reconciled.mapNotNull { pref ->
        if (pref.enabled) byId[pref.id] else null
    }
}

internal fun <T> moveItemByDelta(list: List<T>, index: Int, delta: Int): List<T> {
    if (index !in list.indices || delta == 0) return list
    val targetIndex = (index + delta).coerceIn(0, list.lastIndex)
    if (targetIndex == index) return list
    val mutable = list.toMutableList()
    val item = mutable.removeAt(index)
    mutable.add(targetIndex, item)
    return mutable
}

internal fun <T> reorderByDefaultIds(
    items: List<T>,
    defaultOrderIds: List<String>,
    idSelector: (T) -> String,
): List<T> {
    val rank = defaultOrderIds.withIndex().associate { (index, id) -> id to index }
    return items.sortedBy { rank[idSelector(it)] ?: Int.MAX_VALUE }
}
