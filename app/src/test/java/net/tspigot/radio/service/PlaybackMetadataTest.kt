package net.tspigot.radio.service

import net.tspigot.radio.data.NowPlaying
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackMetadataTest {

    @Test
    fun selectTrackMetadata_picksFirstMainAndPreservesPipesInOthers() {
        val tracks = listOf(
            NowPlaying(id = 1, title = "Intro", artist = "Host", type = "VOICE"),
            NowPlaying(
                id = 2,
                title = "Main Song",
                artist = "Main Artist",
                album = "Main Album",
                type = "FULL_TRACK",
                lastPlayEpoch = 500L
            ),
            NowPlaying(id = 3, title = "Second Main", artist = "Ignored", type = "FULL_TRACK"),
            NowPlaying(id = 4, title = "Rain | Thunder", artist = "Nature | FX", type = "ENV")
        )

        val selected = selectTrackMetadata(tracks, "Unknown track", "Unknown artist")!!

        assertEquals("Main Song", selected.title)
        assertEquals("Main Artist", selected.artist)
        assertEquals("Main Album", selected.album)
        assertEquals("FULL_TRACK", selected.mainType)
        assertEquals(2, selected.mainId)
        assertEquals(500L, selected.mainLastPlayEpoch)
        assertEquals(listOf("Intro", "Rain | Thunder"), selected.otherTitles)
        assertEquals(listOf("Host", "Nature | FX"), selected.otherArtists)
    }

    @Test
    fun selectTrackMetadata_returnsNullWhenNoMainTrack() {
        val tracks = listOf(
            NowPlaying(id = 1, title = "Voiceover", artist = "DJ", type = "VOICE")
        )
        assertNull(selectTrackMetadata(tracks, "Unknown track", "Unknown artist"))
    }

    @Test
    fun selectTrackMetadata_usesFallbacksForNullTitleAndArtist() {
        val tracks = listOf(
            NowPlaying(id = 9, title = null, artist = null, type = "BED")
        )
        val selected = selectTrackMetadata(tracks, "Unknown track", "Unknown artist")!!
        assertEquals("Unknown track", selected.title)
        assertEquals("Unknown artist", selected.artist)
    }
}
