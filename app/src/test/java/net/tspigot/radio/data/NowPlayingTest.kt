package net.tspigot.radio.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class NowPlayingTest {

    @Test
    fun fromJson_withExplicitJsonNulls_returnsNullFields() {
        val json = JSONObject()
            .put("id", JSONObject.NULL)
            .put("album", JSONObject.NULL)
            .put("artist", JSONObject.NULL)
            .put("artistId", JSONObject.NULL)
            .put("duration", JSONObject.NULL)
            .put("lastPlayEpoch", JSONObject.NULL)
            .put("path", JSONObject.NULL)
            .put("title", JSONObject.NULL)
            .put("type", JSONObject.NULL)
            .put("year", JSONObject.NULL)
            .put("country", JSONObject.NULL)

        val parsed = NowPlaying.fromJson(json)

        assertNull(parsed.id)
        assertNull(parsed.album)
        assertNull(parsed.artist)
        assertNull(parsed.artistId)
        assertNull(parsed.duration)
        assertNull(parsed.lastPlayEpoch)
        assertNull(parsed.path)
        assertNull(parsed.title)
        assertNull(parsed.type)
        assertNull(parsed.year)
        assertNull(parsed.country)
    }

    @Test
    fun fromJsonAndToJson_roundTripValidFieldsAndDropNonFiniteDuration() {
        val json = JSONObject()
            .put("id", 42)
            .put("album", "Some Album")
            .put("artist", "Some Artist")
            .put("artistId", 7)
            .put("duration", 123.45)
            .put("lastPlayEpoch", 1700000000L)
            .put("path", "/music/track.mp3")
            .put("title", "Some Title")
            .put("type", "FULL_TRACK")
            .put("year", 1972)
            .put("country", "PL")

        val parsed = NowPlaying.fromJson(json)
        val roundTripped = NowPlaying.fromJson(parsed.toJson())
        assertEquals(parsed, roundTripped)

        val withNaNDuration = parsed.copy(duration = Double.NaN)
        assertFalse(withNaNDuration.toJson().has("duration"))

        val withInfiniteDuration = parsed.copy(duration = Double.POSITIVE_INFINITY)
        assertFalse(withInfiniteDuration.toJson().has("duration"))
    }

    @Test
    fun fromJson_withEmptyObjectAndBlankStrings_returnsNulls() {
        val empty = NowPlaying.fromJson(JSONObject())
        assertNull(empty.id)
        assertNull(empty.title)
        assertNull(empty.artist)

        val blanks = NowPlaying.fromJson(
            JSONObject()
                .put("title", "")
                .put("artist", "")
                .put("album", "")
        )
        assertNull(blanks.title)
        assertNull(blanks.artist)
        assertNull(blanks.album)
    }

    @Test
    fun bookmarkKey_combinesTitleArtistAndEpoch() {
        val track = NowPlaying(title = "Song", artist = "Artist", lastPlayEpoch = 12345L)
        assertEquals("Song-Artist-12345", track.bookmarkKey())
    }
}
