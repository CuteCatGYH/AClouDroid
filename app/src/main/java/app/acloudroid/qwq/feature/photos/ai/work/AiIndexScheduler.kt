package app.acloudroid.qwq.feature.photos.ai.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import app.acloudroid.qwq.data.settings.AppSettings
import java.util.concurrent.TimeUnit

object AiIndexScheduler {

    fun scheduleIncremental(
        context: Context,
        settings: AppSettings,
        immediateUserTriggered: Boolean = false
    ) {
        if (!settings.edgeAiEnabled.value) return
        val requireChargingWifi = settings.edgeAiRequireChargingWifi.value && !immediateUserTriggered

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

        val request = OneTimeWorkRequestBuilder<AiPhotoIndexWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 60, TimeUnit.SECONDS)
            .addTag(AiPhotoIndexWorker.UNIQUE_WORK_NAME)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            AiPhotoIndexWorker.UNIQUE_WORK_NAME,
            if (immediateUserTriggered) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(AiPhotoIndexWorker.UNIQUE_WORK_NAME)
        AiNotificationHelper.cancel(context)
    }
}
