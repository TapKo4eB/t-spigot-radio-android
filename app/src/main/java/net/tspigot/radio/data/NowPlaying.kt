package net.tspigot.radio.data

import org.json.JSONObject

data class NowPlaying(
    val id: Int? = null,
    val album: String? = null,
    val artist: String? = null,
    val artistId: Int? = null,
    val axes: List<Axis>? = null,
    val duration: Double? = null,
    val lastPlayEpoch: Long? = null,
    val path: String? = null,
    val title: String? = null,
    val type: String? = null,
    val untagged: Boolean? = null,
    val fadeIn: Double? = null,
    val fadeOut: Double? = null,
    val eqLoFreq: Double? = null,
    val eqLoGain: Double? = null,
    val eqHiFreq: Double? = null,
    val eqHiGain: Double? = null,
    val musicKey: String? = null,
    val musicBpm: Int? = null,
    val year: Int? = null,
    val country: String? = null,
    val valence: Int? = null
) {
    fun bookmarkKey(): String = "$title-$artist-$lastPlayEpoch"
    fun toJson(): JSONObject = JSONObject().apply {
        id?.let { put("id", it) }
        album?.let { put("album", it) }
        artist?.let { put("artist", it) }
        artistId?.let { put("artistId", it) }
        duration?.takeIf { it.isFinite() }?.let { put("duration", it) }
        lastPlayEpoch?.let { put("lastPlayEpoch", it) }
        path?.let { put("path", it) }
        title?.let { put("title", it) }
        type?.let { put("type", it) }
        year?.let { put("year", it) }
        country?.let { put("country", it) }
    }
    companion object {
        fun fromJson(o: JSONObject): NowPlaying = NowPlaying(
            id = o.optIntOrNull("id"),
            album = o.optNonEmptyString("album"),
            artist = o.optNonEmptyString("artist"),
            artistId = o.optIntOrNull("artistId"),
            duration = o.optDoubleOrNull("duration"),
            lastPlayEpoch = o.optLongOrNull("lastPlayEpoch"),
            path = o.optNonEmptyString("path"),
            title = o.optNonEmptyString("title"),
            type = o.optNonEmptyString("type"),
            year = o.optIntOrNull("year"),
            country = o.optNonEmptyString("country")
        )
    }

}