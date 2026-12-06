package net.tspigot.radio

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.tspigot.radio.ui.viewmodel.SettingsViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsViewModelTest {
    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        AppSettings.setChatName(app, "")
        AppSettings.setBookmarkOnLike(app, true)
        AppSettings.setLargeBuffer(app, false)
    }

    @Test
    fun settingsViewModel_updatesChatNameAndBookmarkPreference() {
        val viewModel = SettingsViewModel(app)

        assertEquals("", viewModel.uiState.value.chatName)
        assertTrue(viewModel.uiState.value.bookmarkOnLike)
        assertFalse(viewModel.uiState.value.largeBuffer)

        viewModel.setChatName("  TestUser  ")
        assertEquals("TestUser", viewModel.uiState.value.chatName)
        assertEquals("TestUser", AppSettings.getChatName(app))

        viewModel.setBookmarkOnLike(false)
        assertFalse(viewModel.uiState.value.bookmarkOnLike)
        assertFalse(AppSettings.getBookmarkOnLike(app))

        viewModel.setLargeBuffer(true)
        assertTrue(viewModel.uiState.value.largeBuffer)
        assertTrue(AppSettings.getLargeBuffer(app))
    }
}
