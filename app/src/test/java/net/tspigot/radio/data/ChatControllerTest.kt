package net.tspigot.radio.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatControllerTest {

    private class FakeSocket : ChatSocket {
        val sentPayloads = mutableListOf<String>()
        var closedCode: Int? = null
        var closedReason: String? = null

        override fun send(text: String): Boolean {
            sentPayloads.add(text)
            return true
        }

        override fun close(code: Int, reason: String?): Boolean {
            closedCode = code
            closedReason = reason
            return true
        }
    }

    private class FakeTtsSpeaker : ChatTtsSpeaker {
        val spoken = mutableListOf<ChatMessage>()
        var stopCount = 0
        var shutdownCount = 0

        override fun speakMessage(message: ChatMessage) {
            spoken.add(message)
        }

        override fun stop() {
            stopCount++
        }

        override fun shutdown() {
            shutdownCount++
        }
    }

    private class FakeEnv(
        var storedChatName: String = "",
        var storedChatUrl: String = "wss://radio.tspigot.net/chat",
        var explicitPending: Boolean = false,
        var storedTtsEnabled: Boolean = false
    ) : ChatEnvironment {
        var createdSpeakers = mutableListOf<FakeTtsSpeaker>()

        override fun getChatName(): String = storedChatName
        override fun setChatName(name: String) {
            storedChatName = name
        }
        override fun getChatUrl(): String = storedChatUrl
        override fun getExplicitNameChangePending(): Boolean = explicitPending
        override fun setExplicitNameChangePending(pending: Boolean) {
            explicitPending = pending
        }
        override fun getTtsEnabled(): Boolean = storedTtsEnabled
        override fun setTtsEnabled(enabled: Boolean) {
            storedTtsEnabled = enabled
        }
        override fun unknownCommandMessage(command: String): String = "Unknown command: /$command"
        override fun usageNameMessage(): String = "Usage: /name <username>"
        override fun usageSayMessage(): String = "Usage: /say <message>"
        override fun createTtsSpeaker(): ChatTtsSpeaker =
            FakeTtsSpeaker().also { createdSpeakers.add(it) }
        override fun logDebug(message: () -> String) = Unit
        override fun logWarn(message: String) = Unit
    }

    @Test
    fun acquireAndRelease_areReferenceCounted() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val sockets = mutableListOf<Pair<FakeSocket, ChatSocketListener>>()
            val controller = ChatController(scope, { _, listener ->
                FakeSocket().also { sockets.add(it to listener) }
            })
            val env = FakeEnv()
            val clientA = Any()
            val clientB = Any()

            controller.acquire(env, clientA)
            controller.acquire(env, clientB)
            assertEquals(1, sockets.size)

            sockets[0].second.onOpen()
            assertTrue(controller.connected.value)

            controller.release(clientA)
            assertTrue(controller.connected.value)
            assertEquals(null, sockets[0].first.closedCode)

            controller.release(clientB)
            assertFalse(controller.connected.value)
            assertEquals(1000, sockets[0].first.closedCode)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun reconnect_ignoresStaleSocketCallbacks() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val sockets = mutableListOf<Pair<FakeSocket, ChatSocketListener>>()
            val controller = ChatController(scope, { _, listener ->
                FakeSocket().also { sockets.add(it to listener) }
            })
            val env = FakeEnv()
            val client = Any()

            controller.acquire(env, client)
            val (_, firstListener) = sockets[0]

            controller.reconnect()
            assertEquals(2, sockets.size)
            val (_, secondListener) = sockets[1]

            // Stale socket opening must not mark controller connected.
            firstListener.onOpen()
            assertFalse(controller.connected.value)

            // Active socket opening must mark controller connected.
            secondListener.onOpen()
            assertTrue(controller.connected.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun connectionLost_waitsForBackoffAndReconnects() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val sockets = mutableListOf<Pair<FakeSocket, ChatSocketListener>>()
            val backoffGate = CompletableDeferred<Unit>()
            val controller = ChatController(
                scope = scope,
                connectSocket = { _, listener -> FakeSocket().also { sockets.add(it to listener) } },
                delayMillis = { backoffGate.await() }
            )
            val env = FakeEnv()

            controller.acquire(env, this)
            sockets[0].second.onOpen()
            assertTrue(controller.connected.value)

            sockets[0].second.onClosed(1001, "going away")
            assertFalse(controller.connected.value)
            assertEquals(1, sockets.size)

            backoffGate.complete(Unit)
            assertEquals(2, sockets.size)
            sockets[1].second.onOpen()
            assertTrue(controller.connected.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun sendInput_handlesSlashCommandsAndNameHandshake() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val sockets = mutableListOf<Pair<FakeSocket, ChatSocketListener>>()
            val controller = ChatController(
                scope = scope,
                connectSocket = { _, listener -> FakeSocket().also { sockets.add(it to listener) } },
                mergeDispatcher = Dispatchers.Unconfined
            )
            val env = FakeEnv(storedChatName = "Alice", explicitPending = false)

            controller.acquire(env, this)
            sockets[0].second.onOpen()

            // First plain message triggers refreshname handshake, then message payload.
            assertTrue(controller.sendInput(env, "hello world"))
            assertEquals(2, sockets[0].first.sentPayloads.size)
            assertEquals("refreshname", JSONObject(sockets[0].first.sentPayloads[0]).getString("command"))
            assertEquals("hello world", JSONObject(sockets[0].first.sentPayloads[1]).getString("text"))

            // /name without args emits local usage system message.
            assertTrue(controller.sendInput(env, "/name"))
            assertTrue(controller.store.messages.any { it.text == "Usage: /name <username>" })

            // /name <new> updates name and sends explicit name command.
            assertTrue(controller.sendInput(env, "/name Bob"))
            assertEquals("Bob", env.storedChatName)
            val namePayload = JSONObject(sockets[0].first.sentPayloads[2])
            assertEquals("name", namePayload.getString("command"))
            assertEquals("Bob", namePayload.getJSONArray("args").getString(0))

            // /say with text sends message directly.
            assertTrue(controller.sendInput(env, "/say /literal"))
            val sayPayload = JSONObject(sockets[0].first.sentPayloads[3])
            assertEquals("message", sayPayload.getString("type"))
            assertEquals("/literal", sayPayload.getString("text"))

            // Unknown command emits system message without sending over socket.
            val beforeCount = sockets[0].first.sentPayloads.size
            assertTrue(controller.sendInput(env, "/bogus"))
            assertEquals(beforeCount, sockets[0].first.sentPayloads.size)
            assertTrue(controller.store.messages.any { it.text == "Unknown command: /bogus" })

            // Clearing chat name triggers reconnect if a name was previously sent.
            controller.onChatNameCleared()
            assertEquals(2, sockets.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun tts_speaksOnlyLiveMessagesWhenPlaybackActive() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val sockets = mutableListOf<Pair<FakeSocket, ChatSocketListener>>()
            val controller = ChatController(
                scope = scope,
                connectSocket = { _, listener -> FakeSocket().also { sockets.add(it to listener) } },
                mergeDispatcher = Dispatchers.Unconfined
            )
            val env = FakeEnv(storedTtsEnabled = false)

            controller.acquire(env, this)
            assertEquals(0, env.createdSpeakers.size)

            controller.isPlaybackActive = true
            controller.toggleTts(env)
            assertTrue(controller.isTtsEnabled.value)
            assertEquals(1, env.createdSpeakers.size)
            val speaker = env.createdSpeakers[0]

            val listener = sockets[0].second
            listener.onOpen()
            listener.onMessage("""{"history":[{"type":"message","id":"h1","username":"u","text":"old","timestamp":1}]}""")
            assertEquals(0, speaker.spoken.size)

            listener.onMessage("""{"type":"message","id":"m1","username":"u","text":"live","timestamp":2}""")
            assertEquals(listOf("u: live"), speaker.spoken.map { it.text })

            controller.toggleTts(env)
            assertFalse(controller.isTtsEnabled.value)
            assertEquals(1, speaker.shutdownCount)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun onChatUrlChanged_clearsMessagesAndReconnectsOnlyWhenUrlChanges() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val connectedUrls = mutableListOf<String>()
            val sockets = mutableListOf<Pair<FakeSocket, ChatSocketListener>>()
            val controller = ChatController(
                scope = scope,
                connectSocket = { url, listener ->
                    connectedUrls.add(url)
                    FakeSocket().also { sockets.add(it to listener) }
                },
                mergeDispatcher = Dispatchers.Unconfined
            )
            val env = FakeEnv(storedChatUrl = "wss://radio.tspigot.net/chat")

            controller.acquire(env, this)
            assertEquals(listOf("wss://radio.tspigot.net/chat"), connectedUrls)

            sockets[0].second.onOpen()
            sockets[0].second.onMessage("""{"type":"message","id":"m1","username":"u","text":"hi","timestamp":1}""")
            assertEquals(1, controller.store.messages.size)

            // Same URL does not reconnect or clear messages.
            controller.onChatUrlChanged()
            assertEquals(1, connectedUrls.size)
            assertEquals(1, controller.store.messages.size)

            // Changing URL clears messages and reconnects to the new URL.
            env.storedChatUrl = "ws://example.com:8080/chat"
            controller.onChatUrlChanged()
            assertEquals(
                listOf("wss://radio.tspigot.net/chat", "ws://example.com:8080/chat"),
                connectedUrls
            )
            assertEquals(0, controller.store.messages.size)
            assertFalse(controller.connected.value)

            sockets[1].second.onOpen()
            assertTrue(controller.connected.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun reconnect_handlesInvalidUrlWithoutCrashing() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = ChatController(
                scope = scope,
                connectSocket = { _, _ -> throw IllegalArgumentException("bad url") }
            )
            val env = FakeEnv(storedChatUrl = "not-a-url")

            controller.acquire(env, this)
            assertFalse(controller.connected.value)
        } finally {
            scope.cancel()
        }
    }
}
