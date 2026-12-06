package net.tspigot.radio.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.tspigot.radio.AppSettings
import net.tspigot.radio.data.ChatMessage
import net.tspigot.radio.data.ChatRepository

data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val connected: Boolean = false,
    val input: String = "",
    val receivedCount: Long = 0,
    val resetCount: Long = 0,
    val isTtsEnabled: Boolean = false
)

class ChatViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {
    private val _uiState = MutableStateFlow(
        ChatUiState(
            input = savedStateHandle["input"] ?: "",
            isTtsEnabled = AppSettings.getTtsEnabled(application)
        )
    )
    val uiState = _uiState.asStateFlow()

    init {
        ChatRepository.acquire(application, this)

        viewModelScope.launch {
            ChatRepository.connected.collect { isConnected ->
                _uiState.update { it.copy(connected = isConnected) }
            }
        }
        viewModelScope.launch {
            ChatRepository.isTtsEnabled.collect { enabled ->
                _uiState.update { it.copy(isTtsEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            ChatRepository.receivedCount.collect { count ->
                _uiState.update {
                    it.copy(
                        messages = ChatRepository.store.messages,
                        receivedCount = count
                    )
                }
            }
        }
        viewModelScope.launch {
            ChatRepository.resetCount.collect { count ->
                _uiState.update {
                    it.copy(
                        messages = ChatRepository.store.messages,
                        resetCount = count
                    )
                }
            }
        }
    }

    fun toggleTts() {
        ChatRepository.toggleTts(getApplication())
    }

    fun updateInput(input: String) {
        savedStateHandle["input"] = input
        _uiState.update { it.copy(input = input) }
    }

    fun sendInput() {
        val text = _uiState.value.input.trim()
        if (text.isEmpty()) return
        if (ChatRepository.sendInput(getApplication(), text)) {
            updateInput("")
        }
    }

    fun sendLike(): Boolean = ChatRepository.sendLike(getApplication())

    fun reconnect() {
        ChatRepository.reconnect()
    }

    override fun onCleared() {
        ChatRepository.release(this)
        super.onCleared()
    }
}
