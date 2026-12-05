package net.tspigot.radio

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.tspigot.radio.data.BookmarkStore
import net.tspigot.radio.data.NowPlaying
import net.tspigot.radio.ui.viewmodel.HistoryUiState
import net.tspigot.radio.ui.viewmodel.HistoryViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryViewModelTest {
    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        BookmarkStore.saveBookmarks(app, emptyList())
    }

    @Test
    fun historyViewModel_filteringAndBookmark() {
        val savedStateHandle = SavedStateHandle()
        val viewModel = HistoryViewModel(app, savedStateHandle)

        assertFalse(viewModel.uiState.value.showAll)

        viewModel.toggleShowAll()
        assertTrue(viewModel.uiState.value.showAll)

        val mainTrack = NowPlaying(title = "Track A", artist = "Artist A", type = "FULL_TRACK", lastPlayEpoch = 1000L)
        val otherTrack = NowPlaying(title = "Track B", artist = "Artist B", type = "ENV", lastPlayEpoch = 1001L)

        val state = HistoryUiState(entries = listOf(mainTrack, otherTrack), showAll = false)
        assertEquals(listOf(mainTrack), state.visibleEntries)

        val stateAll = HistoryUiState(entries = listOf(mainTrack, otherTrack), showAll = true)
        assertEquals(listOf(mainTrack, otherTrack), stateAll.visibleEntries)

        val bookmarked = viewModel.bookmark(mainTrack)
        assertTrue(bookmarked)
        assertEquals(1, BookmarkStore.getBookmarks(app).size)
    }
}
