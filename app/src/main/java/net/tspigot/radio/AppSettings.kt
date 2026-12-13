package net.tspigot.radio

import android.content.Context
import androidx.core.content.edit
import net.tspigot.radio.data.cover.CoverProviderPreference
import net.tspigot.radio.data.cover.SongCoverRepository
import net.tspigot.radio.data.cover.parseCoverProviderPreferences
import net.tspigot.radio.data.cover.reconcileCoverProviderPreferences
import net.tspigot.radio.data.cover.serializeCoverProviderPreferences
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object AppSettings {
    internal const val PREFS = "settings"
    const val DEFAULT_RADIO_URL = "https://radio.tspigot.net/radio/radio.mp3"
    const val DEFAULT_CHAT_URL = "wss://radio.tspigot.net/chat"

    private const val KEY_CHAT_NAME = "chat_name"
    private const val KEY_BOOKMARK_ON_LIKE = "bookmark_on_like"
    private const val KEY_TTS_ENABLED = "tts_enabled"
    private const val KEY_LARGE_BUFFER = "large_buffer"
    private const val KEY_EXPLICIT_NAME_CHANGE_PENDING = "explicit_name_change_pending"
    private const val KEY_NOTIFICATION_PERMISSION_ASKED = "notification_permission_asked"
    internal const val KEY_COVER_PROVIDER_PREFS = "cover_provider_prefs"
    internal const val KEY_CUSTOM_URLS_ENABLED = "custom_urls_enabled"
    internal const val KEY_CUSTOM_RADIO_URL = "custom_radio_url"
    internal const val KEY_CUSTOM_CHAT_URL = "custom_chat_url"

    fun getChatName(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CHAT_NAME, "") ?: ""

    fun setChatName(context: Context, name: String) {
        val trimmed = name.trim()
        val oldName = getChatName(context)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY_CHAT_NAME, trimmed)
            if (oldName != trimmed && trimmed.isNotEmpty()) {
                putBoolean(KEY_EXPLICIT_NAME_CHANGE_PENDING, true)
            }
        }
    }

    fun getExplicitNameChangePending(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_EXPLICIT_NAME_CHANGE_PENDING, false)
    }

    fun setExplicitNameChangePending(context: Context, pending: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_EXPLICIT_NAME_CHANGE_PENDING, pending) }
    }

    fun getBookmarkOnLike(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_BOOKMARK_ON_LIKE, true)
    }

    fun setBookmarkOnLike(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_BOOKMARK_ON_LIKE, enabled) }
    }

    fun getTtsEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_TTS_ENABLED, false)
    }

    fun setTtsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_TTS_ENABLED, enabled) }
    }

    fun getLargeBuffer(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_LARGE_BUFFER, false)
    }

    fun setLargeBuffer(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_LARGE_BUFFER, enabled) }
    }

    fun getNotificationPermissionAsked(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, false)
    }

    fun setNotificationPermissionAsked(context: Context, asked: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, asked) }
    }

    fun getCoverProviderPreferences(
        context: Context,
        availableIds: List<String> = SongCoverRepository.defaultProviders.map { it.id },
    ): List<CoverProviderPreference> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_COVER_PROVIDER_PREFS, null)
        return reconcileCoverProviderPreferences(
            saved = parseCoverProviderPreferences(raw),
            availableIds = availableIds,
        )
    }

    fun setCoverProviderPreferences(
        context: Context,
        preferences: List<CoverProviderPreference>,
    ) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY_COVER_PROVIDER_PREFS, serializeCoverProviderPreferences(preferences))
        }
    }

    fun getCustomUrlsEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CUSTOM_URLS_ENABLED, false)

    fun setCustomUrlsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_CUSTOM_URLS_ENABLED, enabled) }
    }

    fun getCustomRadioUrl(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_RADIO_URL, "") ?: ""

    fun setCustomRadioUrl(context: Context, url: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putString(KEY_CUSTOM_RADIO_URL, url.trim()) }
    }

    fun getCustomChatUrl(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_CHAT_URL, "") ?: ""

    fun setCustomChatUrl(context: Context, url: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putString(KEY_CUSTOM_CHAT_URL, url.trim()) }
    }

    fun isUsingCustomRadioUrl(context: Context): Boolean =
        resolveIsUsingCustomRadioUrl(
            customUrlsEnabled = getCustomUrlsEnabled(context),
            customRadioUrl = getCustomRadioUrl(context),
        )

    fun getEffectiveRadioUrl(context: Context): String =
        resolveEffectiveRadioUrl(
            customUrlsEnabled = getCustomUrlsEnabled(context),
            customRadioUrl = getCustomRadioUrl(context),
        )

    fun getEffectiveChatUrl(context: Context): String =
        resolveEffectiveChatUrl(
            customUrlsEnabled = getCustomUrlsEnabled(context),
            customChatUrl = getCustomChatUrl(context),
        )

    fun isValidRadioUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return true
        val hasHttpScheme = trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        return hasHttpScheme && trimmed.toHttpUrlOrNull() != null
    }

    fun isValidChatUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return true
        val httpEquivalent = when {
            trimmed.startsWith("wss://", ignoreCase = true) -> "https://" + trimmed.substring(6)
            trimmed.startsWith("ws://", ignoreCase = true) -> "http://" + trimmed.substring(5)
            else -> return false
        }
        return httpEquivalent.toHttpUrlOrNull() != null
    }
}

internal fun resolveIsUsingCustomRadioUrl(
    customUrlsEnabled: Boolean,
    customRadioUrl: String,
): Boolean {
    val trimmed = customRadioUrl.trim()
    return customUrlsEnabled && trimmed.isNotEmpty() && AppSettings.isValidRadioUrl(trimmed)
}

internal fun resolveEffectiveRadioUrl(
    customUrlsEnabled: Boolean,
    customRadioUrl: String,
): String {
    val trimmed = customRadioUrl.trim()
    return if (resolveIsUsingCustomRadioUrl(customUrlsEnabled, trimmed)) {
        trimmed
    } else {
        AppSettings.DEFAULT_RADIO_URL
    }
}

internal fun resolveEffectiveChatUrl(
    customUrlsEnabled: Boolean,
    customChatUrl: String,
): String {
    val trimmed = customChatUrl.trim()
    return if (customUrlsEnabled && trimmed.isNotEmpty() && AppSettings.isValidChatUrl(trimmed)) {
        trimmed
    } else {
        AppSettings.DEFAULT_CHAT_URL
    }
}
