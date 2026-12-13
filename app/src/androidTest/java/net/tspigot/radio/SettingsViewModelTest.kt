package net.tspigot.radio

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.tspigot.radio.data.cover.CoverProviderPreference
import net.tspigot.radio.ui.viewmodel.CoverProviderOption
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
        AppSettings.setCoverProviderPreferences(app, emptyList())
        AppSettings.setCustomUrlsEnabled(app, false)
        AppSettings.setCustomRadioUrl(app, "")
        AppSettings.setCustomChatUrl(app, "")
    }

    @Test
    fun settingsViewModel_updatesChatNameAndBookmarkPreference() {
        val viewModel = SettingsViewModel(app)

        assertEquals("", viewModel.uiState.value.chatName)
        assertTrue(viewModel.uiState.value.bookmarkOnLike)
        assertFalse(viewModel.uiState.value.largeBuffer)
        assertFalse(viewModel.uiState.value.customUrlsEnabled)
        assertEquals("", viewModel.uiState.value.customRadioUrl)
        assertEquals("", viewModel.uiState.value.customChatUrl)
        assertEquals(
            listOf("itunes", "musicbrainz", "deezer"),
            viewModel.uiState.value.coverProviders.map { it.id }
        )

        viewModel.setChatName("  TestUser  ")
        assertEquals("TestUser", viewModel.uiState.value.chatName)
        assertEquals("TestUser", AppSettings.getChatName(app))

        viewModel.setBookmarkOnLike(false)
        assertFalse(viewModel.uiState.value.bookmarkOnLike)
        assertFalse(AppSettings.getBookmarkOnLike(app))

        viewModel.setLargeBuffer(true)
        assertTrue(viewModel.uiState.value.largeBuffer)
        assertTrue(AppSettings.getLargeBuffer(app))

        val reordered = listOf(
            CoverProviderOption("musicbrainz", "MusicBrainz", enabled = true),
            CoverProviderOption("deezer", "Deezer", enabled = true),
            CoverProviderOption("itunes", "iTunes", enabled = false)
        )
        viewModel.setCoverProviders(reordered)
        assertEquals(reordered, viewModel.uiState.value.coverProviders)
        assertEquals(
            listOf(
                CoverProviderPreference("musicbrainz", enabled = true),
                CoverProviderPreference("deezer", enabled = true),
                CoverProviderPreference("itunes", enabled = false)
            ),
            AppSettings.getCoverProviderPreferences(app)
        )

        viewModel.setCustomUrlsEnabled(true)
        assertTrue(viewModel.uiState.value.customUrlsEnabled)
        assertTrue(AppSettings.getCustomUrlsEnabled(app))

        viewModel.setCustomRadioUrl("  http://example.com/stream.mp3  ")
        assertEquals("http://example.com/stream.mp3", viewModel.uiState.value.customRadioUrl)
        assertEquals("http://example.com/stream.mp3", AppSettings.getCustomRadioUrl(app))
        assertTrue(AppSettings.isUsingCustomRadioUrl(app))

        viewModel.setCustomChatUrl("  ws://example.com/chat  ")
        assertEquals("ws://example.com/chat", viewModel.uiState.value.customChatUrl)
        assertEquals("ws://example.com/chat", AppSettings.getCustomChatUrl(app))

        viewModel.setCustomUrlsEnabled(false)
        assertFalse(AppSettings.isUsingCustomRadioUrl(app))
        assertEquals(AppSettings.DEFAULT_RADIO_URL, AppSettings.getEffectiveRadioUrl(app))
        assertEquals(AppSettings.DEFAULT_CHAT_URL, AppSettings.getEffectiveChatUrl(app))
    }
}
