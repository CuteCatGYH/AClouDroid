package app.acloudroid.qwq.feature.drive.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.acloudroid.qwq.R
import app.acloudroid.qwq.di.appContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi

/**
 * Background WorkManager worker that drains the Drive upload queue and notifies progress.
 *
 * This is the ONLY drain engine. `DriveRepository.enqueueUpload` used to also start an in-process
 * coroutine that drained the same queue; see the note on `uploadDrainMutex` there.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DriveUploadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override suspend fun doWork(): Result {
        val driveRepository = applicationContext.appContainer().driveRepository

        ensureNotificationChannel()
        notificationManager.cancel(COMPLETION_NOTIFICATION_ID)

        Log.i(TAG, "DriveUploadWorker started processing upload queue...")

        // Promote to a foreground worker.
        //
        // A 300 MB file on mobile data takes many minutes. As a plain background worker the OS is
        // free to cancel it whenever it wants memory — which is exactly what happened on device
        // (WM-WorkerWrapper: Work ... was cancelled at 22:21:06, followed by a restart that
        // re-executed the same task). Foreground execution is the only way WorkManager guarantees
        // the transfer is allowed to run to completion, and it also gives the user a visible
        // ongoing notification, which an upload of this length needs regardless.
        try {
            setForeground(createForegroundInfo())
        } catch (e: Exception) {
            // Android 12+ can refuse a foreground promotion (background start restrictions).
            // Falling through is correct: the upload still works, it just loses the guarantee.
            Log.w(TAG, "setForeground failed, continuing as a background worker: ${e.message}")
        }

        // Poll the repository's active-task flow on a short cadence and push to the notification
        // directly.
        //
        // ## Why the notification used to freeze and then jump to 100%
        //
        // This used to `collect(observeActive())` in a side scope, while the *same* worker also ran
        // the drain loop. Two things went wrong:
        //
        //   1. `observeActive()` is a Room Flow over `drive_upload_queue`. `updateProgressAndSpeed`
        //      writes every 250 ms, so the flow emitted constantly, but each emission re-ran
        //      `notify()` on the SAME notification id. Android coalesces notification updates and
        //      will happily drop intermediate ones — the bar was being redrawn far more often than
        //      the system visually updates it, so it looked frozen at whatever value happened to
        //      survive coalescing (18%) and then snapped to 100% at completion.
        //   2. The side scope was cancelled in `finally`, so the last few hundred ms of progress
        //      were never delivered at all.
        //
        // Polling at a rate below Android's coalescing threshold, and emitting only when the
        // rendered percent actually changes, fixes both. The UI banner keeps using the Room flow
        // (it is real Compose state and has no coalescing problem).
        //
        // ## Why this now uses a dedicated single-thread dispatcher
        //
        // `observeActiveSnapshot()` issues a fresh SQLite query on every tick, and each call was
        // landing on a *different* thread from `Dispatchers.IO`'s pool. Measured on device: the
        // notification writes alternated between thread 30362 and 32625 twice a second, and a
        // progress-only 7 MB upload produced a 78 MB concurrent-mark-compact GC
        // (`freed 78MB AllocSpace bytes, 1406 LOS objects`) because every call re-materialised the
        // entity list on a cold thread.
        //
        // One dedicated thread keeps the query warm, and makes the notification cadence
        // predictable instead of scheduler-dependent.
        val notificationDispatcher = Dispatchers.IO.limitedParallelism(1)
        val notificationJob = CoroutineScope(notificationDispatcher).launch {
            var lastPercent = -1
            var lastText: String? = null
            while (isActive) {
                val current = driveRepository.uploadQueue.observeActiveSnapshot().firstOrNull()
                if (current != null) {
                    val percent = if (current.filesize > 0) {
                        ((current.bytesUploaded * 100) / current.filesize).toInt().coerceIn(0, 100)
                    } else 0
                    if (percent != lastPercent || current.speedText != lastText) {
                        lastPercent = percent
                        lastText = current.speedText
                        showProgressNotification(
                            filename = current.filename,
                            bytesUploaded = current.bytesUploaded,
                            filesize = current.filesize,
                            speedText = current.speedText
                        )
                    }
                }
                delay(NOTIFICATION_REFRESH_MS)
            }
        }

        val (processedCount, failureCount) = try {
            driveRepository.drainUploadQueue()
        } finally {
            // Let the poller deliver one final frame before the completion notification replaces it.
            delay(200)
            notificationJob.cancel()
        }

        // `failureCount` only counts failures that happened in THIS pass.
        //
        // A row that fails is moved to FAILED by `executeUpload`, so `getNextPending()` will no
        // longer return it — a later pass therefore reports `failed=0` even though the queue still
        // holds work that did not upload. Observed on device:
        //
        //   22:03:01 finished pass: processed=0, failed=1  -> Result.retry()
        //   22:03:32 finished pass: processed=0, failed=0  -> Result.success()
        //
        // The second pass uploaded nothing, the file was still failed, and WorkManager was told
        // "done". The outcome is that the notification says the upload completed while the file
        // sits behind a Retry button. The drain loop's own counter is the wrong evidence; the
        // queue table is the source of truth.
        val stillPending = driveRepository.uploadQueue.hasPendingWork()
        val stillFailed = driveRepository.uploadQueue.hasFailedWork()

        if (processedCount > 0) {
            notificationManager.cancel(NOTIFICATION_ID)
            showCompletionNotification(processedCount)
        } else {
            notificationManager.cancel(NOTIFICATION_ID)
        }

        Log.i(
            TAG,
            "DriveUploadWorker finished pass: processed=$processedCount, failed=$failureCount, " +
                "stillPending=$stillPending, stillFailed=$stillFailed"
        )

        // Bounded retry.
        //
        // WorkManager's default retry backoff re-runs the worker forever. With a long upload that
        // the OS already cancelled, that produced a visible cancel/restart loop on device (worker
        // cancelled at 22:21:06, restarted at 22:21:20, then re-executed the same task at
        // 22:21:40). Retrying is still right for a transient network failure, but only a limited
        // number of times.
        //
        // The decision is driven by what is STILL in the queue, not by this pass's failure count:
        // a row that failed on an earlier attempt is not re-reported here, so `failed == 0` does
        // not mean the work is done (see the note above `stillPending`).
        return when {
            !stillPending && !stillFailed -> Result.success()
            runAttemptCount < MAX_RETRY_ATTEMPTS -> Result.retry()
            else -> {
                Log.w(TAG, "DriveUploadWorker giving up after ${runAttemptCount + 1} attempts")
                Result.failure()
            }
        }
    }

    /**
     * ForegroundServiceType on Android 14+ must be declared in the manifest for the promotion to
     * be accepted. We use `dataSync`, which is the correct type for a user-initiated file upload.
     */
    private fun createForegroundInfo(): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("正在上传至 iCloud Drive")
            .setContentText("准备中...")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(0, 0, true)
            .build()

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        // Share NOTIFICATION_ID with progress updates so Android renders ONE live upload
        // notification instead of stacking a stuck "准备中..." foreground row alongside progress.
        return ForegroundInfo(NOTIFICATION_ID, notification, type)
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "云盘文件上传",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "展示 iCloud Drive 文件上传进度与结果"
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun showProgressNotification(
        filename: String,
        bytesUploaded: Long,
        filesize: Long,
        speedText: String?
    ) {
        val percent = if (filesize > 0) ((bytesUploaded * 100) / filesize).toInt().coerceIn(0, 100) else 0
        // Indeterminate only when there is genuinely nothing to measure. `speedText` carries
        // "校验中 42%" / "上传中… 8.7 MB/s 分片 15/37 (77%)" / "正在写入云盘...", so its presence of
        // a '%' is the signal that a determinate bar is meaningful.
        val hasMeasurableProgress = speedText?.contains('%') == true
        val isIndeterminate = !hasMeasurableProgress
        val subtitle = speedText?.takeIf { it.isNotBlank() } ?: "准备中..."

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("正在上传至 iCloud Drive")
            .setContentText("$filename · $subtitle")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, percent, isIndeterminate)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        notificationManager.notify(NOTIFICATION_ID, notification)
    }

    private fun showCompletionNotification(count: Int) {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("iCloud Drive 上传完成")
            .setContentText("已成功上传 $count 个文件")
            .setOngoing(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        notificationManager.notify(COMPLETION_NOTIFICATION_ID, notification)
    }

    companion object {
        private const val TAG = "DriveUploadWorker"
        private const val UNIQUE_WORK_NAME = "icloud_drive_upload_worker"
        private const val CHANNEL_ID = "icloud_drive_upload"
        private const val NOTIFICATION_ID = 2001

        /**
         * Notification redraw cadence.
         *
         * Deliberately slower than the 250 ms progress write. Android rate-limits notification
         * updates (and OEM variants throttle harder), so pushing every sample made intermediate
         * frames get dropped wholesale. 500 ms still looks smooth on a progress bar while staying
         * under the coalescing threshold.
         */
        private const val NOTIFICATION_REFRESH_MS = 500L

        /**
         * How many times a failing drain pass may be retried before the task is surfaced as FAILED.
         *
         * `resume`-style infinite retry is wrong for uploads: the OS will cancel the worker anyway
         * when it needs memory, and every restart re-runs the drain from scratch.
         */
        private const val MAX_RETRY_ATTEMPTS = 3

        /**
         * How far in the future an `ENQUEUED` work may be scheduled before it counts as stalled.
         *
         * 30 s leaves room for the ordinary dispatch delay (normally well under a second) so a
         * healthy work is never re-scheduled behind the user's back, while still catching the
         * minutes-to-hours deferrals seen on device. See [isOutOfWindow].
         */
        private const val STUCK_GRACE_MS = 30_000L

        /**
         * Separate ID for the post-upload completion notification so it survives WorkManager
         * detaching and clearing the foreground service's [NOTIFICATION_ID] when `doWork()` returns.
         */
        private const val COMPLETION_NOTIFICATION_ID = 2002

        /**
         * Cancels any work for [UNIQUE_WORK_NAME] that cannot make progress.
         *
         * A work is "stale" when it claims to be active but its process is gone. WorkManager
         * keeps such a record in RUNNING indefinitely, and under [ExistingWorkPolicy.KEEP] that
         * record owns the unique name — so every subsequent enqueue is silently dropped and the
         * upload sits at "排队中" with no worker log at all. Cancelling it lets the next enqueue
         * through.
         *
         * Safe to call at any time: cancelling a work that is genuinely running just ends its
         * pass, and the queue rows it did not reach stay QUEUED for the next pass.
         */
        fun pruneStaleWork(context: Context) {
            val workManager = WorkManager.getInstance(context.applicationContext)

            // Cancel by unique name rather than filtering on WorkInfo.state.
            //
            // Filtering looked correct but did not work on device: a work whose process had been
            // killed was reported by `getWorkInfosForUniqueWork` with a terminal state (so the
            // filter skipped it) while the WorkSpec row was still RUNNING and still owned the
            // unique name. KEEP then silently dropped every subsequent enqueue, and the banner sat
            // at "排队中" indefinitely.
            //
            // Cancelling the whole unique name sidesteps the reporting mismatch: it moves any
            // lingering spec to a terminal state, freeing the name. Nothing is lost by doing this
            // aggressively — the queue lives in `drive_upload_queue`, not in the work, so the next
            // pass re-reads it and uploads whatever is still QUEUED.
            val outstanding = workManager.getWorkInfosForUniqueWork(UNIQUE_WORK_NAME).get()
            if (outstanding.isNotEmpty()) {
                Log.w(
                    TAG,
                    "Cancelling ${outstanding.size} outstanding upload work(s) to free the " +
                        "unique name: ${outstanding.map { "${it.id.toString().take(8)}=${it.state}" }}"
                )
            }
            runCatching { workManager.cancelUniqueWork(UNIQUE_WORK_NAME) }
                .onFailure { Log.w(TAG, "cancelUniqueWork failed: ${it.message}") }
        }

        fun enqueue(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<DriveUploadWorker>()
                .setConstraints(constraints)
                .build()

            // KEEP, not APPEND_OR_REPLACE.
            //
            // APPEND_OR_REPLACE chains each new request as a DEPENDENT of the previous one, so a
            // new upload cannot start until every earlier work finishes. That is wrong here for
            // two reasons:
            //
            //   1. Serialisation is already handled — `DriveRepository.drainUploadQueue()` takes
            //      `uploadDrainMutex`, and a drain pass processes the WHOLE queue anyway. A second
            //      worker starting concurrently just blocks on the mutex, finds an empty queue and
            //      exits. The WorkManager-level chaining only adds latency.
            //   2. The chain can deadlock permanently. Observed on device: one work stuck in
            //      RUNNING after its process was killed, so every later upload sat in ENQUEUED
            //      forever and the banner showed "排队中" indefinitely. The dependency table read
            //      7681baf5(RUNNING) -> befb1fad(ENQUEUED) -> 93e0a19f(FAILED) -> 0dcfd99e(FAILED).
            //
            // KEEP is also what makes the queue table the single source of truth: if a pass is
            // already scheduled it will drain whatever is queued, including the row we just added.
            // Surviving a process kill does not depend on the work chain — it depends on
            // `drive_upload_queue`, whose QUEUED rows are re-scanned by the next pass.
            //
            // KEEP has its own hazard: a work left RUNNING by a killed process keeps the unique
            // name occupied forever, and KEEP would then silently ignore every new enqueue. That
            // is why stale work is pruned just below.
            val workManager = WorkManager.getInstance(context.applicationContext)

            // Do NOT prune here.
            //
            // Pruning on every enqueue actively broke uploads: observed on device as
            //
            //   05.806 Enqueued upload #10
            //   05.839 Cancelling 2 outstanding upload work(s)
            //   05.886 DriveUploadWorker started processing...
            //   05.913 Worker executing upload #9      <- only #9, #10 never ran
            //
            // The cancel killed the pass that was about to pick up #10, and KEEP then declined to
            // schedule a replacement because the cancelled work had not finished transitioning
            // out of its slot yet — so #10 sat in QUEUED with no worker at all.
            //
            // Stale-work repair belongs to process startup (see IClouDroidApp), where it can run
            // before any upload exists. Here it would race the very pass it is meant to help.

            workManager.enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )

            // KEEP silently declines when the unique name is owned by a work that cannot make
            // progress — either one the system dropped (WorkSpec stuck RUNNING) or one JobScheduler
            // deferred far into the future. Neither is visible as an error, so check right after
            // and replace it if we got nothing usable.
            if (!isWorkActive(context.applicationContext) ||
                isOutOfWindow(context.applicationContext)
            ) {
                Log.w(TAG, "KEEP did not schedule a usable drain pass; replacing it")
                forceEnqueue(context.applicationContext)
            }
        }

        /**
         * True when a work for [UNIQUE_WORK_NAME] is currently running or about to run.
         *
         * Reads WorkInfo state rather than the WorkSpec row: the row can stay RUNNING long after
         * the process died, which is precisely the condition this check must not misread as
         * "active".
         */
        fun isWorkActive(context: Context): Boolean = runCatching {
            WorkManager.getInstance(context.applicationContext)
                .getWorkInfosForUniqueWork(UNIQUE_WORK_NAME)
                .get()
                .any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
        }.getOrDefault(false)

        /**
         * True when the only work for [UNIQUE_WORK_NAME] is scheduled so far out that waiting for
         * it is worse than re-scheduling it ourselves.
         *
         * ## Why [isWorkActive] alone is not enough
         *
         * `isWorkActive` counts `ENQUEUED` as alive, which is correct for a job about to run and
         * wrong for one JobScheduler has deferred. Measured on device while an upload sat at
         * "排队中" indefinitely:
         *
         * ```
         * JOB #u0a549/222 ... TIME=+39m21s419ms:none NET BATNOTLOW
         * JOB #u0a549/223 ... TIME=+2s991ms:none  NET  system stops=5
         * ```
         *
         * Under `ExistingWorkPolicy.KEEP` that record owns the unique name for the whole 39
         * minutes, so every enqueue is silently discarded. `pruneStaleWork()` does fix it, but only
         * runs at process start — a long-lived process never gets a second chance, which is why
         * killing the app "fixed" the symptom.
         *
         * Returns false when there is no work at all; callers pair this with
         * `hasPendingWork()`.
         */
        fun isOutOfWindow(context: Context, graceMs: Long = STUCK_GRACE_MS): Boolean = runCatching {
            val now = System.currentTimeMillis()
            val infos = WorkManager.getInstance(context.applicationContext)
                .getWorkInfosForUniqueWork(UNIQUE_WORK_NAME)
                .get()
            infos.isNotEmpty() && infos.none { it.state == WorkInfo.State.RUNNING } &&
                infos.all { it.state != WorkInfo.State.ENQUEUED || it.nextScheduleTimeMillis - now > graceMs }
        }.getOrDefault(false)

        /**
         * Schedules a drain pass for whatever is queued, ignoring the existing-work state.
         *
         * This is the safety net for the one failure mode KEEP cannot recover from on its own: a
         * work that the system dropped while its WorkSpec still held the unique name. `cancelUniqueWork`
         * is what actually frees the slot — KEEP alone would keep declining to schedule.
         *
         * Only call this when a QUEUED row is known to exist and nothing is currently draining;
         * cancelling unconditionally mid-upload would restart the transfer.
         */
        fun forceEnqueue(context: Context) {
            val workManager = WorkManager.getInstance(context.applicationContext)
            runCatching { workManager.cancelUniqueWork(UNIQUE_WORK_NAME) }
                .onFailure { Log.w(TAG, "forceEnqueue: cancel failed: ${it.message}") }
            workManager.enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<DriveUploadWorker>()
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build()
                    )
                    .build()
            )
        }

        /** Cancels any running or scheduled upload worker task (used on logout). */
        fun cancel(context: Context) {
            runCatching {
                val workManager = WorkManager.getInstance(context.applicationContext)
                workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            }.onFailure { Log.w(TAG, "cancel failed: ${it.message}") }
        }
    }
}
