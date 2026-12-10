package app.acloudroid.qwq.feature.photos.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.MainActivity
import app.acloudroid.qwq.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service to maintain process priority and prevent OEM background freezing/freezing
 * during photo auto-backup when "保持后台常驻" is enabled in App Settings.
 */
class KeepAliveBackupService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var remindersSyncJob: Job? = null
    private var calendarSyncJob: Job? = null
    private var contactsSyncJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "KeepAliveBackupService started (action=${intent?.action})")
        val notification = buildNotification()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to startForeground for KeepAliveBackupService", e)
            stopSelf()
            return START_NOT_STICKY
        }

        restartRemindersSyncLoop()
        restartCalendarSyncLoop()
        restartContactsSyncLoop()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Android 15+ (API 35+) enforces a 6-hour/24h quota on `dataSync` foreground services.
     * Stopping gracefully here prevents the OS from killing the process with
     * `ForegroundServiceDidNotStopInTimeException`.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(
            TAG,
            "KeepAliveBackupService reached FGS timeout (startId=$startId, fgsType=$fgsType); stopping gracefully"
        )
        remindersSyncJob?.cancel()
        calendarSyncJob?.cancel()
        contactsSyncJob?.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        Log.i(TAG, "KeepAliveBackupService destroyed")
        remindersSyncJob?.cancel()
        calendarSyncJob?.cancel()
        contactsSyncJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun restartRemindersSyncLoop() {
        remindersSyncJob?.cancel()
        remindersSyncJob = serviceScope.launch {
            val app = applicationContext as? IClouDroidApp ?: return@launch
            val settings = app.container.appSettings
            while (isActive) {
                val intervalMinutes = settings.remindersSyncIntervalMinutes.value
                if (intervalMinutes <= 0L) {
                    delay(60_000L)
                    continue
                }
                if (app.container.sessionManager.isLoggedIn()) {
                    try {
                        val res = app.container.remindersRepository.syncIncrementalIfStale(
                            minIntervalMs = (intervalMinutes * 60_000L) - 5_000L
                        )
                        if (res.isFailure) {
                            Log.w(TAG, "KeepAlive Reminders sync failed: ${res.exceptionOrNull()?.message}")
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "KeepAlive Reminders sync error", e)
                    }
                }
                delay(intervalMinutes.coerceAtLeast(1L) * 60_000L)
            }
        }
    }

    private fun restartCalendarSyncLoop() {
        calendarSyncJob?.cancel()
        calendarSyncJob = serviceScope.launch {
            val app = applicationContext as? IClouDroidApp ?: return@launch
            val settings = app.container.appSettings
            while (isActive) {
                val enabled = settings.calendarSyncEnabled.value
                val intervalMinutes = settings.calendarSyncIntervalMinutes.value
                if (enabled) {
                    app.container.calendarSyncRepository.registerLocalChangeObserver()
                }
                if (!enabled || intervalMinutes <= 0L) {
                    delay(60_000L)
                    continue
                }
                if (app.container.sessionManager.isLoggedIn()) {
                    try {
                        app.container.calendarSyncRepository.syncIfStale(
                            minIntervalMs = (intervalMinutes * 60_000L) - 5_000L
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "KeepAlive Calendar sync error", e)
                    }
                }
                delay(intervalMinutes.coerceAtLeast(1L) * 60_000L)
            }
        }
    }

    private fun restartContactsSyncLoop() {
        contactsSyncJob?.cancel()
        contactsSyncJob = serviceScope.launch {
            val app = applicationContext as? IClouDroidApp ?: return@launch
            val settings = app.container.appSettings
            while (isActive) {
                val enabled = settings.contactsSyncEnabled.value
                val intervalMinutes = settings.contactsSyncIntervalMinutes.value
                if (enabled) {
                    app.container.contactsSyncRepository.registerLocalChangeObserver()
                }
                if (!enabled || intervalMinutes <= 0L) {
                    delay(60_000L)
                    continue
                }
                if (app.container.sessionManager.isLoggedIn()) {
                    try {
                        app.container.contactsSyncRepository.syncIfStale(
                            minIntervalMs = (intervalMinutes * 60_000L) - 5_000L
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "KeepAlive Contacts sync error", e)
                    }
                }
                delay(intervalMinutes.coerceAtLeast(1L) * 60_000L)
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "后台常驻备份服务"
            val descriptionText = "保持应用后台常驻运行"
            val importance = NotificationManager.IMPORTANCE_LOW
            val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
                description = descriptionText
                setShowBadge(false)
            }
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AClouDroid 后台备份服务")
            .setContentText("保持后台常驻运行")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        private const val TAG = "KeepAliveBackupService"
        private const val CHANNEL_ID = "keep_alive_backup_channel"
        private const val NOTIFICATION_ID = 9982
        private const val ACTION_REFRESH_CONFIG = "app.acloudroid.qwq.action.KEEP_ALIVE_REFRESH_CONFIG"

        fun notifyConfigChanged(context: Context) {
            try {
                val intent = Intent(context, KeepAliveBackupService::class.java).apply {
                    action = ACTION_REFRESH_CONFIG
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to notify KeepAliveBackupService config change", e)
            }
        }

        fun start(context: Context) {
            try {
                val intent = Intent(context, KeepAliveBackupService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                Log.i(TAG, "Requested KeepAliveBackupService start")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start KeepAliveBackupService", e)
            }
        }

        fun stop(context: Context) {
            try {
                val intent = Intent(context, KeepAliveBackupService::class.java)
                context.stopService(intent)
                Log.i(TAG, "Requested KeepAliveBackupService stop")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to stop KeepAliveBackupService", e)
            }
        }
    }
}
