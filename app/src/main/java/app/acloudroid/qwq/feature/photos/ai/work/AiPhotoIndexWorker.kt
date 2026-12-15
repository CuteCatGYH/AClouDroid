package app.acloudroid.qwq.feature.photos.ai.work

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import app.acloudroid.qwq.IClouDroidApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Background WorkManager task running incremental on-device AI indexing (`dataSync` foreground service).
 */
class AiPhotoIndexWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = coroutineScope {
        val container = (applicationContext as IClouDroidApp).container
        val coordinator = container.aiPhotoCoordinator
        if (!coordinator.isAiActiveAndReady() || container.photoRepository.isWipeInProgress()) {
            return@coroutineScope Result.success()
        }

        val notifJob = launch {
            try {
                coordinator.indexingProgress.collect { prog ->
                    if (prog.isRunning) {
                        runCatching {
                            setForeground(
                                ForegroundInfo(
                                    AiNotificationHelper.NOTIFICATION_ID,
                                    AiNotificationHelper.buildOngoing(
                                        applicationContext,
                                        prog
                                    ),
                                    foregroundServiceType()
                                )
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
            }
        }

        try {
            runCatching {
                setForeground(
                    ForegroundInfo(
                        AiNotificationHelper.NOTIFICATION_ID,
                        AiNotificationHelper.buildOngoing(applicationContext, 0, 0),
                        foregroundServiceType()
                    )
                )
            }
            val outcome = coordinator.runIncrementalIndexingPass(maxRunDurationMs = MAX_SINGLE_RUN_MS)
            notifJob.cancel()
            AiNotificationHelper.cancel(applicationContext)

            when (outcome) {
                AiIndexPassOutcome.COMPLETED,
                AiIndexPassOutcome.ABORTED_OR_DISABLED,
                AiIndexPassOutcome.NO_MODELS_READY -> Result.success()
                AiIndexPassOutcome.PAUSED_THERMAL,
                AiIndexPassOutcome.PAUSED_TIME_BUDGET -> Result.retry()
            }
        } catch (ce: CancellationException) {
            notifJob.cancel()
            AiNotificationHelper.cancel(applicationContext)
            throw ce
        } catch (e: Exception) {
            notifJob.cancel()
            AiNotificationHelper.cancel(applicationContext)
            Log.e(TAG, "AI index worker failed", e)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    private fun foregroundServiceType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }

    companion object {
        private const val TAG = "AiPhotoIndexWorker"
        const val UNIQUE_WORK_NAME = "ai_photo_index"
        private const val MAX_SINGLE_RUN_MS = 45L * 60L * 1000L
    }
}
