package app.acloudroid.qwq.feature.local.ui

import app.acloudroid.qwq.R
import app.acloudroid.qwq.ui.design.AppActionTooltip
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Pending
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.acloudroid.qwq.feature.photos.data.PhotoProgressCodec
import app.acloudroid.qwq.feature.photos.data.PhotoProgressFormatter
import app.acloudroid.qwq.feature.photos.data.PhotoUploadProgressState
import app.acloudroid.qwq.feature.photos.data.db.UploadQueueEntity
import app.acloudroid.qwq.ui.design.AppBottomSheet
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun BackupQueueSheet(
    tasks: List<UploadQueueEntity>,
    onDismiss: () -> Unit,
    onRetryFailed: () -> Unit,
    onClearCompleted: () -> Unit,
    onRemoveTask: (Long) -> Unit,
    onClearAll: () -> Unit,
    progressByTaskId: Map<Long, PhotoUploadProgressState> = emptyMap(),
    forceUploadUntil: Long = 0L,
    onForceUpload: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val style = LocalUiStyle.current
    val isMiuix = style == UiStyle.MIUIX
    val isOneUi = style == UiStyle.ONE_UI
    val useSheetTitle = isMiuix || isOneUi
    val pendingCount = tasks.count { it.status == "PENDING" }
    val uploadingCount = tasks.count { it.status == "UPLOADING" }
    val successCount = tasks.count { it.status == "SUCCESS" }
    val failedCount = tasks.count { it.status == "FAILED" }
    val isForceActive = forceUploadUntil > System.currentTimeMillis()

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = if (useSheetTitle) stringResource(R.string.backup_queue_title) else null,
        skipPartiallyExpanded = true,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.75f)
                .padding(horizontal = if (isMiuix) 4.dp else 20.dp, vertical = 8.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (!useSheetTitle) {
                    Text(
                        text = stringResource(R.string.backup_queue_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(2.dp))
                }
                Text(
                    text = stringResource(R.string.backup_queue_summary, tasks.size, pendingCount, uploadingCount, failedCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val hasActions = (tasks.isNotEmpty() || isForceActive || failedCount > 0 || successCount > 0)
            if (hasActions) {
                val actionPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (tasks.isNotEmpty() || isForceActive) {
                        AppSecondaryButton(
                            onClick = onForceUpload,
                            enabled = !isForceActive,
                            insideMargin = actionPadding
                        ) {
                            Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isForceActive) stringResource(R.string.backup_queue_btn_uploading) else stringResource(R.string.backup_queue_btn_upload))
                        }
                    }
                    if (failedCount > 0) {
                        AppSecondaryButton(
                            onClick = onRetryFailed,
                            insideMargin = actionPadding
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.backup_queue_btn_retry))
                        }
                    }
                    if (successCount > 0) {
                        AppSecondaryButton(
                            onClick = onClearCompleted,
                            insideMargin = actionPadding
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.backup_queue_btn_clear_done))
                        }
                    }
                    if (tasks.isNotEmpty()) {
                        AppSecondaryButton(
                            onClick = onClearAll,
                            isDestructive = true,
                            insideMargin = actionPadding
                        ) {
                            Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.backup_queue_btn_clear_all))
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            val hasQuotaPaused = tasks.any {
                it.status == "FAILED" &&
                    app.acloudroid.qwq.util.UploadErrorFormatter.isQuotaExceeded(it.lastError)
            }
            if (hasQuotaPaused) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Error,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "iCloud 储存空间已满，已暂停自动续传；清理或扩容后可点击「重试失败」继续。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            if (tasks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.CloudUpload,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "暂无备份任务，队列为空",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(tasks, key = { it.id }) { task ->
                        QueueItemRow(
                            task = task,
                            progress = progressByTaskId[task.id],
                            onRemove = { onRemoveTask(task.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueItemRow(
    task: UploadQueueEntity,
    progress: PhotoUploadProgressState?,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    val baseSubtitle = QueueSubtitle.build(
        fileSizeText = formatFileSize(task.fileSize),
        status = task.status,
        lastError = task.lastError
    )
    val subtitleText = if (task.status == "UPLOADING" && progress != null) {
        val phaseDetail = PhotoProgressFormatter.formatPhaseDetail(context, progress)
        "$baseSubtitle · $phaseDetail"
    } else {
        baseSubtitle
    }

    val style = LocalUiStyle.current
    AppGroupedCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = when (style) {
            UiStyle.MIUIX -> MiuixTheme.colorScheme.surface
            UiStyle.ONE_UI -> MaterialTheme.colorScheme.surface
            UiStyle.MATERIAL, UiStyle.MATERIAL1 -> null
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusIcon(status = task.status, progress = progress)

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.filename,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    // The error suffix only renders while the row is FAILED -- a re-queued row
                    // still holding a stale `lastError` would read as "this retry is failing".
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (QueueSubtitle.isFailed(task.status)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.width(8.dp))

            StatusChip(status = task.status, progress = progress)

            AppActionTooltip(label = stringResource(R.string.backup_queue_remove_item)) {
                IconButton(onClick = onRemove) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.backup_queue_remove_item),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusIcon(status: String, progress: PhotoUploadProgressState?) {
    when (status) {
        "UPLOADING" -> {
            val hasPhase = progress != null && progress.phase.isNotEmpty()
            val pct = progress?.percent?.coerceIn(0, 100) ?: 0
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(32.dp)
            ) {
                if (hasPhase) {
                    if (app.acloudroid.qwq.ui.theme.LocalUiStyle.current == app.acloudroid.qwq.ui.theme.UiStyle.MATERIAL) {
                        @OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
                        androidx.compose.material3.CircularWavyProgressIndicator(
                            progress = { pct / 100f },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        CircularProgressIndicator(
                            progress = { pct / 100f },
                            modifier = Modifier.fillMaxSize(),
                            strokeWidth = 2.5.dp
                        )
                    }
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            lineHeight = 9.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false
                    )
                } else {
                    app.acloudroid.qwq.ui.design.AppCircularProgressIndicator(size = 24.dp)
                }
            }
        }
        "SUCCESS" -> Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        "FAILED" -> Icon(Icons.Default.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
        else -> Icon(Icons.Default.Pending, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StatusChip(status: String, progress: PhotoUploadProgressState?) {
    val (label, containerColor, contentColor) = when (status) {
        "UPLOADING" -> {
            val uploadingLabel = when {
                progress?.phase == PhotoProgressCodec.PHASE_HASH ->
                    stringResource(R.string.backup_queue_item_hashing, progress.percent)
                progress?.phase == PhotoProgressCodec.PHASE_UPLOAD ->
                    stringResource(R.string.backup_queue_item_uploading_pct, progress.percent)
                progress?.phase == PhotoProgressCodec.PHASE_COMMIT ->
                    stringResource(R.string.backup_queue_item_committing)
                else -> stringResource(R.string.backup_queue_item_uploading)
            }
            Triple(uploadingLabel, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        }
        "SUCCESS" -> Triple(stringResource(R.string.backup_queue_item_done), MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
        "FAILED" -> Triple(stringResource(R.string.backup_queue_item_failed), MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        else -> Triple(stringResource(R.string.backup_queue_item_pending), MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant)
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

private fun formatFileSize(size: Long): String {
    if (size <= 0) return "0 B"
    val kb = size / 1024.0
    if (kb < 1024) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format("%.2f GB", gb)
}
