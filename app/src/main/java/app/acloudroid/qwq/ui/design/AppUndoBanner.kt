package app.acloudroid.qwq.ui.design

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Represents a transient bottom Undo banner shown after a delete/remove action.
 *
 * Supports both:
 * - Immediate soft-delete + cloud restore (`onCommit = null`, `onUndo` restores remotely).
 * - Optimistic delayed-commit delete (`onCommit != null` runs when the banner times out, is
 *   dismissed, or is superseded by another event; `onUndo` cancels commit and restores immediately).
 */
data class UndoBannerEvent(
    val id: Long = System.nanoTime(),
    val message: String,
    val actionLabel: String,
    val durationMs: Long = 5_000L,
    val onUndo: () -> Unit,
    val onCommit: (() -> Unit)? = null
)

/**
 * App-scoped controller managing the single active Undo banner above the bottom navigation bar.
 */
class AppUndoBannerController(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val _current = MutableStateFlow<UndoBannerEvent?>(null)
    val current: StateFlow<UndoBannerEvent?> = _current.asStateFlow()

    private val lock = Any()
    private var dismissJob: Job? = null

    fun show(
        message: String,
        actionLabel: String,
        durationMs: Long = 5_000L,
        onUndo: () -> Unit,
        onCommit: (() -> Unit)? = null
    ) {
        val event = UndoBannerEvent(
            message = message,
            actionLabel = actionLabel,
            durationMs = durationMs,
            onUndo = onUndo,
            onCommit = onCommit
        )
        val supersededCommit: (() -> Unit)?
        synchronized(lock) {
            dismissJob?.cancel()
            dismissJob = null
            supersededCommit = _current.value?.onCommit
            _current.value = event
            dismissJob = scope.launch {
                delay(durationMs)
                commitAndClear(event.id)
            }
        }
        supersededCommit?.invoke()
    }

    fun triggerUndo(eventId: Long) {
        val undoAction: (() -> Unit)?
        synchronized(lock) {
            val cur = _current.value
            if (cur == null || cur.id != eventId) return
            dismissJob?.cancel()
            dismissJob = null
            _current.value = null
            undoAction = cur.onUndo
        }
        undoAction?.invoke()
    }

    fun dismiss(eventId: Long) {
        commitAndClear(eventId)
    }

    fun flushPending() {
        val commitAction: (() -> Unit)?
        synchronized(lock) {
            dismissJob?.cancel()
            dismissJob = null
            commitAction = _current.value?.onCommit
            _current.value = null
        }
        commitAction?.invoke()
    }

    private fun commitAndClear(eventId: Long) {
        val commitAction: (() -> Unit)?
        synchronized(lock) {
            val cur = _current.value
            if (cur == null || cur.id != eventId) return
            dismissJob?.cancel()
            dismissJob = null
            _current.value = null
            commitAction = cur.onCommit
        }
        commitAction?.invoke()
    }
}

/**
 * Gmail-style floating Undo banner anchored directly above the bottom navigation bar.
 */
@Composable
fun AppUndoBannerHost(
    controller: AppUndoBannerController,
    modifier: Modifier = Modifier
) {
    val activeEvent by controller.current.collectAsStateWithLifecycle()
    val uiStyle = LocalUiStyle.current

    val containerColor = when (uiStyle) {
        UiStyle.MIUIX -> MaterialTheme.colorScheme.inverseSurface
        UiStyle.ONE_UI -> MaterialTheme.colorScheme.inverseSurface
        UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.inverseSurface
        UiStyle.MATERIAL -> MaterialTheme.colorScheme.inverseSurface
    }
    val contentColor = MaterialTheme.colorScheme.inverseOnSurface
    val actionColor = when (uiStyle) {
        UiStyle.MIUIX -> MiuixTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.inversePrimary
    }
    val shape = when (uiStyle) {
        UiStyle.MATERIAL1 -> RoundedCornerShape(4.dp)
        UiStyle.ONE_UI -> RoundedCornerShape(18.dp)
        UiStyle.MIUIX -> RoundedCornerShape(14.dp)
        UiStyle.MATERIAL -> RoundedCornerShape(12.dp)
    }

    AnimatedVisibility(
        visible = activeEvent != null,
        enter = slideInVertically(
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f),
            initialOffsetY = { it / 2 }
        ) + fadeIn(animationSpec = tween(durationMillis = 180)),
        exit = slideOutVertically(
            animationSpec = tween(durationMillis = 160),
            targetOffsetY = { it / 2 }
        ) + fadeOut(animationSpec = tween(durationMillis = 140)),
        modifier = modifier
    ) {
        activeEvent?.let { event ->
            var dragOffsetX by remember(event.id) { mutableFloatStateOf(0f) }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
            ) {
                Surface(
                    shape = shape,
                    color = containerColor,
                    contentColor = contentColor,
                    shadowElevation = 6.dp,
                    tonalElevation = 3.dp,
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .offset { IntOffset(dragOffsetX.roundToInt(), 0) }
                        .pointerInput(event.id) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (abs(dragOffsetX) > 120f) {
                                        controller.dismiss(event.id)
                                    } else {
                                        dragOffsetX = 0f
                                    }
                                },
                                onDragCancel = { dragOffsetX = 0f },
                                onHorizontalDrag = { _, dragAmount ->
                                    dragOffsetX += dragAmount
                                }
                            )
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
                    ) {
                        Text(
                            text = event.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = contentColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { controller.triggerUndo(event.id) }) {
                            Text(
                                text = event.actionLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = actionColor
                            )
                        }
                    }
                }
            }
        }
    }
}
