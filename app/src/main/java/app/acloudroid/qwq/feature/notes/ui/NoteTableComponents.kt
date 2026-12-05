package app.acloudroid.qwq.feature.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.notes.data.NoteAttachmentEntity
import app.acloudroid.qwq.feature.notes.data.NoteTableCellModel
import app.acloudroid.qwq.feature.notes.data.NoteTableModel
import app.acloudroid.qwq.feature.notes.data.NotesJsonParser
import app.acloudroid.qwq.ui.design.AppActionTooltip
import app.acloudroid.qwq.ui.design.AppGroupedCard
import kotlinx.coroutines.delay

/**
 * Resolves a [NoteTableModel] from structured `tableJson`, falling back gracefully to legacy
 * `tablePreviewLinesJson` / `summary` for pre-N3 rows not yet refreshed from CloudKit.
 */
internal fun resolveAttachmentTableModel(attachment: NoteAttachmentEntity): NoteTableModel? {
    NotesJsonParser.parseTableJson(attachment.tableJson)?.let { return it }
    val previewLines = NotesJsonParser.parseTablePreviewLinesJson(attachment.tablePreviewLinesJson)
        .ifEmpty {
            attachment.summary.lines().map { it.trim() }.filter { it.isNotEmpty() }
        }
    if (previewLines.isEmpty()) return null
    val parsedRows = previewLines.map { line ->
        line.split('|').map { cell -> NoteTableCellModel(plainText = cell.trim()) }
    }
    return NoteTableModel(rows = parsedRows)
}

@Composable
internal fun NativeTableCard(
    attachment: NoteAttachmentEntity,
    isEditing: Boolean,
    canEdit: Boolean,
    onTableCommit: ((attachmentId: String, updated: NoteTableModel) -> Unit)? = null,
    onRequestEnterEdit: (() -> Unit)? = null,
    onOpenWebFallback: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val parsed = remember(attachment.recordName, attachment.tableJson, attachment.tablePreviewLinesJson, attachment.summary) {
        resolveAttachmentTableModel(attachment)
    }

    var draftTable by remember(attachment.recordName, attachment.tableJson) {
        mutableStateOf(parsed ?: NoteTableModel.empty(2, 2))
    }
    var hasLocalPendingChanges by remember(attachment.recordName) { mutableStateOf(false) }
    var activeRow by remember(attachment.recordName) { mutableIntStateOf(0) }
    var activeCol by remember(attachment.recordName) { mutableIntStateOf(0) }

    // Sync server refresh when no local pending edit is in flight.
    LaunchedEffect(parsed) {
        if (!hasLocalPendingChanges && parsed != null) {
            draftTable = parsed
        }
    }

    // Debounced auto-save when editing table cells.
    LaunchedEffect(draftTable, hasLocalPendingChanges, isEditing) {
        if (isEditing && hasLocalPendingChanges && onTableCommit != null) {
            delay(750)
            hasLocalPendingChanges = false
            onTableCommit(attachment.recordName, draftTable)
        }
    }

    val accent = noteAccentColor()
    val textColor = noteTextColor()
    val secondaryColor = noteSecondaryTextColor()
    val outline = noteOutlineColor()
    val cardBg = noteCardBackgroundColor()

    fun commitImmediate(next: NoteTableModel) {
        draftTable = next
        activeRow = activeRow.coerceIn(0, (next.rowCount - 1).coerceAtLeast(0))
        activeCol = activeCol.coerceIn(0, (next.colCount - 1).coerceAtLeast(0))
        hasLocalPendingChanges = false
        onTableCommit?.invoke(attachment.recordName, next)
    }

    val tableToRender = if (isEditing) draftTable else (parsed ?: draftTable)
    val layoutDir = if (tableToRender.isRightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr

    AppGroupedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.TableChart,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = attachment.fallbackTitle.ifBlank { stringResource(R.string.notes_table_card_title) },
                        color = textColor,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (tableToRender.rowCount > 0 && tableToRender.colCount > 0) {
                        Text(
                            text = "${tableToRender.rowCount}×${tableToRender.colCount}",
                            color = secondaryColor,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }

                if (!isEditing && canEdit && onRequestEnterEdit != null) {
                    Text(
                        text = stringResource(R.string.notes_table_edit),
                        color = accent,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onRequestEnterEdit)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                } else if (!canEdit) {
                    Text(
                        text = stringResource(R.string.notes_open_in_web),
                        color = accent,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenWebFallback)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            if (isEditing && canEdit && onTableCommit != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TableMiniActionChip(
                        icon = Icons.Default.Add,
                        label = stringResource(R.string.notes_table_add_row),
                        accent = accent,
                        textColor = textColor,
                        outline = outline,
                        onClick = { commitImmediate(draftTable.withAddedRow(activeRow + 1)) },
                    )
                    TableMiniActionChip(
                        icon = Icons.Default.Remove,
                        label = stringResource(R.string.notes_table_del_row),
                        accent = accent,
                        textColor = textColor,
                        outline = outline,
                        enabled = draftTable.rowCount > 1,
                        onClick = { commitImmediate(draftTable.withRemovedRow(activeRow)) },
                    )
                    TableMiniActionChip(
                        icon = Icons.Default.Add,
                        label = stringResource(R.string.notes_table_add_col),
                        accent = accent,
                        textColor = textColor,
                        outline = outline,
                        onClick = { commitImmediate(draftTable.withAddedColumn(activeCol + 1)) },
                    )
                    TableMiniActionChip(
                        icon = Icons.Default.Remove,
                        label = stringResource(R.string.notes_table_del_col),
                        accent = accent,
                        textColor = textColor,
                        outline = outline,
                        enabled = draftTable.colCount > 1,
                        onClick = { commitImmediate(draftTable.withRemovedColumn(activeCol)) },
                    )
                }
            }

            if (tableToRender.rowCount == 0 || tableToRender.colCount == 0) {
                Text(
                    text = stringResource(R.string.notes_table_web_hint),
                    color = secondaryColor,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
                    val colCount = tableToRender.colCount.coerceAtLeast(1)
                    val cellMinWidth = if (colCount <= 2) 136.dp else 112.dp
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val dividersWidth = if (colCount > 1) (colCount - 1).dp else 0.dp
                        val targetColWidth = maxOf(
                            cellMinWidth,
                            (maxWidth - dividersWidth) / colCount,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, outline.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            Column {
                                tableToRender.rows.forEachIndexed { rIdx, rowCells ->
                                    val rowBg = when {
                                        rIdx == 0 -> accent.copy(alpha = 0.09f)
                                        rIdx % 2 == 1 -> cardBg.copy(alpha = 0.35f)
                                        else -> cardBg.copy(alpha = 0.72f)
                                    }
                                    Row(
                                        modifier = Modifier
                                            .height(IntrinsicSize.Min)
                                            .background(rowBg),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        for (cIdx in 0 until colCount) {
                                            val cell = rowCells.getOrNull(cIdx) ?: NoteTableCellModel()
                                            val isActiveCell = isEditing && rIdx == activeRow && cIdx == activeCol
                                            val cellBorderColor = if (isActiveCell) {
                                                accent.copy(alpha = 0.75f)
                                            } else {
                                                outline.copy(alpha = 0.0f)
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .width(targetColWidth)
                                                    .fillMaxHeight()
                                                    .then(
                                                        if (isActiveCell) {
                                                            Modifier.border(1.5.dp, cellBorderColor)
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                                    .then(
                                                        if (!isEditing && canEdit && onRequestEnterEdit != null) {
                                                            Modifier.clickable { onRequestEnterEdit() }
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                            ) {
                                                if (isEditing && canEdit && onTableCommit != null) {
                                                    var cellText by remember(attachment.recordName, rIdx, cIdx, cell.plainText) {
                                                        mutableStateOf(cell.plainText)
                                                    }
                                                    if (cellText.isEmpty()) {
                                                        Text(
                                                            text = " ",
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            color = secondaryColor.copy(alpha = 0.35f),
                                                        )
                                                    }
                                                    BasicTextField(
                                                        value = cellText,
                                                        onValueChange = { updatedText ->
                                                            cellText = updatedText
                                                            activeRow = rIdx
                                                            activeCol = cIdx
                                                            draftTable = draftTable.withEditedCell(rIdx, cIdx, updatedText)
                                                            hasLocalPendingChanges = true
                                                        },
                                                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                                                            color = textColor,
                                                            fontWeight = if (rIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                                        ),
                                                        cursorBrush = SolidColor(accent),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .onFocusChanged { fs ->
                                                                if (fs.isFocused) {
                                                                    activeRow = rIdx
                                                                    activeCol = cIdx
                                                                } else if (hasLocalPendingChanges) {
                                                                    hasLocalPendingChanges = false
                                                                    onTableCommit(attachment.recordName, draftTable)
                                                                }
                                                            },
                                                    )
                                                } else {
                                                    Text(
                                                        text = cell.plainText.ifBlank { " " },
                                                        color = textColor,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = if (rIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                                    )
                                                }
                                            }
                                            if (cIdx < colCount - 1) {
                                                VerticalDivider(
                                                    thickness = 1.dp,
                                                    color = outline.copy(alpha = 0.55f),
                                                    modifier = Modifier.fillMaxHeight(),
                                                )
                                            }
                                        }
                                    }
                                    if (rIdx < tableToRender.rowCount - 1) {
                                        HorizontalDivider(
                                            thickness = 1.dp,
                                            color = outline.copy(alpha = 0.55f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TableMiniActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    accent: androidx.compose.ui.graphics.Color,
    textColor: androidx.compose.ui.graphics.Color,
    outline: androidx.compose.ui.graphics.Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val cleanLabel = label.removePrefix("+ ").removePrefix("- ").trim()
    AppActionTooltip(label = label, preferAbove = true) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (enabled) accent.copy(alpha = 0.10f) else outline.copy(alpha = 0.08f),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = enabled, onClick = onClick),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (enabled) accent else textColor.copy(alpha = 0.35f),
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = cleanLabel,
                    color = if (enabled) textColor else textColor.copy(alpha = 0.35f),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}
