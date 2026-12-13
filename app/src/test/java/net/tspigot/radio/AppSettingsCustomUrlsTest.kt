package net.tspigot.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsCustomUrlsTest {

    @Test
    fun isValidRadioUrl_acceptsBlankAndHttpOrHttpsOnly() {
        assertTrue(AppSettings.isValidRadioUrl(""))
        assertTrue(AppSettings.isValidRadioUrl("   "))
        assertTrue(AppSettings.isValidRadioUrl("https://example.com/stream.mp3"))
        assertTrue(AppSettings.isValidRadioUrl("http://192.168.1.5:8000/live"))
        assertTrue(AppSettings.isValidRadioUrl("HTTPS://RADIO.EXAMPLE.ORG/stream"))

        assertFalse(AppSettings.isValidRadioUrl("wss://example.com/stream"))
        assertFalse(AppSettings.isValidRadioUrl("ftp://example.com/stream.mp3"))
        assertFalse(AppSettings.isValidRadioUrl("example.com/stream.mp3"))
        assertFalse(AppSettings.isValidRadioUrl("http://"))
        assertFalse(AppSettings.isValidRadioUrl("https://bad host/stream"))
    }

    @Test
    fun isValidChatUrl_acceptsBlankAndWsOrWssOnly() {
        assertTrue(AppSettings.isValidChatUrl(""))
        assertTrue(AppSettings.isValidChatUrl("   "))
        assertTrue(AppSettings.isValidChatUrl("wss://radio.tspigot.net/chat"))
        assertTrue(AppSettings.isValidChatUrl("ws://192.168.1.10:8080/chat"))
        assertTrue(AppSettings.isValidChatUrl("WSS://CHAT.EXAMPLE.ORG/ws"))

        assertFalse(AppSettings.isValidChatUrl("https://radio.tspigot.net/chat"))
        assertFalse(AppSettings.isValidChatUrl("http://radio.tspigot.net/chat"))
        assertFalse(AppSettings.isValidChatUrl("radio.tspigot.net/chat"))
        assertFalse(AppSettings.isValidChatUrl("wss://"))
        assertFalse(AppSettings.isValidChatUrl("ws://bad host/chat"))
    }

    @Test
    fun resolveEffectiveUrls_respectsToggleBlankAndValidation() {
        assertFalse(resolveIsUsingCustomRadioUrl(false, "https://example.com/radio.mp3"))
        assertEquals(
            AppSettings.DEFAULT_RADIO_URL,
            resolveEffectiveRadioUrl(false, "https://example.com/radio.mp3")
        )
        assertEquals(
            AppSettings.DEFAULT_CHAT_URL,
            resolveEffectiveChatUrl(false, "wss://example.com/chat")
        )

        assertFalse(resolveIsUsingCustomRadioUrl(true, "   "))
        assertEquals(AppSettings.DEFAULT_RADIO_URL, resolveEffectiveRadioUrl(true, "   "))
        assertEquals(AppSettings.DEFAULT_CHAT_URL, resolveEffectiveChatUrl(true, ""))

        assertTrue(resolveIsUsingCustomRadioUrl(true, "  http://example.com/stream  "))
        assertEquals(
            "http://example.com/stream",
            resolveEffectiveRadioUrl(true, "  http://example.com/stream  ")
        )
        assertEquals(
            "ws://example.com/ws",
            resolveEffectiveChatUrl(true, "  ws://example.com/ws  ")
        )

        // Invalid saved values safely fall back to defaults.
        assertFalse(resolveIsUsingCustomRadioUrl(true, "not-a-url"))
        assertEquals(AppSettings.DEFAULT_RADIO_URL, resolveEffectiveRadioUrl(true, "not-a-url"))
        assertEquals(AppSettings.DEFAULT_CHAT_URL, resolveEffectiveChatUrl(true, "https://not-ws"))
    }
}
