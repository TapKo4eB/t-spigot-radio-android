package net.tspigot.radio.util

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
}
