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
        val settings = container.appSettings
        if (!coordinator.isAiActiveAndReady() || container.photoRepository.isWipeInProgress()) {
            return@coroutineScope Result.success()
        }

        // Manual "Run now" bypasses charging/Wi-Fi only on its first attempt; any subsequent retry
        // or follow-up pass switches back to the normal constrained queue.
        val requestedOneShotBypass = inputData.getBoolean(AiIndexScheduler.KEY_IGNORE_CHARGING_WIFI_ONCE, false)
        val allowOffChargerOnce = requestedOneShotBypass && runAttemptCount == 0
        if (requestedOneShotBypass && runAttemptCount > 0 && settings.edgeAiRequireChargingWifi.value &&
            !coordinator.areChargingAndWifiSatisfied()
        ) {
            Log.i(TAG, "One-shot off-charger bypass expired on retry; handing off to constrained queue")
            AiIndexScheduler.enqueueConstrainedFollowUp(applicationContext, settings)
            return@coroutineScope Result.success()
        }

        val notifJob = launch {
            var lastNotifyAtMs = 0L
            var lastStage: AiIndexingStage? = null
            try {
                coordinator.indexingProgress.collect { prog ->
                    if (prog.isRunning) {
                        val nowMs = android.os.SystemClock.elapsedRealtime()
                        if (prog.stage != lastStage || nowMs - lastNotifyAtMs >= NOTIF_THROTTLE_MS) {
                            lastNotifyAtMs = nowMs
                            lastStage = prog.stage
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
            val outcome = coordinator.runIncrementalIndexingPass(
                maxRunDurationMs = MAX_SINGLE_RUN_MS,
                enforceChargingWifi = !allowOffChargerOnce
            )
            notifJob.cancel()
            AiNotificationHelper.cancel(applicationContext)

            when (outcome) {
                AiIndexPassOutcome.COMPLETED,
                AiIndexPassOutcome.ABORTED_OR_DISABLED,
                AiIndexPassOutcome.NO_MODELS_READY -> Result.success()
                AiIndexPassOutcome.PAUSED_CONSTRAINTS -> {
                    AiIndexScheduler.enqueueConstrainedFollowUp(applicationContext, settings)
                    Result.success()
                }
                AiIndexPassOutcome.PAUSED_THERMAL -> {
                    if (requestedOneShotBypass) {
                        AiIndexScheduler.enqueueConstrainedFollowUp(
                            applicationContext,
                            settings,
                            initialDelaySeconds = 120L
                        )
                        Result.success()
                    } else {
                        Result.retry()
                    }
                }
                AiIndexPassOutcome.PAUSED_TIME_BUDGET -> {
                    if (requestedOneShotBypass) {
                        AiIndexScheduler.enqueueConstrainedFollowUp(applicationContext, settings)
                        Result.success()
                    } else {
                        Result.retry()
                    }
                }
            }
        } catch (ce: CancellationException) {
            notifJob.cancel()
            AiNotificationHelper.cancel(applicationContext)
            throw ce
        } catch (e: Exception) {
            notifJob.cancel()
            AiNotificationHelper.cancel(applicationContext)
            Log.e(TAG, "AI index worker failed", e)
            if (requestedOneShotBypass) {
                if (runAttemptCount < 3) {
                    AiIndexScheduler.enqueueConstrainedFollowUp(
                        applicationContext,
                        settings,
                        initialDelaySeconds = 60L
                    )
                    Result.success()
                } else {
                    Result.failure()
                }
            } else {
                if (runAttemptCount < 3) Result.retry() else Result.failure()
            }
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
        private const val NOTIF_THROTTLE_MS = 1_500L
    }
}
