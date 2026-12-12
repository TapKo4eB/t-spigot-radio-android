package net.tspigot.radio.ui.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerStateMappingTest {

    private val strings = PlayerStatusStrings(
        buffering = "Buffering...",
        noNetwork = "No network available",
        playbackError = { code -> "Playback error ($code)" }
    )

    @Test
    fun resolveStatus_surfacesErrorsAndNetworkLoss() {
        assertEquals(
            "Playback error (ERROR_CODE_IO_UNSPECIFIED)",
            resolvePlayerStatusMessage("ERROR_CODE_IO_UNSPECIFIED", true, false, true, strings)
        )
        assertEquals(
            "No network available",
            resolvePlayerStatusMessage("ERROR_CODE_IO_NETWORK_CONNECTION_FAILED", true, false, false, strings)
        )
        assertEquals(
            "Buffering...",
            resolvePlayerStatusMessage(null, true, false, true, strings)
        )
        assertEquals(
            "No network available",
            resolvePlayerStatusMessage(null, true, false, false, strings)
        )
        assertNull(resolvePlayerStatusMessage(null, true, true, true, strings))
        assertNull(resolvePlayerStatusMessage(null, false, false, false, strings))
    }

    @Test
    fun computePlayerUiState_resetsFavoriteOnlyWhenTrackChanges() {
        val initial = PlayerUiState(
            mainTitle = "Song A",
            mainArtist = "Artist A",
            isFavorited = true
        )

        val sameTrack = computePlayerUiState(
            current = initial,
            mainId = 10,
            mainLastPlayEpoch = 1000L,
            title = "Song A",
            artist = "Artist A",
            otherTracks = listOf("Voice" to "DJ"),
            playWhenReady = true,
            hasError = false,
            statusMessage = null
        )
        assertTrue(sameTrack.isFavorited)
        assertTrue(sameTrack.userWantsPlaying)
        assertEquals(10, sameTrack.mainId)
        assertEquals(1000L, sameTrack.mainLastPlayEpoch)

        val nextTrack = computePlayerUiState(
            current = sameTrack,
            mainId = 11,
            mainLastPlayEpoch = 2000L,
            title = "Song B",
            artist = "Artist B",
            otherTracks = emptyList(),
            playWhenReady = true,
            hasError = true,
            statusMessage = "Playback error (X)"
        )
        assertFalse(nextTrack.isFavorited)
        assertFalse(nextTrack.userWantsPlaying)
        assertEquals("Playback error (X)", nextTrack.statusMessage)
    }

    @Test
    fun buildCoverQuery_skipsPlaceholdersAndNonMusicTypes() {
        val placeholderTitles = setOf("t spigot radio", "Unknown track")
        val placeholderArtists = setOf("only real music", "Unknown artist")

        assertNull(
            buildCoverQuery(
                title = "t spigot radio",
                artist = "only real music",
                album = null,
                trackType = null,
                placeholderTitles = placeholderTitles,
                placeholderArtists = placeholderArtists
            )
        )
        assertNull(
            buildCoverQuery(
                title = "Station Bumper",
                artist = "Radio",
                album = null,
                trackType = "BUMP",
                placeholderTitles = placeholderTitles,
                placeholderArtists = placeholderArtists
            )
        )
        assertNull(
            buildCoverQuery(
                title = "Ad Break",
                artist = "Sponsor",
                album = null,
                trackType = "COMMERCIAL",
                placeholderTitles = placeholderTitles,
                placeholderArtists = placeholderArtists
            )
        )

        val valid = buildCoverQuery(
            title = "Put Everything Together (1972 Poland)",
            artist = "PLUS",
            album = "Debut",
            trackType = "FULL_TRACK",
            placeholderTitles = placeholderTitles,
            placeholderArtists = placeholderArtists
        )!!
        assertEquals("Put Everything Together (1972 Poland)", valid.title)
        assertEquals("PLUS", valid.artist)
        assertEquals("Debut", valid.album)

        val unknownArtist = buildCoverQuery(
            title = "Mystery Track",
            artist = "Unknown artist",
            album = null,
            trackType = "AMBIENCE",
            placeholderTitles = placeholderTitles,
            placeholderArtists = placeholderArtists
        )!!
        assertEquals("Mystery Track", unknownArtist.title)
        assertEquals("", unknownArtist.artist)
    }
}
