package app.acloudroid.qwq.feature.photos.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.ui.design.AppBottomSheet
import app.acloudroid.qwq.ui.design.AppPrimaryButton
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.design.AppTextActionButton

internal data class OcrWordToken(
    val index: Int,
    val text: String,
    val lineIndex: Int,
    val isAsciiWord: Boolean
)

/**
 * Splits OCR output into tactile word/character chips suitable for continuous swipe selection:
 * - Consecutive ASCII alphanumeric/symbol tokens (e.g. `Qualcomm`, `SM8850`, `ARMv9-A`) stay intact.
 * - CJK characters split per character so any arbitrary Chinese/Japanese/Korean phrase can be swiped cleanly.
 */
internal fun tokenizeOcrText(raw: String): List<OcrWordToken> {
    val result = mutableListOf<OcrWordToken>()
    var idx = 0
    val lines = raw.replace("\r\n", "\n").split('\n')
    lines.forEachIndexed { lineIdx, line ->
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return@forEachIndexed
        var i = 0
        while (i < trimmed.length) {
            val ch = trimmed[i]
            if (ch.isWhitespace()) {
                i++
                continue
            }
            if (isAsciiTokenChar(ch)) {
                val start = i
                i++
                while (i < trimmed.length && isAsciiTokenChar(trimmed[i])) {
                    i++
                }
                result += OcrWordToken(
                    index = idx++,
                    text = trimmed.substring(start, i),
                    lineIndex = lineIdx,
                    isAsciiWord = true
                )
            } else {
                result += OcrWordToken(
                    index = idx++,
                    text = ch.toString(),
                    lineIndex = lineIdx,
                    isAsciiWord = false
                )
                i++
            }
        }
    }
    return result
}

private fun isAsciiTokenChar(ch: Char): Boolean =
    ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '_' || ch == '-' || ch == '.' || ch == '/' || ch == ':' || ch == '+' || ch == '@'

internal fun joinSelectedOcrTokens(
    tokens: List<OcrWordToken>,
    selectedIndices: Set<Int>
): String {
    val picked = tokens.filter { it.index in selectedIndices }
    if (picked.isEmpty()) return ""
    val sb = StringBuilder()
    var prev: OcrWordToken? = null
    for (tok in picked) {
        if (prev != null) {
            if (tok.lineIndex != prev.lineIndex) {
                sb.append('\n')
            } else if (prev.isAsciiWord && tok.isAsciiWord) {
                sb.append(' ')
            } else if (tok.index != prev.index + 1 && (prev.isAsciiWord || tok.isAsciiWord)) {
                sb.append(' ')
            }
        }
        sb.append(tok.text)
        prev = tok
    }
    return sb.toString()
}

private enum class OcrSelectionMode {
    SWIPE_CHIPS,
    FREE_TEXT
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OcrWordSelectSheet(
    text: String,
    isRefining: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val maxBodyHeight = LocalConfiguration.current.screenHeightDp.dp * 0.56f
    val tokens = remember(text) { tokenizeOcrText(text) }
    var selectedIndices by remember(text) { mutableStateOf(emptySet<Int>()) }
    var mode by remember { mutableStateOf(OcrSelectionMode.SWIPE_CHIPS) }
    val tokenRects = remember(text) { mutableStateMapOf<Int, Rect>() }
    val currentSelected by rememberUpdatedState(selectedIndices)
    val dragInflatePx = with(density) { 6.dp.toPx() }

    fun copyToClipboard(content: String) {
        if (content.isBlank()) return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("OCR", content))
        Toast.makeText(context, context.getString(R.string.photos_info_ocr_copied), Toast.LENGTH_SHORT).show()
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.photos_info_ocr_title),
        skipPartiallyExpanded = true
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Mode switch + optional HD OCR spinner
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModePill(
                        label = stringResource(R.string.photos_info_ocr_mode_swipe),
                        selected = mode == OcrSelectionMode.SWIPE_CHIPS,
                        onClick = { mode = OcrSelectionMode.SWIPE_CHIPS }
                    )
                    ModePill(
                        label = stringResource(R.string.photos_info_ocr_mode_free),
                        selected = mode == OcrSelectionMode.FREE_TEXT,
                        onClick = { mode = OcrSelectionMode.FREE_TEXT }
                    )
                }
                if (isRefining) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = stringResource(R.string.photos_info_ocr_refining),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (mode == OcrSelectionMode.SWIPE_CHIPS && selectedIndices.isNotEmpty()) {
                    AppTextActionButton(
                        text = stringResource(R.string.photos_search_clear_history),
                        onClick = { selectedIndices = emptySet() }
                    )
                }
            }

            // Content area
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 140.dp, max = maxBodyHeight)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    if (mode == OcrSelectionMode.FREE_TEXT) {
                        SelectionContainer {
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 24.sp),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    } else {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(tokens) {
                                    fun findHit(pos: Offset, inflate: Float): Int? {
                                        for ((idx, rect) in tokenRects) {
                                            if (rect.inflate(inflate).contains(pos)) return idx
                                        }
                                        return null
                                    }

                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val startIdx = findHit(down.position, dragInflatePx) ?: return@awaitEachGesture
                                        val baseSelected = currentSelected
                                        val dragSelectValue = startIdx !in baseSelected
                                        var movedBeyondSlop = false
                                        var totalDrag = Offset.Zero
                                        var lastHit = startIdx

                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id }
                                                ?: event.changes.firstOrNull()
                                                ?: break
                                            if (!change.pressed) {
                                                if (!movedBeyondSlop) {
                                                    selectedIndices = if (dragSelectValue) {
                                                        baseSelected + startIdx
                                                    } else {
                                                        baseSelected - startIdx
                                                    }
                                                }
                                                break
                                            }
                                            val delta = change.positionChange()
                                            if (!movedBeyondSlop) {
                                                totalDrag += delta
                                                if (totalDrag.getDistance() >= viewConfiguration.touchSlop) {
                                                    movedBeyondSlop = true
                                                    selectedIndices = if (dragSelectValue) {
                                                        baseSelected + startIdx
                                                    } else {
                                                        baseSelected - startIdx
                                                    }
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            }
                                            if (movedBeyondSlop) {
                                                change.consume()
                                                val hit = findHit(change.position, dragInflatePx)
                                                if (hit != null && hit != lastHit) {
                                                    lastHit = hit
                                                    val range = minOf(startIdx, hit)..maxOf(startIdx, hit)
                                                    selectedIndices = if (dragSelectValue) {
                                                        baseSelected + range
                                                    } else {
                                                        baseSelected - range.toSet()
                                                    }
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            }
                                        }
                                    }
                                },
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (tok in tokens) {
                                val isSelected = tok.index in selectedIndices
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    border = if (isSelected) null else BorderStroke(
                                        0.75.dp,
                                        MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    modifier = Modifier.onGloballyPositioned { coords ->
                                        tokenRects[tok.index] = coords.boundsInParent()
                                    }
                                ) {
                                    Text(
                                        text = tok.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom action bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (mode == OcrSelectionMode.SWIPE_CHIPS && selectedIndices.isNotEmpty()) {
                    AppSecondaryButton(
                        onClick = { copyToClipboard(text) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.photos_info_ocr_copy_all))
                    }
                    AppPrimaryButton(
                        onClick = {
                            copyToClipboard(joinSelectedOcrTokens(tokens, selectedIndices))
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.photos_info_ocr_copy_selected))
                    }
                } else {
                    AppPrimaryButton(
                        onClick = {
                            copyToClipboard(text)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.photos_info_ocr_copy_all))
                    }
                }
            }
        }
    }
}

@Composable
private fun ModePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
        }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}
