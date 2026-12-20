package app.acloudroid.qwq.feature.photos.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.photos.data.MonthBucketing
import app.acloudroid.qwq.feature.photos.data.ScanProgress

/**
 * Builds the ongoing "scanning in the background" notification (P2-016).
 *
 * ## Design
 *
 * The scan can take minutes on a large library, and it continues while the app is backgrounded.
 * Without a notification that is invisible work the system may kill at will. So:
 *
 *  - **Ongoing**, so it cannot be dismissed while the scan is genuinely running.
 *  - **Silent**, low importance, `setOnlyAlertOnce` — it must not ping on every batch.
 *  - **Never a hard 100%**: the denominator comes from a scraped estimate, so the bar is clamped
 *    until the walk actually completes (see [ScanProgress.fraction]).
 *
 * The text shows the same two dimensions as the in-app bar: how many items so far and which month
 * is currently being written. A percentage alone is meaningless when the total is a guess.
 */
object ScanNotificationHelper {

    const val CHANNEL_ID = "icloud_photo_scan"
    const val NOTIFICATION_ID = 4201

    /** Creating a channel is idempotent; this just avoids repeated IPC on every update. */
    @Volatile
    private var channelReady = false

    fun ensureChannel(context: Context) {
        if (channelReady) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notif_channel_scan_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notif_channel_scan_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
        channelReady = true
    }

    /**
     * Builds the ongoing notification for [progress].
     *
     * Deterministic bar only when the login-page scrape produced a total; otherwise the spinner
     * form. Both carry the item count and current month.
     */
    fun buildOngoing(context: Context, progress: ScanProgress): Notification {
        ensureChannel(context)

        val fraction = if (progress.isCachingCovers || progress.isIndexingLocations) null else progress.fraction
        val text = when {
            progress.isCachingCovers -> context.getString(R.string.scan_progress_caching)
            progress.isIndexingLocations -> context.getString(R.string.scan_progress_indexing_locations)
            progress.estimatedTotal > 0 -> context.getString(
                R.string.notif_scan_prog_full,
                format(progress.scanned),
                format(progress.estimatedTotal),
                monthSuffix(progress.currentYearMonth)
            )
            else -> context.getString(
                R.string.notif_scan_prog_unk,
                format(progress.scanned),
                monthSuffix(progress.currentYearMonth)
            )
        }

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(context.getString(R.string.notif_scan_prog_title))
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply {
                if (fraction != null) {
                    setProgress(100, (fraction * 100).toInt().coerceIn(0, 100), false)
                } else {
                    setProgress(0, 0, true)
                }
            }
            .build()
    }

    /**
     * Terminal notification: a short "finished" message that is *not* ongoing, so the user can
     * dismiss it and it disappears on its own.
     */
    fun buildFinished(context: Context, scanned: Int): Notification {
        ensureChannel(context)
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(context.getString(R.string.notif_scan_done_title))
            .setContentText(context.getString(R.string.notif_scan_done_text, format(scanned)))
            .setOngoing(false)
            .setAutoCancel(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    fun showOngoing(context: Context, progress: ScanProgress) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        try {
            manager.notify(NOTIFICATION_ID, buildOngoing(context, progress))
        } catch (e: Exception) {
            android.util.Log.w("ScanNotificationHelper", "Failed to post ongoing notification: ${e.message}")
        }
    }

    fun showFinished(context: Context, scanned: Int) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        try {
            manager.notify(NOTIFICATION_ID, buildFinished(context, scanned))
        } catch (e: Exception) {
            android.util.Log.w("ScanNotificationHelper", "Failed to post finished notification: ${e.message}")
        }
    }

    fun cancel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(NOTIFICATION_ID)
    }

    private fun monthSuffix(yearMonth: Int): String =
        if (yearMonth > 0) " · ${MonthBucketing.labelOf(yearMonth)}" else ""

    private fun format(value: Int): String = "%,d".format(value)
}
