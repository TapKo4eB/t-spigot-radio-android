package net.tspigot.radio

import android.content.Context
import androidx.core.content.edit
import net.tspigot.radio.data.cover.CoverProviderPreference
import net.tspigot.radio.data.cover.SongCoverRepository
import net.tspigot.radio.data.cover.parseCoverProviderPreferences
import net.tspigot.radio.data.cover.reconcileCoverProviderPreferences
import net.tspigot.radio.data.cover.serializeCoverProviderPreferences

object AppSettings {
    internal const val PREFS = "settings"
    private const val KEY_CHAT_NAME = "chat_name"
    private const val KEY_BOOKMARK_ON_LIKE = "bookmark_on_like"
    private const val KEY_TTS_ENABLED = "tts_enabled"
    private const val KEY_LARGE_BUFFER = "large_buffer"
    private const val KEY_EXPLICIT_NAME_CHANGE_PENDING = "explicit_name_change_pending"
    private const val KEY_NOTIFICATION_PERMISSION_ASKED = "notification_permission_asked"
    internal const val KEY_COVER_PROVIDER_PREFS = "cover_provider_prefs"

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
}
