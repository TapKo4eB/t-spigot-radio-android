package net.tspigot.radio.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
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

private const val RECONNECT_DELAY_MS = 10_000L

internal interface ChatSocket {
    fun send(text: String): Boolean
    fun close(code: Int, reason: String?): Boolean
}

internal interface ChatSocketListener {
    fun onOpen()
    fun onMessage(text: String)
    fun onClosing(code: Int, reason: String)
    fun onClosed(code: Int, reason: String)
    fun onFailure(cause: Throwable?, message: String?)
}

internal interface ChatTtsSpeaker {
    fun speakMessage(message: ChatMessage)
    fun stop()
    fun shutdown()
}

internal interface ChatEnvironment {
    fun getChatName(): String
    fun setChatName(name: String)
    fun getChatUrl(): String
    fun getExplicitNameChangePending(): Boolean
    fun setExplicitNameChangePending(pending: Boolean)
    fun getTtsEnabled(): Boolean
    fun setTtsEnabled(enabled: Boolean)
    fun unknownCommandMessage(command: String): String
    fun usageNameMessage(): String
    fun usageSayMessage(): String
    fun createTtsSpeaker(): ChatTtsSpeaker?
    fun logDebug(message: () -> String)
    fun logWarn(message: String)
}

internal class ChatController(
    private val scope: CoroutineScope,
    private val connectSocket: (String, ChatSocketListener) -> ChatSocket,
    private val delayMillis: suspend (Long) -> Unit = { delay(it) },
    mergeDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    val store = ChatMessageStore(mergeDispatcher)

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _receivedCount = MutableStateFlow(0L)
    val receivedCount: StateFlow<Long> = _receivedCount.asStateFlow()

    private val _resetCount = MutableStateFlow(0L)
    val resetCount: StateFlow<Long> = _resetCount.asStateFlow()

    private val _isTtsEnabled = MutableStateFlow(false)
    val isTtsEnabled: StateFlow<Boolean> = _isTtsEnabled.asStateFlow()

    private var socket: ChatSocket? = null
    private var activeChatUrl: String? = null
    private var sentNameOnSocket: String? = null
    private var reconnectJob: Job? = null
    private var consumerJob: Job? = null
    private var generation = 0
    private var isStarted = false
    private val activeClients = mutableSetOf<Any>()
    var isPlaybackActive: Boolean = false
    private var ttsSpeaker: ChatTtsSpeaker? = null
    private var currentEnv: ChatEnvironment? = null

    fun acquire(env: ChatEnvironment, client: Any) {
        currentEnv = env
        activeClients.add(client)
        val ttsEnabled = env.getTtsEnabled()
        _isTtsEnabled.value = ttsEnabled
        if (ttsEnabled && ttsSpeaker == null) {
            ttsSpeaker = env.createTtsSpeaker()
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
                    batch.newLiveMessages.forEach { ttsSpeaker?.speakMessage(it) }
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
        activeChatUrl = null
        sentNameOnSocket = null
        _connected.value = false
        ttsSpeaker?.shutdown()
        ttsSpeaker = null
    }

    fun setTtsEnabled(env: ChatEnvironment, enabled: Boolean) {
        currentEnv = env
        env.setTtsEnabled(enabled)
        _isTtsEnabled.value = enabled
        if (enabled) {
            if (isStarted && ttsSpeaker == null) {
                ttsSpeaker = env.createTtsSpeaker()
            }
        } else {
            ttsSpeaker?.shutdown()
            ttsSpeaker = null
        }
    }

    fun toggleTts(env: ChatEnvironment) {
        setTtsEnabled(env, !_isTtsEnabled.value)
    }

    fun stopTtsSpeech() {
        ttsSpeaker?.stop()
    }

    fun onChatNameCleared() {
        if (isStarted && sentNameOnSocket != null) {
            reconnect()
        }
    }

    fun onChatUrlChanged() {
        if (!isStarted) return
        val env = currentEnv ?: return
        val newUrl = env.getChatUrl()
        if (newUrl != activeChatUrl) {
            store.reset()
            reconnect()
        }
    }

    fun reconnect() {
        if (!isStarted) return
        val env = currentEnv ?: return
        val url = env.getChatUrl()
        activeChatUrl = url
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

        val listener = object : ChatSocketListener {
            override fun onOpen() = publish {
                env.logDebug { "WebSocket opened" }
                store.reset()
                _connected.value = true
            }

            override fun onMessage(text: String) {
                env.logDebug { "Message received: $text" }
                try {
                    val json = JSONObject(text)
                    val isHistory = json.has("history")
                    val messages = if (isHistory) {
                        json.optJSONArray("history")?.let { parseHistoryMessages(it) }.orEmpty()
                    } else {
                        listOfNotNull(parseChatMessage(json))
                    }
                    publish { store.post(messages, isHistory = isHistory) }
                } catch (_: Exception) {
                    env.logWarn("Failed to parse incoming chat message")
                }
            }

            override fun onClosing(code: Int, reason: String) = publish {
                env.logDebug { "WebSocket closing - Code: $code, Reason: $reason" }
                _connected.value = false
                socket?.close(code, reason)
            }

            override fun onClosed(code: Int, reason: String) = publish {
                env.logDebug { "WebSocket closed - Code: $code, Reason: $reason" }
                connectionLost()
            }

            override fun onFailure(cause: Throwable?, message: String?) = publish {
                env.logDebug { "WebSocket failure: Cause: $cause Message: $message" }
                connectionLost()
            }
        }

        socket = try {
            connectSocket(url, listener)
        } catch (e: IllegalArgumentException) {
            env.logWarn("Invalid chat WebSocket URL: ${e.message}")
            null
        }
    }

    private fun connectionLost() {
        if (!isStarted) return
        ++generation
        socket = null
        sentNameOnSocket = null
        _connected.value = false
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delayMillis(RECONNECT_DELAY_MS)
            reconnectJob = null
            reconnect()
        }
    }

    fun sendInput(env: ChatEnvironment, input: String): Boolean {
        currentEnv = env
        val text = input.trim()
        if (!_connected.value || text.isEmpty()) return false
        if (text.startsWith("/")) {
            val parsed = parseSlashCommand(text)
            val command = parsed?.command.orEmpty()
            val args = parsed?.argsText.orEmpty()
            if (parsed == null || command !in VALID_COMMANDS) {
                store.post(listOf(localSystemMessage(env.unknownCommandMessage(command))))
                return true
            }
            if (command == "name") {
                if (args.isEmpty()) {
                    store.post(listOf(localSystemMessage(env.usageNameMessage())))
                } else {
                    env.setChatName(args)
                    val ws = socket
                    val payload = buildNamePayload(args)
                    if (ws != null && ws.send(payload.json)) {
                        sentNameOnSocket = args
                        env.setExplicitNameChangePending(false)
                    }
                }
                return true
            }
            if (command == "say") {
                if (args.isEmpty()) {
                    store.post(listOf(localSystemMessage(env.usageSayMessage())))
                    return true
                }
                return sendUserPayload(env, JSONObject().put("type", "message").put("text", args).toString())
            }
        }
        val payload = buildOutgoingPayload(text)
        return payload != null && sendUserPayload(env, payload.json)
    }

    fun sendLike(env: ChatEnvironment): Boolean = buildOutgoingPayload("/like")?.let {
        sendUserPayload(env, it.json)
    } ?: false

    private fun sendUserPayload(env: ChatEnvironment, json: String): Boolean {
        if (!_connected.value) return false
        val ws = socket ?: return false
        val name = env.getChatName()
        if (name.isNotBlank()) {
            val explicitPending = env.getExplicitNameChangePending()
            if (explicitPending || sentNameOnSocket != name) {
                val payload = if (explicitPending) {
                    buildNamePayload(name)
                } else {
                    buildRefreshNamePayload(name)
                }
                if (ws.send(payload.json)) {
                    sentNameOnSocket = name
                    if (explicitPending) {
                        env.setExplicitNameChangePending(false)
                    }
                }
            }
        }
        env.logDebug { "Sending in chat: $json" }
        return ws.send(json)
    }
}

private class AndroidChatEnvironment(context: Context) : ChatEnvironment {
    private val appContext = context.applicationContext

    override fun getChatName(): String = AppSettings.getChatName(appContext)
    override fun setChatName(name: String) = AppSettings.setChatName(appContext, name)
    override fun getChatUrl(): String = AppSettings.getEffectiveChatUrl(appContext)
    override fun getExplicitNameChangePending(): Boolean =
        AppSettings.getExplicitNameChangePending(appContext)
    override fun setExplicitNameChangePending(pending: Boolean) =
        AppSettings.setExplicitNameChangePending(appContext, pending)
    override fun getTtsEnabled(): Boolean = AppSettings.getTtsEnabled(appContext)
    override fun setTtsEnabled(enabled: Boolean) = AppSettings.setTtsEnabled(appContext, enabled)
    override fun unknownCommandMessage(command: String): String =
        appContext.getString(R.string.chat_unknown_command, command)
    override fun usageNameMessage(): String = appContext.getString(R.string.chat_usage_name)
    override fun usageSayMessage(): String = appContext.getString(R.string.chat_usage_say)
    override fun createTtsSpeaker(): ChatTtsSpeaker {
        val helper = ChatTtsHelper(appContext)
        return object : ChatTtsSpeaker {
            override fun speakMessage(message: ChatMessage) = helper.speakMessage(message)
            override fun stop() = helper.stop()
            override fun shutdown() = helper.shutdown()
        }
    }
    override fun logDebug(message: () -> String) {
        if (BuildConfig.DEBUG) {
            Log.d(TAG, message())
        }
    }
    override fun logWarn(message: String) {
        Log.w(TAG, message)
    }

    private companion object {
        private const val TAG = "ChatRepository"
    }
}

object ChatRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val controller = ChatController(
        scope = scope,
        connectSocket = { url, listener ->
            val okHttpListener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) = listener.onOpen()
                override fun onMessage(webSocket: WebSocket, text: String) = listener.onMessage(text)
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) =
                    listener.onClosing(code, reason)
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) =
                    listener.onClosed(code, reason)
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                    listener.onFailure(t.cause, t.message)
            }
            val ws = ChatSocketClient.connect(url, okHttpListener)
            object : ChatSocket {
                override fun send(text: String): Boolean = ws.send(text)
                override fun close(code: Int, reason: String?): Boolean = ws.close(code, reason)
            }
        }
    )

    val store: ChatMessageStore
        get() = controller.store

    val connected: StateFlow<Boolean>
        get() = controller.connected

    val receivedCount: StateFlow<Long>
        get() = controller.receivedCount

    val resetCount: StateFlow<Long>
        get() = controller.resetCount

    val isTtsEnabled: StateFlow<Boolean>
        get() = controller.isTtsEnabled

    var isPlaybackActive: Boolean
        get() = controller.isPlaybackActive
        set(value) {
            controller.isPlaybackActive = value
        }

    fun acquire(context: Context, client: Any) =
        controller.acquire(AndroidChatEnvironment(context), client)

    fun release(client: Any) = controller.release(client)

    fun setTtsEnabled(context: Context, enabled: Boolean) =
        controller.setTtsEnabled(AndroidChatEnvironment(context), enabled)

    fun toggleTts(context: Context) =
        controller.toggleTts(AndroidChatEnvironment(context))

    fun stopTtsSpeech() = controller.stopTtsSpeech()

    fun onChatNameCleared() = controller.onChatNameCleared()

    fun onChatUrlChanged() = controller.onChatUrlChanged()

    fun reconnect() = controller.reconnect()

    fun sendInput(context: Context, input: String): Boolean =
        controller.sendInput(AndroidChatEnvironment(context), input)

    fun sendLike(context: Context): Boolean =
        controller.sendLike(AndroidChatEnvironment(context))
}
