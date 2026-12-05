package app.acloudroid.qwq.feature.notes.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.notes.data.NoteAttachmentEntity
import app.acloudroid.qwq.feature.notes.data.NoteEntity
import app.acloudroid.qwq.feature.notes.data.NoteParagraphModel
import app.acloudroid.qwq.ui.design.AppActionTooltip
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.design.AppTextField
import kotlin.math.roundToInt

internal data class BlockLayoutRect(
    val index: Int,
    val topPx: Float,
    val heightPx: Float,
) {
    val bottomPx: Float get() = topPx + heightPx
    val centerYPx: Float get() = topPx + (heightPx * 0.5f)
}

@Stable
internal class NoteBlockDragController {
    val rects = mutableStateMapOf<Int, BlockLayoutRect>()
    var draggedIndex by mutableStateOf<Int?>(null)
        private set
    var draggedSet by mutableStateOf<Set<Int>>(emptySet())
        private set
    var pointerXInContainerPx by mutableFloatStateOf(0f)
        private set
    var pointerYInContainerPx by mutableFloatStateOf(0f)
        private set
    var containerWidthPx by mutableFloatStateOf(0f)
    var dragTranslationYPx by mutableFloatStateOf(0f)
        private set
    var targetInsertionGap by mutableIntStateOf(-1)
        private set
    var activeCursorLabel by mutableStateOf("")
        private set

    fun updateContainerWidth(widthPx: Float) {
        containerWidthPx = widthPx
    }

    fun recordBlockRect(index: Int, topPx: Float, heightPx: Float) {
        rects[index] = BlockLayoutRect(index = index, topPx = topPx, heightPx = heightPx)
    }

    fun startDrag(
        index: Int,
        selectedIndices: Set<Int>,
        startXInBlock: Float,
        startYInBlock: Float,
        label: String,
    ) {
        val rect = rects[index]
        val activeSet = if (index in selectedIndices && selectedIndices.size > 1) {
            selectedIndices
        } else {
            setOf(index)
        }
        draggedIndex = index
        draggedSet = activeSet
        dragTranslationYPx = 0f
        pointerXInContainerPx = startXInBlock.coerceAtLeast(24f)
        pointerYInContainerPx = (rect?.topPx ?: 0f) + startYInBlock
        activeCursorLabel = label
        targetInsertionGap = index
    }

    fun updateDrag(deltaX: Float, deltaY: Float, totalBlocks: Int) {
        dragTranslationYPx += deltaY
        pointerXInContainerPx = (pointerXInContainerPx + deltaX).coerceIn(20f, (containerWidthPx - 20f).coerceAtLeast(20f))
        pointerYInContainerPx += deltaY
        targetInsertionGap = computeInsertionGap(pointerYInContainerPx, totalBlocks)
    }

    fun endDrag(): Triple<Int, Set<Int>, Int>? {
        val fromIdx = draggedIndex ?: return null
        val set = draggedSet
        val gap = targetInsertionGap
        cancelDrag()
        return Triple(fromIdx, set, gap)
    }

    fun cancelDrag() {
        draggedIndex = null
        draggedSet = emptySet()
        dragTranslationYPx = 0f
        targetInsertionGap = -1
        activeCursorLabel = ""
    }

    private fun computeInsertionGap(pointerY: Float, totalBlocks: Int): Int {
        if (totalBlocks <= 0) return 0
        for (i in 0 until totalBlocks) {
            val r = rects[i] ?: continue
            if (pointerY < r.centerYPx) {
                return i
            }
        }
        return totalBlocks
    }

    fun computeDropCursorY(): Float? {
        val gap = targetInsertionGap
        if (gap < 0) return null
        val after = rects[gap]
        if (after != null) {
            return (after.topPx - 4f).coerceAtLeast(0f)
        }
        val before = rects[gap - 1]
        return before?.let { it.bottomPx + 4f }
    }
}

internal fun describeNoteBlockLabel(
    paragraph: NoteParagraphModel,
    attachmentsById: Map<String, NoteAttachmentEntity>,
): String {
    val firstAttId = paragraph.spans.firstOrNull { it.attachmentId.isNotBlank() }?.attachmentId
    val att = firstAttId?.let { attachmentsById[it] }
    if (att != null) {
        val uti = att.uti.lowercase()
        return when {
            uti == "com.apple.notes.table" -> "表格"
            uti == "com.apple.paper" || uti.contains("drawing") -> "涂鸦"
            uti.contains("audio") || uti.contains("m4a") -> "录音"
            uti.startsWith("public.jpeg") || uti.startsWith("public.png") ||
                uti.startsWith("public.heic") || uti == "public.image" -> "图片"
            else -> att.title.ifBlank { "文件" }
        }
    }
    val txt = NoteEditorDocumentHelper.editableTextOf(paragraph).trim()
    return if (txt.isEmpty()) "空白行" else txt.take(14)
}

/**
 * Floating live cursor & insertion line rendered inside the editor Column while dragging any block.
 * Tracks both the discrete insertion gap (horizontal hairline + anchor dots) and the pointer X/Y
 * follower cursor pill so the user clearly sees where the component will land.
 */
@Composable
internal fun NoteLiveDropCursorOverlay(
    dragController: NoteBlockDragController,
    accentColor: Color,
    onAccentColor: Color,
    totalBlocks: Int,
) {
    val activeIdx = dragController.draggedIndex ?: return
    val gap = dragController.targetInsertionGap
    val cursorY = dragController.computeDropCursorY() ?: return
    val density = LocalDensity.current
    val isNoOp = gap == activeIdx || gap == activeIdx + 1
    val lineColor = if (isNoOp) accentColor.copy(alpha = 0.45f) else accentColor

    val targetLabel = when {
        gap <= 0 -> stringResource(R.string.notes_drop_before_first)
        gap >= totalBlocks -> stringResource(R.string.notes_drop_after_last)
        else -> stringResource(R.string.notes_drop_at_slot, gap)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(50f)
            .offset { IntOffset(0, (cursorY - with(density) { 14.dp.toPx() }).roundToInt()) },
    ) {
        // Horizontal landing indicator bar across the full block width.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(lineColor),
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(2.5.dp)
                    .background(lineColor),
            )
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(lineColor),
            )
        }

        // Pointer-tracking floating cursor bead + landing tooltip.
        val pointerX = dragController.pointerXInContainerPx
        val pillWidthPx = with(density) { 156.dp.toPx() }
        val maxX = (dragController.containerWidthPx - pillWidthPx).coerceAtLeast(16f)
        val clampedX = (pointerX - pillWidthPx * 0.4f).coerceIn(16f, maxX)

        Surface(
            shape = RoundedCornerShape(100),
            color = lineColor,
            shadowElevation = 6.dp,
            modifier = Modifier
                .offset { IntOffset(clampedX.roundToInt(), with(density) { (-20).dp.roundToPx() }) },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(onAccentColor),
                )
                Text(
                    text = "${dragController.activeCursorLabel} · $targetLabel",
                    color = onAccentColor,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun DraggableSelectableBlockContainer(
    index: Int,
    totalBlocks: Int,
    selectionMode: Boolean,
    isSelected: Boolean,
    dragController: NoteBlockDragController,
    blockLabel: String,
    accentColor: Color,
    outlineColor: Color,
    onToggleSelect: () -> Unit,
    onCommitDrag: (fromIndex: Int, selected: Set<Int>, toGap: Int) -> Unit,
    modifier: Modifier = Modifier,
    selectedSet: Set<Int> = emptySet(),
    showGrip: Boolean = true,
    content: @Composable () -> Unit,
) {
    val isDraggingThis = dragController.draggedIndex == index || index in dragController.draggedSet
    val blockTopY = remember { mutableFloatStateOf(0f) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                blockTopY.floatValue = coords.positionInParent().y
                dragController.recordBlockRect(
                    index = index,
                    topPx = coords.positionInParent().y,
                    heightPx = coords.size.height.toFloat(),
                )
            }
            .zIndex(if (isDraggingThis) 30f else 0f)
            .graphicsLayer {
                if (isDraggingThis) {
                    translationY = dragController.dragTranslationYPx
                    scaleX = 1.015f
                    scaleY = 1.015f
                }
            }
            .alpha(if (isDraggingThis) 0.86f else 1f)
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (isSelected) {
                    Modifier
                        .background(accentColor.copy(alpha = 0.09f))
                        .border(1.2.dp, accentColor.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                } else if (isDraggingThis) {
                    Modifier
                        .background(noteCardBackgroundColor().copy(alpha = 0.92f))
                        .border(1.5.dp, accentColor, RoundedCornerShape(10.dp))
                } else {
                    Modifier
                }
            )
            .padding(vertical = 2.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectionMode) {
            Icon(
                imageVector = if (isSelected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                contentDescription = null,
                tint = if (isSelected) accentColor else outlineColor,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleSelect)
                    .padding(4.dp),
            )
        }

        if (showGrip) {
            AppActionTooltip(label = stringResource(R.string.notes_drag_reorder_hint), preferAbove = true) {
                Box(
                    modifier = Modifier
                        .size(width = 24.dp, height = 30.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onToggleSelect() }
                        .pointerInput(index, totalBlocks, selectedSet) {
                            detectDragGestures(
                                onDragStart = { startOffset ->
                                    dragController.startDrag(
                                        index = index,
                                        selectedIndices = selectedSet,
                                        startXInBlock = startOffset.x + 12f,
                                        startYInBlock = startOffset.y,
                                        label = blockLabel,
                                    )
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    dragController.updateDrag(dragAmount.x, dragAmount.y, totalBlocks)
                                },
                                onDragEnd = {
                                    dragController.endDrag()?.let { (fromIdx, set, gap) ->
                                        onCommitDrag(fromIdx, set, gap)
                                    }
                                },
                                onDragCancel = {
                                    dragController.cancelDrag()
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.DragIndicator,
                        contentDescription = stringResource(R.string.notes_drag_reorder_hint),
                        tint = if (isSelected || isDraggingThis) accentColor else noteSecondaryTextColor().copy(alpha = 0.55f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

@Composable
internal fun BlockSelectionActionBar(
    selectedCount: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    isTransferring: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveToNote: () -> Unit,
    onCopyToNote: () -> Unit,
    onDeleteSelected: () -> Unit,
    onClearSelection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = selectedCount > 0,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        val accent = noteAccentColor()
        val textColor = noteTextColor()
        val secondary = noteSecondaryTextColor()
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 4.dp,
            shadowElevation = 6.dp,
            border = BorderStroke(1.dp, noteOutlineColor().copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.notes_blocks_selected_count, selectedCount),
                    color = accent,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                BlockBarActionChip(
                    icon = Icons.Default.ArrowUpward,
                    label = stringResource(R.string.notes_block_move_up),
                    enabled = canMoveUp && !isTransferring,
                    tint = textColor,
                    onClick = onMoveUp,
                )
                BlockBarActionChip(
                    icon = Icons.Default.ArrowDownward,
                    label = stringResource(R.string.notes_block_move_down),
                    enabled = canMoveDown && !isTransferring,
                    tint = textColor,
                    onClick = onMoveDown,
                )
                BlockBarActionChip(
                    icon = Icons.AutoMirrored.Filled.DriveFileMove,
                    label = stringResource(R.string.notes_block_move_to_note),
                    enabled = !isTransferring,
                    tint = accent,
                    onClick = onMoveToNote,
                )
                BlockBarActionChip(
                    icon = Icons.Default.ContentCopy,
                    label = stringResource(R.string.notes_block_copy_to_note),
                    enabled = !isTransferring,
                    tint = accent,
                    onClick = onCopyToNote,
                )
                BlockBarActionChip(
                    icon = Icons.Default.DeleteOutline,
                    label = stringResource(R.string.notes_delete_selected),
                    enabled = !isTransferring,
                    tint = MaterialTheme.colorScheme.error,
                    onClick = onDeleteSelected,
                )
                AppActionTooltip(label = stringResource(R.string.action_close), preferAbove = true) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = secondary,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onClearSelection)
                            .padding(5.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun BlockBarActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = tint.copy(alpha = if (enabled) 0.12f else 0.05f),
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (enabled) tint else tint.copy(alpha = 0.35f),
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                color = if (enabled) tint else tint.copy(alpha = 0.35f),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
internal fun TransferBlocksTargetDialog(
    isMove: Boolean,
    selectedCount: Int,
    candidateNotes: List<NoteEntity>,
    onSelectExistingNote: (NoteEntity) -> Unit,
    onCreateNewNoteAndTransfer: () -> Unit,
    onDismiss: () -> Unit,
) {
    var filterQuery by remember { mutableStateOf("") }
    val filteredNotes = remember(candidateNotes, filterQuery) {
        val q = filterQuery.trim()
        if (q.isEmpty()) candidateNotes else candidateNotes.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.snippet.contains(q, ignoreCase = true) ||
                it.plainText.contains(q, ignoreCase = true)
        }
    }
    val accent = noteAccentColor()

    AppAlertDialog(
        show = true,
        onDismissRequest = onDismiss,
        title = stringResource(
            if (isMove) R.string.notes_transfer_move_title else R.string.notes_transfer_copy_title,
            selectedCount,
        ),
        dismissText = stringResource(R.string.action_cancel),
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                placeholder = stringResource(R.string.notes_search_placeholder),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = accent.copy(alpha = 0.12f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onCreateNewNoteAndTransfer),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.notes_transfer_to_new_note),
                        color = accent,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp),
            ) {
                items(filteredNotes, key = { it.recordName }) { candidate ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectExistingNote(candidate) }
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = candidate.title.ifBlank { stringResource(R.string.notes_untitled) },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val sub = candidate.snippet.ifBlank { candidate.plainText }
                        if (sub.isNotBlank()) {
                            Text(
                                text = sub,
                                color = noteSecondaryTextColor(),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    HorizontalDivider(color = noteOutlineColor().copy(alpha = 0.25f))
                }
            }
        }
    }
}
