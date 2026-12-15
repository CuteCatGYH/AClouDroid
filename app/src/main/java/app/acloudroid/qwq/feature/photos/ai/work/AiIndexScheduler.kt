package app.acloudroid.qwq.feature.photos.ai.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import app.acloudroid.qwq.data.settings.AppSettings
import java.util.concurrent.TimeUnit

object AiIndexScheduler {

    const val KEY_IGNORE_CHARGING_WIFI_ONCE = "ignore_charging_wifi_once"

    fun scheduleIncremental(
        context: Context,
        settings: AppSettings,
        immediateUserTriggered: Boolean = false,
        forceReplace: Boolean = false
    ) {
        if (!settings.edgeAiEnabled.value) return
        val request = buildWorkRequest(
            settings = settings,
            ignoreChargingWifiOnce = immediateUserTriggered
        )
        val policy = if (immediateUserTriggered || forceReplace) {
            ExistingWorkPolicy.REPLACE
        } else {
            ExistingWorkPolicy.KEEP
        }
        WorkManager.getInstance(context).enqueueUniqueWork(
            AiPhotoIndexWorker.UNIQUE_WORK_NAME,
            policy,
            request
        )
    }

    /**
     * Re-applies the current charging/Wi-Fi constraint immediately when the user toggles the
     * setting, replacing any queued or running worker so turning the constraint ON pauses an
     * active off-charger run right away.
     */
    fun rescheduleForConstraintChange(context: Context, settings: AppSettings) {
        if (!settings.edgeAiEnabled.value) {
            cancel(context)
            return
        }
        scheduleIncremental(
            context = context,
            settings = settings,
            immediateUserTriggered = false,
            forceReplace = true
        )
    }

    /**
     * Enqueues a constrained follow-up run chained after the currently finishing worker.
     * Used when a one-shot immediate run pauses (thermal/time-budget/retry) or a normal run
     * observes unplug/metered network so subsequent runs strictly obey the charging/Wi-Fi setting.
     */
    fun enqueueConstrainedFollowUp(
        context: Context,
        settings: AppSettings,
        initialDelaySeconds: Long = 0L
    ) {
        if (!settings.edgeAiEnabled.value) return
        val request = buildWorkRequest(
            settings = settings,
            ignoreChargingWifiOnce = false,
            initialDelaySeconds = initialDelaySeconds
        )
        WorkManager.getInstance(context).enqueueUniqueWork(
            AiPhotoIndexWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
    }

    private fun buildWorkRequest(
        settings: AppSettings,
        ignoreChargingWifiOnce: Boolean,
        initialDelaySeconds: Long = 0L
    ): OneTimeWorkRequest {
        val requireChargingWifi = settings.edgeAiRequireChargingWifi.value && !ignoreChargingWifiOnce
        val constraints = Constraints.Builder().apply {
            if (requireChargingWifi) {
                setRequiredNetworkType(NetworkType.UNMETERED)
                setRequiresCharging(true)
                setRequiresBatteryNotLow(true)
            } else {
                setRequiredNetworkType(NetworkType.CONNECTED)
                setRequiresBatteryNotLow(true)
            }
        }.build()

        return OneTimeWorkRequestBuilder<AiPhotoIndexWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(KEY_IGNORE_CHARGING_WIFI_ONCE to ignoreChargingWifiOnce))
            .setBackoffCriteria(BackoffPolicy.LINEAR, 60, TimeUnit.SECONDS)
            .apply {
                if (initialDelaySeconds > 0L) {
                    setInitialDelay(initialDelaySeconds, TimeUnit.SECONDS)
                }
            }
            .addTag(AiPhotoIndexWorker.UNIQUE_WORK_NAME)
            .build()
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(AiPhotoIndexWorker.UNIQUE_WORK_NAME)
        AiNotificationHelper.cancel(context)
    }
}
