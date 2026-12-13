package net.tspigot.radio.update

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import net.tspigot.radio.AppConfig
import net.tspigot.radio.data.NetworkClient
import okhttp3.OkHttpClient
import okhttp3.Request

internal object UpdateDownloader {
    private const val UPDATES_DIR = "updates"
    private const val BUFFER_SIZE = 16 * 1024

    private val downloadClient: OkHttpClient by lazy {
        NetworkClient.okHttpClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun updatesDir(context: Context): File = File(context.cacheDir, UPDATES_DIR)

    fun apkFileForRelease(context: Context, release: ReleaseInfo): File {
        val safeVersion = release.version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(updatesDir(context), "tspigotradio-$safeVersion.apk")
    }

    fun cleanupStaleApks(context: Context, keepFileName: String? = null) {
        val dir = updatesDir(context)
        if (!dir.exists()) return
        dir.listFiles()?.forEach { file ->
            if (file.name != keepFileName) {
                file.delete()
            }
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        onProgress: (bytesRead: Long, totalBytes: Long, percent: Int?) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!isAllowedDownloadUrl(release.apkUrl)) {
            return@withContext Result.failure(IllegalArgumentException("Disallowed download URL"))
        }

        val dir = updatesDir(context)
        if (!dir.exists() && !dir.mkdirs()) {
            return@withContext Result.failure(IllegalStateException("Failed to create updates cache directory"))
        }

        val targetFile = apkFileForRelease(context, release)
        cleanupStaleApks(context, keepFileName = targetFile.name)
        val tempFile = File(dir, "${targetFile.name}.part")
        if (tempFile.exists()) {
            tempFile.delete()
        }

        try {
            val request = Request.Builder()
                .url(release.apkUrl)
                .header("User-Agent", AppConfig.userAgent)
                .build()

            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Download failed with HTTP ${response.code}")
                    )
                }

                val body = response.body
                val headerLength = body.contentLength()
                val totalBytes = headerLength.takeIf { it > 0L } ?: release.apkSizeBytes ?: -1L

                var bytesRead = 0L
                val buffer = ByteArray(BUFFER_SIZE)

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count == -1) break
                            output.write(buffer, 0, count)
                            bytesRead += count
                            val percent = if (totalBytes > 0L) {
                                ((bytesRead * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            } else {
                                null
                            }
                            onProgress(bytesRead, totalBytes, percent)
                        }
                        output.flush()
                    }
                }

                if (bytesRead <= 0L || (headerLength > 0L && bytesRead != headerLength)) {
                    tempFile.delete()
                    return@withContext Result.failure(IllegalStateException("Incomplete APK download"))
                }
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.delete()
                return@withContext Result.failure(IllegalStateException("Failed to finalize APK file"))
            }

            Result.success(targetFile)
        } catch (e: CancellationException) {
            tempFile.delete()
            throw e
        } catch (e: Exception) {
            tempFile.delete()
            Result.failure(e)
        }
    }
}
