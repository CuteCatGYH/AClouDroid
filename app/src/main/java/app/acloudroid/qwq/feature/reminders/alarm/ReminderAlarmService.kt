package app.acloudroid.qwq.feature.reminders.alarm

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

/**
 * Foreground service (`shortService`) driving continuous alarm ringtone ([AudioAttributes.USAGE_ALARM])
 * and rhythmic vibration for strong-alarm Reminders, paired with a full-screen intent notification.
 * Automatically silences after [AUTO_TIMEOUT_MS] and converts to a standard reminder notification.
 */
class ReminderAlarmService : Service() {

    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentRecordName: String = ""
    private var currentTitle: String = ""
    private var currentNotes: String = ""
    private var currentListName: String = ""
    private var currentTriggerMs: Long = 0L

    private val timeoutRunnable = Runnable {
        Log.i(TAG, "Strong alarm auto-timed out for $currentRecordName; converting to standard notification")
        if (currentRecordName.isNotBlank()) {
            ReminderNotificationHelper.showNormalReminderNotification(
                context = applicationContext,
                recordName = currentRecordName,
                title = currentTitle,
                notes = currentNotes,
                listName = currentListName,
                triggerAtMs = currentTriggerMs,
            )
        }
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            val filterRecord = intent.getStringExtra(ReminderAlarmScheduler.EXTRA_REMINDER_RECORD_NAME)
            if (filterRecord.isNullOrBlank() || filterRecord == currentRecordName) {
                stopSelf()
            }
            return START_NOT_STICKY
        }

        val recordName = intent?.getStringExtra(ReminderAlarmScheduler.EXTRA_REMINDER_RECORD_NAME).orEmpty()
        val title = intent?.getStringExtra(ReminderAlarmActivity.EXTRA_TITLE).orEmpty()
        val notes = intent?.getStringExtra(ReminderAlarmActivity.EXTRA_NOTES).orEmpty()
        val listName = intent?.getStringExtra(ReminderAlarmActivity.EXTRA_LIST_NAME).orEmpty()
        val triggerAtMs = intent?.getLongExtra(ReminderAlarmScheduler.EXTRA_TRIGGER_AT_MS, 0L) ?: 0L

        currentRecordName = recordName
        currentTitle = title
        currentNotes = notes
        currentListName = listName
        currentTriggerMs = triggerAtMs
        activeRecordName = recordName

        val notif = ReminderNotificationHelper.buildStrongAlarmForegroundNotification(
            context = this,
            recordName = recordName,
            title = title,
            notes = notes,
            listName = listName,
            triggerAtMs = triggerAtMs,
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    FOREGROUND_NOTIFICATION_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
                )
            } else {
                startForeground(FOREGROUND_NOTIFICATION_ID, notif)
            }
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed for ReminderAlarmService", e)
        }

        startAudioAndVibration()
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.postDelayed(timeoutRunnable, AUTO_TIMEOUT_MS)

        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "shortService OS timeout reached; stopping cleanly")
        stopSelf()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(timeoutRunnable)
        stopAudioAndVibration()
        if (activeRecordName == currentRecordName) {
            activeRecordName = null
        }
        super.onDestroy()
    }

    private fun startAudioAndVibration() {
        stopAudioAndVibration()
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            if (uri != null) {
                mediaPlayer = MediaPlayer().apply {
                    setDataSource(applicationContext, uri)
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    isLooping = true
                    prepare()
                    start()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start alarm MediaPlayer", e)
        }

        try {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator = vib
            val pattern = longArrayOf(0, 600, 400, 600, 1000)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vib?.vibrate(pattern, 0)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start alarm vibration", e)
        }
    }

    private fun stopAudioAndVibration() {
        runCatching {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        }
        mediaPlayer = null
        runCatching { vibrator?.cancel() }
        vibrator = null
    }

    companion object {
        private const val TAG = "ReminderAlarmService"
        private const val FOREGROUND_NOTIFICATION_ID = 69_991
        private const val AUTO_TIMEOUT_MS = 120_000L // 2 minutes (well under Android 14+ shortService 3-min limit)
        private const val ACTION_STOP = "app.acloudroid.qwq.action.STOP_REMINDER_ALARM_SERVICE"

        @Volatile
        var activeRecordName: String? = null
            private set

        fun start(
            context: Context,
            recordName: String,
            title: String,
            notes: String,
            listName: String,
            triggerAtMs: Long,
        ) {
            val intent = Intent(context, ReminderAlarmService::class.java).apply {
                putExtra(ReminderAlarmScheduler.EXTRA_REMINDER_RECORD_NAME, recordName)
                putExtra(ReminderAlarmActivity.EXTRA_TITLE, title)
                putExtra(ReminderAlarmActivity.EXTRA_NOTES, notes)
                putExtra(ReminderAlarmActivity.EXTRA_LIST_NAME, listName)
                putExtra(ReminderAlarmScheduler.EXTRA_TRIGGER_AT_MS, triggerAtMs)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure {
                Log.e(TAG, "Failed to start ReminderAlarmService", it)
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, ReminderAlarmService::class.java)) }
        }

        fun stopIfMatching(context: Context, recordName: String) {
            if (activeRecordName == recordName) {
                stop(context)
            }
        }
    }
}
