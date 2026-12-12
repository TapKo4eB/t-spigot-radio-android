package net.tspigot.radio.data.cover

import android.util.Log

internal interface CoverLogger {
    fun d(message: String)
    fun w(message: String, throwable: Throwable? = null)
}

/**
 * Dedicated logger for all cover art API lookups, caching, and downloads.
 *
 * Filter Logcat by `tag:SongCoverApi` (or `adb logcat -s SongCoverApi`) to view
 * only cover API logs.
 */
object SongCoverLog {
    const val TAG = "SongCoverApi"

    @Volatile
    internal var logger: CoverLogger = AndroidCoverLogger

    internal fun d(message: String) {
        logger.d(message)
    }

    internal fun w(message: String, throwable: Throwable? = null) {
        logger.w(message, throwable)
    }
}

private object AndroidCoverLogger : CoverLogger {
    override fun d(message: String) {
        try {
            Log.d(SongCoverLog.TAG, message)
        } catch (_: RuntimeException) {
            // Safe no-op in JVM unit tests where android.util.Log is not mocked.
        }
    }

    override fun w(message: String, throwable: Throwable?) {
        try {
            if (throwable != null) {
                Log.w(SongCoverLog.TAG, message, throwable)
            } else {
                Log.w(SongCoverLog.TAG, message)
            }
        } catch (_: RuntimeException) {
            // Safe no-op in JVM unit tests where android.util.Log is not mocked.
        }
    }
}
