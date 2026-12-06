package net.tspigot.radio.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

object BookmarkStore {
    private const val PREFS_NAME = "bookmarks"
    private const val KEY_BOOKMARKS = "bookmarked_songs"

    private val lock = Any()
    private val ioDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val ioScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private var cachedBookmarks: List<NowPlaying>? = null

    fun getCachedOrEmpty(): List<NowPlaying> = synchronized(lock) {
        cachedBookmarks.orEmpty()
    }

    suspend fun loadBookmarks(context: Context): List<NowPlaying> {
        synchronized(lock) {
            cachedBookmarks?.let { return it }
        }
        val appContext = context.applicationContext
        val loaded = withContext(ioDispatcher) {
            readFromPrefs(appContext)
        }
        synchronized(lock) {
            return cachedBookmarks ?: loaded.also { cachedBookmarks = it }
        }
    }

    fun addBookmark(context: Context, track: NowPlaying): Boolean {
        val current = getBookmarks(context).toMutableList()

        val alreadyBookmarked = current.any { it.bookmarkKey() == track.bookmarkKey() }
        if (alreadyBookmarked) return false

        current.add(0, track)
        saveBookmarks(context, current)
        return true
    }

    fun getBookmarks(context: Context): List<NowPlaying> {
        synchronized(lock) {
            cachedBookmarks?.let { return it }
        }
        val loaded = readFromPrefs(context.applicationContext)
        synchronized(lock) {
            return cachedBookmarks ?: loaded.also { cachedBookmarks = it }
        }
    }

    fun saveBookmarks(context: Context, tracks: List<NowPlaying>) {
        val snapshot = tracks.toList()
        synchronized(lock) {
            cachedBookmarks = snapshot
        }
        val appContext = context.applicationContext
        ioScope.launch {
            writeToPrefs(appContext, snapshot)
        }
    }

    private fun readFromPrefs(context: Context): List<NowPlaying> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_BOOKMARKS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            List(array.length()) { NowPlaying.fromJson(array.getJSONObject(it)) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeToPrefs(context: Context, tracks: List<NowPlaying>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val array = JSONArray()
        tracks.forEach { array.put(it.toJson()) }
        prefs.edit().putString(KEY_BOOKMARKS, array.toString()).apply()
    }
}
