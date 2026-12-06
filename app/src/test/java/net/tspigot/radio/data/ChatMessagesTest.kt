package net.tspigot.radio.data

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMessagesTest {
    private fun message(id: String) = ChatMessage(id, ChatMessageKind.Normal, id, 1L)

    @Test
    fun historyAndLiveMessagesHaveUniqueKeys() = runBlocking {
        val store = ChatMessageStore()
        store.post(listOf(message("a"), message("b")))
        store.post(listOf(message("b"), message("c")))
        store.applyNextBatch()
        assertEquals(listOf("a", "b", "c"), store.messages.map { it.id })
    }

    @Test
    fun reconnectResetDiscardsOldQueuedMessages() = runBlocking {
        val store = ChatMessageStore()
        store.post(listOf(message("existing")))
        store.applyNextBatch()
        store.post(listOf(message("queued-before-reset")))
        store.reset()
        store.post(listOf(message("new-history")))
        val result = store.applyNextBatch()
        assertTrue(result.cleared)
        assertEquals(1, result.addedCount)
        assertEquals(listOf("new-history"), store.messages.map { it.id })
    }

    @Test
    fun newMessagesStillPublishWhenTheListIsFull() = runBlocking {
        val store = ChatMessageStore()
        store.post((0..999).map { message(it.toString()) })
        store.applyNextBatch()
        store.post(listOf(message("1000")))
        val result = store.applyNextBatch()
        assertEquals(1000, store.messages.size)
        assertEquals("1", store.messages.first().id)
        assertEquals("1000", store.messages.last().id)
        assertEquals(1, result.addedCount)
    }

    @Test
    fun blankServerIdsGetUniqueFallbacks() {
        val json = JSONObject().put("type", "message").put("id", "")
        assertNotEquals(parseChatMessage(json)!!.id, parseChatMessage(json)!!.id)
    }

    @Test
    fun slashCommandsPreserveMultiWordArguments() {
        assertEquals(ParsedCommand("name", "two words"), parseSlashCommand("/NAME   two words"))
        assertNull(parseSlashCommand("/   "))
    }

    @Test
    fun outgoingLikeAndPlainMessageKeepTheirProtocol() {
        val like = JSONObject(buildOutgoingPayload("/like")!!.json)
        assertEquals("command", like.getString("type"))
        assertEquals("like", like.getString("command"))
        assertEquals(0, like.getJSONArray("args").length())
        val plain = JSONObject(buildOutgoingPayload("  hello  ")!!.json)
        assertEquals("message", plain.getString("type"))
        assertEquals("hello", plain.getString("text"))
        assertNull(buildOutgoingPayload("  "))
    }

    @Test
    fun refreshNameAndNamePayloadsMatchProtocolSpec() {
        val refresh = JSONObject(buildRefreshNamePayload("UserA").json)
        assertEquals("command", refresh.getString("type"))
        assertEquals("refreshname", refresh.getString("command"))
        assertEquals("UserA", refresh.getJSONArray("args").getString(0))

        val nameCmd = JSONObject(buildNamePayload("UserB").json)
        assertEquals("command", nameCmd.getString("type"))
        assertEquals("name", nameCmd.getString("command"))
        assertEquals("UserB", nameCmd.getJSONArray("args").getString(0))
    }

    @Test
    fun jsonNullFieldsFallBackSafelyInChatMessages() {
        val msgJson = JSONObject()
            .put("type", "message")
            .put("id", JSONObject.NULL)
            .put("username", JSONObject.NULL)
            .put("text", JSONObject.NULL)
            .put("timestamp", JSONObject.NULL)

        val first = parseChatMessage(msgJson)!!
        val second = parseChatMessage(msgJson)!!
        assertNotEquals(first.id, second.id)
        assertEquals("anon: ", first.text)
        assertEquals(0L, first.timestamp)

        val likeJson = JSONObject()
            .put("type", "like")
            .put("id", "like-1")
            .put("username", JSONObject.NULL)
            .put(
                "track",
                JSONObject()
                    .put("title", JSONObject.NULL)
                    .put("artist", JSONObject.NULL)
            )
        val likeMsg = parseChatMessage(likeJson)!!
        assertEquals("anon liked Unknown song by Unknown author", likeMsg.text)
    }
}
