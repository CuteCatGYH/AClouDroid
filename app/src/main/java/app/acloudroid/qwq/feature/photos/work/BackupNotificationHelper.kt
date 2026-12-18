package app.acloudroid.qwq.feature.photos.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import app.acloudroid.qwq.R

/**
 * Builds the ongoing "photo backup in progress" notification.
 *
 * Designed to provide background progress feedback during auto-backup without sound or vibration.
 */
object BackupNotificationHelper {

    const val CHANNEL_ID = "icloud_photo_backup"
    const val NOTIFICATION_ID = 4202
    /**
     * Distinct ID reserved strictly for WorkManager's `setForeground` binding so the system's
     * foreground service lifecycle never overwrites or clears [NOTIFICATION_ID] progress/completion.
     */
    const val FOREGROUND_NOTIFICATION_ID = 4204

    @Volatile
    private var channelReady = false

    fun ensureChannel(context: Context) {
        if (channelReady) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "相册备份进度",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "后台相册自动备份到 iCloud 时的进度提示"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
        channelReady = true
    }

    /**
     * Minimal ongoing notification used only for WorkManager's foreground promotion.
     */
    fun buildWorkerForeground(context: Context): Notification {
        ensureChannel(context)
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("正在后台备份照片到 iCloud")
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    /**
     * Builds the ongoing progress notification.
     */
    fun buildOngoing(
        context: Context,
        currentFilename: String,
        completedCount: Int,
        totalCount: Int,
        phaseDetail: String? = null,
        percent: Int? = null,
        isIndeterminate: Boolean = false
    ): Notification {
        ensureChannel(context)

        val title = if (totalCount > 0) {
            "正在备份照片到 iCloud ($completedCount/$totalCount)"
        } else {
            "正在备份照片到 iCloud"
        }
        val text = when {
            !phaseDetail.isNullOrBlank() && currentFilename.isNotBlank() -> "$currentFilename · $phaseDetail"
            !phaseDetail.isNullOrBlank() -> phaseDetail
            totalCount > 0 -> "正在上传 $currentFilename ($completedCount/$totalCount)"
            else -> "正在上传 $currentFilename"
        }

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply {
                when {
                    percent != null && !isIndeterminate -> setProgress(100, percent.coerceIn(0, 100), false)
                    phaseDetail != null || isIndeterminate -> setProgress(0, 0, true)
                    totalCount > 0 -> setProgress(totalCount, completedCount, false)
                    else -> setProgress(0, 0, true)
                }
            }
            .build()
    }

    /**
     * Terminal notification showing backup completion.
     */
    fun buildFinished(context: Context, totalUploaded: Int): Notification {
        ensureChannel(context)
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("相册备份完成")
            .setContentText("已成功上传 $totalUploaded 项照片和视频")
            .setOngoing(false)
            .setAutoCancel(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    fun showOngoing(
        context: Context,
        currentFilename: String,
        completedCount: Int,
        totalCount: Int,
        phaseDetail: String? = null,
        percent: Int? = null,
        isIndeterminate: Boolean = false
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        try {
            manager.notify(
                NOTIFICATION_ID,
                buildOngoing(context, currentFilename, completedCount, totalCount, phaseDetail, percent, isIndeterminate)
            )
        } catch (e: Exception) {
            android.util.Log.w("BackupNotificationHelper", "Failed to post ongoing backup notification: ${e.message}")
        }
    }

    fun showFinished(context: Context, totalUploaded: Int) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        try {
            manager.notify(NOTIFICATION_ID, buildFinished(context, totalUploaded))
        } catch (e: Exception) {
            android.util.Log.w("BackupNotificationHelper", "Failed to post finished backup notification: ${e.message}")
        }
    }

    fun showQuotaPaused(context: Context, totalUploaded: Int) {
        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val text = if (totalUploaded > 0) {
            "已上传 $totalUploaded 项；iCloud 储存空间已满，其余备份已暂停"
        } else {
            "iCloud 储存空间已满，请清理或扩容后重试"
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("相册备份已暂停")
            .setContentText(text)
            .setOngoing(false)
            .setAutoCancel(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            android.util.Log.w("BackupNotificationHelper", "Failed to post quota paused notification: ${e.message}")
        }
    }

    fun cancel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(NOTIFICATION_ID)
    }
}
