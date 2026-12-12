package net.tspigot.radio.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import net.tspigot.radio.AppSettings
import net.tspigot.radio.data.ChatRepository
import net.tspigot.radio.data.cover.CoverProviderPreference
import net.tspigot.radio.data.cover.SongCoverRepository

data class CoverProviderOption(
    val id: String,
    val displayName: String,
    val enabled: Boolean,
)

data class SettingsUiState(
    val chatName: String = "",
    val bookmarkOnLike: Boolean = true,
    val largeBuffer: Boolean = false,
    val coverProviders: List<CoverProviderOption> = emptyList(),
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState = _uiState.asStateFlow()

    init { refresh() }

    fun refresh() {
        val app = getApplication<Application>()
        val providersById = SongCoverRepository.defaultProviders.associateBy { it.id }
        val coverOptions = AppSettings.getCoverProviderPreferences(app).mapNotNull { pref ->
            val provider = providersById[pref.id] ?: return@mapNotNull null
            CoverProviderOption(
                id = provider.id,
                displayName = provider.displayName,
                enabled = pref.enabled,
            )
        }
        _uiState.value = SettingsUiState(
            chatName = AppSettings.getChatName(app),
            bookmarkOnLike = AppSettings.getBookmarkOnLike(app),
            largeBuffer = AppSettings.getLargeBuffer(app),
            coverProviders = coverOptions,
        )
    }

    fun setChatName(name: String) {
        val trimmed = name.trim()
        AppSettings.setChatName(getApplication(), trimmed)
        _uiState.update { it.copy(chatName = trimmed) }
        if (trimmed.isEmpty()) {
            ChatRepository.onChatNameCleared()
        }
    }

    fun setBookmarkOnLike(enabled: Boolean) {
        AppSettings.setBookmarkOnLike(getApplication(), enabled)
        _uiState.update { it.copy(bookmarkOnLike = enabled) }
    }

    fun setLargeBuffer(enabled: Boolean) {
        AppSettings.setLargeBuffer(getApplication(), enabled)
        _uiState.update { it.copy(largeBuffer = enabled) }
    }

    fun setCoverProviders(options: List<CoverProviderOption>) {
        val prefs = options.map { CoverProviderPreference(id = it.id, enabled = it.enabled) }
        AppSettings.setCoverProviderPreferences(getApplication(), prefs)
        SongCoverRepository.default.applyPreferences(prefs)
        _uiState.update { it.copy(coverProviders = options) }
    }
}
