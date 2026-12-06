package net.tspigot.radio.util

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import net.tspigot.radio.R
import net.tspigot.radio.data.NowPlaying

object SongColors {
    val Timestamp = Color(0xFF888888)
    val Artist = Color(0xFFB0B0B0)
    val Bracket = Color(0xFF6A806A)
}

object SongStyles {
    val Title = SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
    val Artist = SpanStyle(fontWeight = FontWeight.Normal, fontStyle = FontStyle.Normal, color = SongColors.Artist)
    val Bracket = SpanStyle(fontStyle = FontStyle.Italic, color = SongColors.Bracket)
    val Timestamp = SpanStyle(color = SongColors.Timestamp)
}

private val TRAILING_BRACKET_REGEX = Regex("""\s*(\([^()]*\))\s*$""")

/**
 * Splits a song title into the main part and a trailing "(...)" annotation, if present.
 * "Put Everything Together by PLUS  (1972 Poland)" ->
 *   ("Put Everything Together by PLUS", "(1972 Poland)")
 */
fun parseSongTitle(title: String): Pair<String, String?> {
    val match = TRAILING_BRACKET_REGEX.find(title)
    return if (match != null) {
        val bracketPart = match.groupValues[1]
        val mainPart = title.substring(0, match.range.first).trimEnd()
        mainPart to bracketPart
    } else {
        title to null
    }
}

@Composable
fun HistoryLine(track: NowPlaying, timeFormat: DateTimeFormatter, modifier: Modifier = Modifier) {
    val titleLine = remember(track.title, track.lastPlayEpoch, timeFormat) {
        buildTitleLine(track, timeFormat)
    }
    val formattedArtist = if (track.artist.isNullOrBlank()) {
        null
    } else {
        stringResource(R.string.track_by_artist, track.artist)
    }
    val artistLine = remember(formattedArtist) {
        formattedArtist?.let { buildArtistLine(track, it) }
    }
    Column(modifier = modifier) {
        Text(text = titleLine)
        artistLine?.let { Text(text = it) }
    }
}

fun buildTitleLine(track: NowPlaying, timeFormat: DateTimeFormatter): AnnotatedString =
    buildAnnotatedString {
        track.lastPlayEpoch?.let { epochSeconds ->
            val formattedTime = Instant.ofEpochSecond(epochSeconds)
                .atZone(ZoneId.systemDefault())
                .format(timeFormat)
            withStyle(SongStyles.Timestamp) { append(formattedTime) }
            append("  ")
        }
        val (title, bracket) = parseSongTitle(track.title.orEmpty())
        withStyle(SongStyles.Title) { append(title) }
        if (bracket != null) {
            append(" ")
            withStyle(SongStyles.Bracket) { append(bracket) }
        }
    }

fun buildArtistLine(
    track: NowPlaying,
    formattedArtist: String = "by ${track.artist}"
): AnnotatedString =
    buildAnnotatedString {
        withStyle(SongStyles.Artist) { append(formattedArtist) }
    }