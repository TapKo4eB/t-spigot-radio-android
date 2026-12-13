package net.tspigot.radio.update

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.io.File
import net.tspigot.radio.R

internal object UpdateNotifier {
    private const val CHANNEL_PROGRESS_ID = "app_updates_progress"
    private const val CHANNEL_READY_ID = "app_updates_ready"
    private const val NOTIFICATION_ID_PROGRESS = 1001
    private const val NOTIFICATION_ID_READY = 1002
    private const val REQUEST_CODE_INSTALL = 2001

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val progressChannel = NotificationChannel(
            CHANNEL_PROGRESS_ID,
            context.getString(R.string.update_channel_progress_name),
            NotificationManager.IMPORTANCE_LOW
        )
        val readyChannel = NotificationChannel(
            CHANNEL_READY_ID,
            context.getString(R.string.update_channel_ready_name),
            NotificationManager.IMPORTANCE_DEFAULT
        )
        manager.createNotificationChannel(progressChannel)
        manager.createNotificationChannel(readyChannel)
    }

    @SuppressLint("MissingPermission")
    fun showDownloadProgress(context: Context, version: String, percent: Int?) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val contentText = if (percent != null) {
            context.getString(R.string.update_notification_downloading_percent, percent)
        } else {
            context.getString(R.string.update_notification_downloading_indeterminate)
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_PROGRESS_ID)
            .setSmallIcon(R.drawable.arrow_circle_down)
            .setContentTitle(context.getString(R.string.update_notification_downloading_title, version))
            .setContentText(contentText)
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()

        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_PROGRESS, notification)
    }

    @SuppressLint("MissingPermission")
    fun showUpdateReady(context: Context, release: ReleaseInfo, apkFile: File) {
        val manager = NotificationManagerCompat.from(context)
        manager.cancel(NOTIFICATION_ID_PROGRESS)

        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val installIntent = UpdateInstaller.createInstallIntent(context, apkFile)
        val pendingIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_INSTALL,
            installIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_READY_ID)
            .setSmallIcon(R.drawable.arrow_circle_down)
            .setContentTitle(context.getString(R.string.update_notification_ready_title))
            .setContentText(context.getString(R.string.update_notification_ready_text, release.version))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setOngoing(false)
            .build()

        manager.notify(NOTIFICATION_ID_READY, notification)
    }

    fun cancelProgress(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_PROGRESS)
    }
}
