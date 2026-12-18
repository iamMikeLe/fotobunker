package app.fotobunker.upload

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import app.fotobunker.MainActivity
import app.fotobunker.R

/** The notification that keeps the upload running while the app is closed, with progress. */
class UploadNotifications(
    private val context: Context,
) {
    init {
        val channel =
            NotificationChannel(CHANNEL_ID, context.getString(R.string.upload_notification_channel), NotificationManager.IMPORTANCE_LOW)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** [done] of [total] items are finished; [current] is the fraction (0 to 1) of the one being handled. */
    fun foregroundInfo(
        done: Int,
        total: Int,
        current: Float,
    ): ForegroundInfo {
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification: Notification =
            NotificationCompat
                .Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_upload)
                .setContentTitle(context.getString(R.string.upload_notification_title))
                .setContentText(context.getString(R.string.upload_notification_text, minOf(done + 1, total), total))
                .setProgress(PROGRESS_MAX, (current * PROGRESS_MAX).toInt(), total == 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
        // Uploading is a data transfer the person started, so it runs as a dataSync foreground service.
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private companion object {
        const val CHANNEL_ID = "uploads"
        const val NOTIFICATION_ID = 1
        const val PROGRESS_MAX = 100
    }
}
