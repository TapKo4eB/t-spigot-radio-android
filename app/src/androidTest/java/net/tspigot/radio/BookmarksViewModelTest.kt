package net.tspigot.radio

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.tspigot.radio.data.BookmarkStore
import net.tspigot.radio.data.NowPlaying
import net.tspigot.radio.ui.viewmodel.BookmarksViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookmarksViewModelTest {
    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        BookmarkStore.saveBookmarks(app, emptyList())
    }

    @Test
    fun addAndRemoveBookmarks_updatesStateAndPersists() {
        val track1 = NowPlaying(title = "Song 1", artist = "Artist 1", lastPlayEpoch = 100L)
        val track2 = NowPlaying(title = "Song 2", artist = "Artist 2", lastPlayEpoch = 200L)

        BookmarkStore.addBookmark(app, track1)
        BookmarkStore.addBookmark(app, track2)

        val savedStateHandle = SavedStateHandle()
        val viewModel = BookmarksViewModel(app, savedStateHandle)

        assertEquals(2, viewModel.uiState.value.entries.size)

        val key1 = track1.bookmarkKey()
        viewModel.select(setOf(key1))
        assertEquals(setOf(key1), viewModel.uiState.value.selectedKeys)

        val removed = viewModel.remove(listOf(track1))
        assertEquals(1, removed.size)
        assertEquals(1, viewModel.uiState.value.entries.size)
        assertTrue(viewModel.uiState.value.selectedKeys.isEmpty())

        viewModel.undoRemoval(removed)
        assertEquals(2, viewModel.uiState.value.entries.size)
    }
}
