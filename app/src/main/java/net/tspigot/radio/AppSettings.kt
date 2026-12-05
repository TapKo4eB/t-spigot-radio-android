package net.tspigot.radio

import android.content.Context
import androidx.core.content.edit

object AppSettings {
    private const val PREFS = "settings"
    private const val KEY_CHAT_NAME = "chat_name"
    private const val KEY_BOOKMARK_ON_LIKE = "bookmark_on_like"
    private const val KEY_TTS_ENABLED = "tts_enabled"
    private const val KEY_LARGE_BUFFER = "large_buffer"

    fun getChatName(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CHAT_NAME, "") ?: ""

    fun setChatName(context: Context, name: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putString(KEY_CHAT_NAME, name.trim()) }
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
}
