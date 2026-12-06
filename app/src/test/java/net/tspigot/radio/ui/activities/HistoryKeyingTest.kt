package net.tspigot.radio.ui.activities

import net.tspigot.radio.data.NowPlaying
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryKeyingTest {

    @Test
    fun keyHistoryEntries_producesUniqueKeysForDuplicatesAndNulls() {
        val entries = listOf(
            NowPlaying(id = null, lastPlayEpoch = null, title = "A", artist = "X"),
            NowPlaying(id = null, lastPlayEpoch = null, title = "A", artist = "X"),
            NowPlaying(id = 1, lastPlayEpoch = 100L, title = "B", artist = "Y"),
            NowPlaying(id = 1, lastPlayEpoch = 100L, title = "B", artist = "Y")
        )

        val keys = keyHistoryEntries(entries).map { it.first }
        assertEquals(entries.size, keys.toSet().size)
    }
}
