package net.tspigot.radio.ui.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.tspigot.radio.AppSettings
import net.tspigot.radio.BuildConfig
import net.tspigot.radio.data.ChatRepository
import net.tspigot.radio.data.cover.CoverProviderPreference
import net.tspigot.radio.data.cover.SongCoverRepository
import net.tspigot.radio.update.UpdateRepository
import net.tspigot.radio.update.UpdateState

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
    val customUrlsEnabled: Boolean = false,
    val customRadioUrl: String = "",
    val customChatUrl: String = "",
    val updateState: UpdateState = UpdateState(),
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState = _uiState.asStateFlow()

    init {
        refresh()
        if (BuildConfig.ENABLE_SELF_UPDATE) {
            viewModelScope.launch {
                UpdateRepository.state.collect { updateState ->
                    _uiState.update { it.copy(updateState = updateState) }
                }
            }
        }
    }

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
            customUrlsEnabled = AppSettings.getCustomUrlsEnabled(app),
            customRadioUrl = AppSettings.getCustomRadioUrl(app),
            customChatUrl = AppSettings.getCustomChatUrl(app),
            updateState = if (BuildConfig.ENABLE_SELF_UPDATE) {
                UpdateRepository.state.value
            } else {
                UpdateState()
            },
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

    fun setCustomUrlsEnabled(enabled: Boolean) {
        val app = getApplication<Application>()
        val oldChatUrl = AppSettings.getEffectiveChatUrl(app)
        AppSettings.setCustomUrlsEnabled(app, enabled)
        _uiState.update { it.copy(customUrlsEnabled = enabled) }
        if (AppSettings.getEffectiveChatUrl(app) != oldChatUrl) {
            ChatRepository.onChatUrlChanged()
        }
    }

    fun setCustomRadioUrl(url: String) {
        val trimmed = url.trim()
        AppSettings.setCustomRadioUrl(getApplication(), trimmed)
        _uiState.update { it.copy(customRadioUrl = trimmed) }
    }

    fun setCustomChatUrl(url: String) {
        val app = getApplication<Application>()
        val trimmed = url.trim()
        val oldChatUrl = AppSettings.getEffectiveChatUrl(app)
        AppSettings.setCustomChatUrl(app, trimmed)
        _uiState.update { it.copy(customChatUrl = trimmed) }
        if (AppSettings.getEffectiveChatUrl(app) != oldChatUrl) {
            ChatRepository.onChatUrlChanged()
        }
    }

    fun checkForUpdates() {
        if (!BuildConfig.ENABLE_SELF_UPDATE) return
        UpdateRepository.checkForUpdates(getApplication(), manual = true)
    }

    fun downloadOrInstallUpdate(context: Context) {
        if (!BuildConfig.ENABLE_SELF_UPDATE) return
        UpdateRepository.downloadOrInstallUpdate(context)
    }
}
