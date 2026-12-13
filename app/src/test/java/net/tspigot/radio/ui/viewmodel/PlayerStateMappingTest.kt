package net.tspigot.radio.ui.viewmodel

import androidx.media3.common.Player
import net.tspigot.radio.service.BufferProgress
import net.tspigot.radio.service.BufferProgressTracker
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
    fun resolveStatus_formatsHybridBufferingProgress() {
        val progress = BufferProgress(
            bytesTransferred = 14_336L,
            bufferedMs = 1_250L,
            targetBufferMs = 2_500L
        )
        assertEquals(
            "Buffering... [14 KB \u00B7 1250/2500 ms]",
            resolvePlayerStatusMessage(null, true, false, true, strings, progress)
        )
        assertEquals(
            "No network available",
            resolvePlayerStatusMessage(null, true, false, false, strings, progress)
        )
        assertEquals(
            "Playback error (ERROR_CODE_TIMEOUT)",
            resolvePlayerStatusMessage("ERROR_CODE_TIMEOUT", true, false, true, strings, progress)
        )
        assertNull(resolvePlayerStatusMessage(null, true, true, true, strings, progress))
    }

    @Test
    fun formatByteCountAndBufferingStatus_handlesBoundsAndUnits() {
        assertEquals("0 B", formatByteCount(-10L))
        assertEquals("512 B", formatByteCount(512L))
        assertEquals("14 KB", formatByteCount(14 * 1024L))
        assertEquals("1.5 MB", formatByteCount((1.5 * 1024 * 1024).toLong()))

        assertEquals(
            "Buffering... [20 KB \u00B7 2500/2500 ms]",
            formatBufferingStatus(
                "Buffering...",
                BufferProgress(bytesTransferred = 20_480L, bufferedMs = 3_100L, targetBufferMs = 2_500L)
            )
        )
        assertEquals("Buffering...", formatBufferingStatus("Buffering...", null))
        assertEquals(
            "Buffering...",
            formatBufferingStatus("Buffering...", BufferProgress(100L, 100L, 0L))
        )
    }

    @Test
    fun bufferProgressTracker_tracksInitialRebufferThrottlingAndClears() {
        var nowMs = 1_000L
        val emissions = mutableListOf<BufferProgress?>()
        val tracker = BufferProgressTracker(clockMs = { nowMs }) { emissions += it }
        tracker.updateBufferThresholds(initialBufferMs = 2_500L, rebufferMs = 5_000L)

        // Initial buffering starts and emits immediately
        tracker.onPlaybackStateChanged(Player.STATE_BUFFERING, playWhenReady = true)
        assertEquals(BufferProgress(0L, 0L, 2_500L), emissions.last())

        // Sub-100ms updates are throttled
        nowMs += 50L
        tracker.onBytesReceived(4_096L)
        assertEquals(1, emissions.size)

        // After 100ms, bytes and buffered ms emit together
        nowMs += 60L
        tracker.onLoadControlSample(bufferedDurationUs = 1_250_000L, rebuffering = false)
        assertEquals(BufferProgress(4_096L, 1_250L, 2_500L), emissions.last())

        // Becoming ready clears progress and marks stream as having played
        tracker.onPlaybackStateChanged(Player.STATE_READY, playWhenReady = true)
        assertNull(emissions.last())

        // Bytes received while playing do not emit
        nowMs += 200L
        tracker.onBytesReceived(8_192L)
        assertNull(emissions.last())

        // Subsequent buffering uses rebuffer threshold and resets byte count
        nowMs += 200L
        tracker.onPlaybackStateChanged(Player.STATE_BUFFERING, playWhenReady = true)
        assertEquals(BufferProgress(0L, 0L, 5_000L), emissions.last())

        // Stopping clears progress and resets rebuffer state
        tracker.onPlaybackStateChanged(Player.STATE_IDLE, playWhenReady = false)
        assertNull(emissions.last())

        nowMs += 200L
        tracker.onPlaybackStateChanged(Player.STATE_BUFFERING, playWhenReady = true)
        assertEquals(BufferProgress(0L, 0L, 2_500L), emissions.last())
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

        val customRadio = computePlayerUiState(
            current = sameTrack,
            mainId = null,
            mainLastPlayEpoch = null,
            title = "Whatever you are tuning into bro",
            artist = "best musicians ever",
            otherTracks = emptyList(),
            playWhenReady = true,
            hasError = false,
            statusMessage = null,
            isCustomRadio = true
        )
        assertTrue(customRadio.isCustomRadio)
        assertFalse(customRadio.isFavorited)
    }

    @Test
    fun buildCoverQuery_skipsPlaceholdersAndNonMusicTypes() {
        val placeholderTitles = setOf(
            "t spigot radio",
            "Unknown track",
            "Whatever you are tuning into bro"
        )
        val placeholderArtists = setOf(
            "only real music",
            "Unknown artist",
            "best musicians ever"
        )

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
                title = "Whatever you are tuning into bro",
                artist = "best musicians ever",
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
