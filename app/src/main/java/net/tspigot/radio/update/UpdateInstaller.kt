package net.tspigot.radio.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

internal object UpdateInstaller {
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    fun createInstallIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun launchInstaller(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists() || apkFile.length() <= 0L) return false
        return try {
            context.startActivity(createInstallIntent(context, apkFile))
            true
        } catch (_: Exception) {
            false
        }
    }
}
