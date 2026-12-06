package net.tspigot.radio.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.tspigot.radio.AppSettings
import net.tspigot.radio.BuildConfig
import net.tspigot.radio.R
import net.tspigot.radio.util.ChatTtsHelper
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import kotlin.time.Duration.Companion.seconds

object ChatRepository {
    private const val TAG = "ChatRepository"

    val store = ChatMessageStore()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _receivedCount = MutableStateFlow(0L)
    val receivedCount: StateFlow<Long> = _receivedCount.asStateFlow()

    private val _resetCount = MutableStateFlow(0L)
    val resetCount: StateFlow<Long> = _resetCount.asStateFlow()

    private val _isTtsEnabled = MutableStateFlow(false)
    val isTtsEnabled: StateFlow<Boolean> = _isTtsEnabled.asStateFlow()

    private var socket: WebSocket? = null
    private var sentNameOnSocket: String? = null
    private var reconnectJob: Job? = null
    private var consumerJob: Job? = null
    private var generation = 0
    private var isStarted = false
    private val activeClients = mutableSetOf<Any>()
    var isPlaybackActive: Boolean = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var ttsHelper: ChatTtsHelper? = null

    fun acquire(context: Context, client: Any) {
        activeClients.add(client)
        val ttsEnabled = AppSettings.getTtsEnabled(context)
        _isTtsEnabled.value = ttsEnabled
        if (ttsEnabled && ttsHelper == null) {
            ttsHelper = ChatTtsHelper(context.applicationContext)
        }
        if (isStarted) return
        isStarted = true

        consumerJob?.cancel()
        consumerJob = scope.launch {
            while (isActive) {
                val batch = store.applyNextBatch()
                _receivedCount.update { it + batch.addedCount }
                if (batch.cleared) {
                    _resetCount.update { it + 1 }
                }

                if (isPlaybackActive && _isTtsEnabled.value && batch.newLiveMessages.isNotEmpty()) {
                    batch.newLiveMessages.forEach { ttsHelper?.speakMessage(it) }
                }
            }
        }

        reconnect()
    }

    fun release(client: Any) {
        if (!activeClients.remove(client)) return
        if (activeClients.isEmpty()) {
            stop()
        }
    }

    private fun stop() {
        isStarted = false
        ++generation
        consumerJob?.cancel()
        consumerJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        socket?.close(1000, "service stop")
        socket = null
        sentNameOnSocket = null
        _connected.value = false
        ttsHelper?.shutdown()
        ttsHelper = null
    }

    fun setTtsEnabled(context: Context, enabled: Boolean) {
        AppSettings.setTtsEnabled(context, enabled)
        _isTtsEnabled.value = enabled
        if (enabled) {
            if (isStarted && ttsHelper == null) {
                ttsHelper = ChatTtsHelper(context.applicationContext)
            }
        } else {
            ttsHelper?.shutdown()
            ttsHelper = null
        }
    }

    fun toggleTts(context: Context) {
        setTtsEnabled(context, !_isTtsEnabled.value)
    }

    fun stopTtsSpeech() {
        ttsHelper?.stop()
    }

    fun onChatNameCleared() {
        if (isStarted && sentNameOnSocket != null) {
            reconnect()
        }
    }

    fun reconnect() {
        if (!isStarted) return
        reconnectJob?.cancel()
        reconnectJob = null
        val currentGeneration = ++generation
        socket?.close(1000, "reconnect")
        socket = null
        sentNameOnSocket = null
        _connected.value = false

        fun publish(action: () -> Unit) {
            scope.launch {
                if (isStarted && generation == currentGeneration) action()
            }
        }

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = publish {
                logDebug { "WebSocket opened" }
                store.reset()
                _connected.value = true
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                logDebug { "Message received: $text" }
                try {
                    val json = JSONObject(text)
                    val isHistory = json.has("history")
                    val messages = if (isHistory) {
                        json.optJSONArray("history")?.let { parseHistoryMessages(it) }.orEmpty()
                    } else listOfNotNull(parseChatMessage(json))
                    publish { store.post(messages, isHistory = isHistory) }
                } catch (_: Exception) {
                    Log.w(TAG, "Failed to parse incoming chat message")
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = publish {
                logDebug { "WebSocket closing - Code: $code, Reason: $reason" }
                _connected.value = false
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = publish {
                logDebug { "WebSocket closed - Code: $code, Reason: $reason" }
                connectionLost()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = publish {
                logDebug { "WebSocket failure: Cause: ${t.cause} Message: ${t.message}" }
                connectionLost()
            }
        }

        socket = ChatSocketClient.connect(listener)
    }

    private fun connectionLost() {
        if (!isStarted) return
        ++generation
        socket = null
        sentNameOnSocket = null
        _connected.value = false
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(10.seconds)
            reconnectJob = null
            reconnect()
        }
    }

    fun sendInput(context: Context, input: String): Boolean {
        val text = input.trim()
        if (!_connected.value || text.isEmpty()) return false
        if (text.startsWith("/")) {
            val parsed = parseSlashCommand(text)
            val command = parsed?.command.orEmpty()
            val args = parsed?.argsText.orEmpty()
            if (parsed == null || command !in VALID_COMMANDS) {
                store.post(listOf(localSystemMessage(context.getString(R.string.chat_unknown_command, command))))
                return true
            }
            if (command == "name") {
                if (args.isEmpty()) {
                    store.post(listOf(localSystemMessage(context.getString(R.string.chat_usage_name))))
                } else {
                    AppSettings.setChatName(context, args)
                    val ws = socket
                    val payload = buildNamePayload(args)
                    if (ws != null && ws.send(payload.json)) {
                        sentNameOnSocket = args
                        AppSettings.setExplicitNameChangePending(context, false)
                    }
                }
                return true
            }
            if (command == "say") {
                if (args.isEmpty()) {
                    store.post(listOf(localSystemMessage(context.getString(R.string.chat_usage_say))))
                    return true
                }
                return sendUserPayload(context, JSONObject().put("type", "message").put("text", args).toString())
            }
        }
        val payload = buildOutgoingPayload(text)
        return payload != null && sendUserPayload(context, payload.json)
    }

    fun sendLike(context: Context): Boolean = buildOutgoingPayload("/like")?.let {
        sendUserPayload(context, it.json)
    } ?: false

    private fun sendUserPayload(context: Context, json: String): Boolean {
        if (!_connected.value) return false
        val ws = socket ?: return false
        val name = AppSettings.getChatName(context)
        if (name.isNotBlank()) {
            val explicitPending = AppSettings.getExplicitNameChangePending(context)
            if (explicitPending || sentNameOnSocket != name) {
                val payload = if (explicitPending) {
                    buildNamePayload(name)
                } else {
                    buildRefreshNamePayload(name)
                }
                if (ws.send(payload.json)) {
                    sentNameOnSocket = name
                    if (explicitPending) {
                        AppSettings.setExplicitNameChangePending(context, false)
                    }
                }
            }
        }
        logDebug { "Sending in chat: $json" }
        return ws.send(json)
    }

    private inline fun logDebug(message: () -> String) {
        if (BuildConfig.DEBUG) {
            Log.d(TAG, message())
        }
    }
}
