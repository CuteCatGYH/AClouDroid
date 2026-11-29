package app.acloudroid.qwq.feature.photos.data

import android.content.Context
import app.acloudroid.qwq.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.util.Locale

/**
 * In-memory snapshot of an active photo/video upload for the backup queue UI and notification.
 */
data class PhotoUploadProgressState(
    val taskId: Long,
    val filename: String,
    val phase: String,
    val bytesUploaded: Long,
    val totalBytes: Long,
    val percent: Int,
    val speedBytesPerSec: Double = 0.0
)

internal data class UploadSpeedSample(
    val phase: String,
    val bytes: Long,
    val timestampMs: Long,
    val smoothedBps: Double
)

/**
 * Pure parser and speed/label helpers kept free of Android/Go dependencies for unit testing.
 */
internal object PhotoProgressCodec {
    const val PHASE_HASH = "HASH"
    const val PHASE_UPLOAD = "UPLOAD"
    const val PHASE_COMMIT = "COMMIT"

    fun parse(
        taskId: Long,
        filename: String,
        rawJson: String,
        fallbackTotalBytes: Long,
        nowMs: Long,
        prevSample: UploadSpeedSample?
    ): Pair<PhotoUploadProgressState?, UploadSpeedSample?> {
        if (rawJson.isBlank()) return null to prevSample
        val json = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null to prevSample
        val phase = json.optString("phase", "")
        val bytes = json.optLong("bytesUploaded", 0L).coerceAtLeast(0L)
        val total = json.optLong("totalBytes", fallbackTotalBytes).let {
            if (it > 0L) it else fallbackTotalBytes
        }.coerceAtLeast(0L)
        val pctRaw = json.optDouble("progress", 0.0)
        val pct = if (phase == PHASE_COMMIT) {
            100
        } else {
            pctRaw.toInt().coerceIn(0, 100)
        }

        val nextSample: UploadSpeedSample?
        val bps: Double
        if (phase == PHASE_UPLOAD) {
            if (prevSample != null && prevSample.phase == PHASE_UPLOAD) {
                val dtMs = nowMs - prevSample.timestampMs
                val dBytes = bytes - prevSample.bytes
                if (dtMs >= 250L && dBytes >= 0L) {
                    val instant = (dBytes * 1000.0) / dtMs.toDouble()
                    val smoothed = if (prevSample.smoothedBps > 0.0) {
                        prevSample.smoothedBps * 0.6 + instant * 0.4
                    } else {
                        instant
                    }
                    bps = smoothed
                    nextSample = UploadSpeedSample(phase, bytes, nowMs, smoothed)
                } else {
                    bps = prevSample.smoothedBps
                    nextSample = prevSample
                }
            } else {
                bps = 0.0
                nextSample = UploadSpeedSample(phase, bytes, nowMs, 0.0)
            }
        } else {
            bps = 0.0
            nextSample = null
        }

        return PhotoUploadProgressState(
            taskId = taskId,
            filename = filename,
            phase = phase,
            bytesUploaded = bytes,
            totalBytes = total,
            percent = pct,
            speedBytesPerSec = bps
        ) to nextSample
    }
}

class PhotoUploadProgressTracker {
    private val _progress = MutableStateFlow<Map<Long, PhotoUploadProgressState>>(emptyMap())
    val progress: StateFlow<Map<Long, PhotoUploadProgressState>> = _progress.asStateFlow()

    fun setPreparing(taskId: Long, filename: String, fileSize: Long) {
        _progress.update { current ->
            current + (taskId to PhotoUploadProgressState(
                taskId = taskId,
                filename = filename,
                phase = "",
                bytesUploaded = 0L,
                totalBytes = fileSize,
                percent = 0,
                speedBytesPerSec = 0.0
            ))
        }
    }

    fun update(state: PhotoUploadProgressState) {
        _progress.update { current -> current + (state.taskId to state) }
    }

    fun clear(taskId: Long) {
        _progress.update { current ->
            if (taskId in current) current - taskId else current
        }
    }
}

object PhotoProgressFormatter {
    fun formatPhaseDetail(context: Context, progress: PhotoUploadProgressState?): String {
        if (progress == null || progress.phase.isBlank()) {
            return context.getString(R.string.backup_queue_phase_preparing)
        }
        return when (progress.phase) {
            PhotoProgressCodec.PHASE_HASH ->
                context.getString(R.string.backup_queue_phase_hashing, progress.percent)
            PhotoProgressCodec.PHASE_UPLOAD -> {
                if (progress.speedBytesPerSec >= 1024.0) {
                    context.getString(
                        R.string.backup_queue_phase_uploading_speed,
                        progress.percent,
                        formatSpeed(progress.speedBytesPerSec)
                    )
                } else {
                    context.getString(R.string.backup_queue_phase_uploading, progress.percent)
                }
            }
            PhotoProgressCodec.PHASE_COMMIT ->
                context.getString(R.string.backup_queue_phase_committing)
            else -> context.getString(R.string.backup_queue_phase_preparing)
        }
    }

    fun formatSpeed(bytesPerSec: Double): String {
        return when {
            bytesPerSec >= 1024.0 * 1024.0 ->
                String.format(Locale.US, "%.1f MB/s", bytesPerSec / (1024.0 * 1024.0))
            bytesPerSec >= 1024.0 ->
                String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1024.0)
            else ->
                String.format(Locale.US, "%.0f B/s", bytesPerSec)
        }
    }
}
