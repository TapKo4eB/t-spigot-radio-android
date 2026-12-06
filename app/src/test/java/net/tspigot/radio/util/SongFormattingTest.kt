package net.tspigot.radio.util

import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import net.tspigot.radio.data.NowPlaying
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SongFormattingTest {

    @Test
    fun parseSongTitle_withParenthesesAtEnd_splitsMainAndBracket() {
        val title = "Put Everything Together by PLUS  (1972 Poland)"
        val (main, bracket) = parseSongTitle(title)
        assertEquals("Put Everything Together by PLUS", main)
        assertEquals("(1972 Poland)", bracket)
    }

    @Test
    fun parseSongTitle_withoutParentheses_returnsNullBracket() {
        val title = "Awesome Track Title"
        val (main, bracket) = parseSongTitle(title)
        assertEquals("Awesome Track Title", main)
        assertNull(bracket)
    }

    @Test
    fun parseSongTitle_withMultipleParentheses_extractsOnlyTrailingBracket() {
        val title = "Track (Remix) (2020 USA)"
        val (main, bracket) = parseSongTitle(title)
        assertEquals("Track (Remix)", main)
        assertEquals("(2020 USA)", bracket)
    }

    @Test
    fun parseSongTitle_emptyTitle_returnsEmptyMainAndNullBracket() {
        val (main, bracket) = parseSongTitle("")
        assertEquals("", main)
        assertNull(bracket)
    }

    @Test
    fun buildTitleLine_formatsEpochTimestampAndTrailingBracket() {
        val formatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
            .withZone(ZoneOffset.UTC)
        val track = NowPlaying(
            title = "Put Everything Together (1972)",
            lastPlayEpoch = 3661L // 01:01:01 UTC
        )
        val result = buildTitleLine(track, formatter)
        assertEquals("01:01:01  Put Everything Together (1972)", result.text)
    }

    @Test
    fun buildTitleLine_withoutTimestamp_omitsPrefix() {
        val formatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
            .withZone(ZoneOffset.UTC)
        val track = NowPlaying(title = "Track Only", lastPlayEpoch = null)
        val result = buildTitleLine(track, formatter)
        assertEquals("Track Only", result.text)
    }

    @Test
    fun buildArtistLine_prependsBy() {
        val track = NowPlaying(artist = "PLUS")
        assertEquals("by PLUS", buildArtistLine(track).text)
    }
}
