package app.acloudroid.qwq.feature.photos.ai.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import app.acloudroid.qwq.R

object AiNotificationHelper {

    const val CHANNEL_ID = "icloud_photo_ai_index"
    const val NOTIFICATION_ID = 4205

    @Volatile
    private var channelReady = false

    fun ensureChannel(context: Context) {
        if (channelReady) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notif_channel_ai_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notif_channel_ai_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
        channelReady = true
    }

    fun buildOngoing(context: Context, progress: AiIndexingProgress): Notification {
        ensureChannel(context)
        val text = when (progress.stage) {
            AiIndexingStage.SYNCING_SCREENSHOTS,
            AiIndexingStage.SEEDING_CLOUD_PEOPLE -> progress.formatRunningText(context)
            AiIndexingStage.ANALYZING_PHOTOS,
            AiIndexingStage.IDLE -> if (progress.cumulativeTotal > 0) {
                context.getString(R.string.notif_ai_progress, progress.cumulativeDone, progress.cumulativeTotal)
            } else {
                context.getString(R.string.notif_ai_running)
            }
        }
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(context.getString(R.string.notif_ai_title))
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply {
                when {
                    progress.stage == AiIndexingStage.SYNCING_SCREENSHOTS -> setProgress(0, 0, true)
                    progress.stage == AiIndexingStage.SEEDING_CLOUD_PEOPLE && progress.stageTotal > 0 ->
                        setProgress(progress.stageTotal, progress.stageDone.coerceIn(0, progress.stageTotal), false)
                    progress.cumulativeTotal > 0 ->
                        setProgress(progress.cumulativeTotal, progress.cumulativeDone.coerceIn(0, progress.cumulativeTotal), false)
                    else -> setProgress(0, 0, true)
                }
            }
            .build()
    }

    fun buildOngoing(context: Context, processed: Int, total: Int): Notification {
        ensureChannel(context)
        val text = if (total > 0) {
            context.getString(R.string.notif_ai_progress, processed, total)
        } else {
            context.getString(R.string.notif_ai_running)
        }
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(context.getString(R.string.notif_ai_title))
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply {
                if (total > 0) {
                    setProgress(total, processed.coerceIn(0, total), false)
                } else {
                    setProgress(0, 0, true)
                }
            }
            .build()
    }

    fun cancel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(NOTIFICATION_ID)
    }
}
