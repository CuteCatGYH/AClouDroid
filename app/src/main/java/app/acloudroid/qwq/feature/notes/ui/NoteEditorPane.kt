package app.acloudroid.qwq.feature.notes.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.filled.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.notes.data.NoteAttachmentEntity
import app.acloudroid.qwq.feature.notes.data.NoteDocumentModel
import app.acloudroid.qwq.feature.notes.data.NoteMediaEntity
import app.acloudroid.qwq.feature.notes.data.NoteParagraphModel
import app.acloudroid.qwq.feature.notes.data.NoteParagraphStyles
import app.acloudroid.qwq.feature.notes.data.NoteTableModel
import app.acloudroid.qwq.ui.design.AppActionTooltip
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppTextField
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.io.File

@Stable
class NoteEditorController {
    var currentParagraph by mutableStateOf(NoteParagraphModel())
        internal set
    var activeFormats by mutableStateOf<Set<InlineFormatKind>>(emptySet())
        internal set
    var showStylePalette by mutableStateOf(false)
        internal set
    var isUploadingAttachment by mutableStateOf(false)
        internal set
    var selectionMode by mutableStateOf(false)
        internal set

    internal var onToggleStylePalette: () -> Unit = {}
    internal var onSelectParagraphStyle: (Int) -> Unit = {}
    internal var onToggleInlineFormat: (InlineFormatKind) -> Unit = {}
    internal var onToggleQuote: () -> Unit = {}
    internal var onAdjustIndent: (Int) -> Unit = {}
    internal var onOpenHashtag: () -> Unit = {}
    internal var onPickImage: () -> Unit = {}
    internal var onPickFile: () -> Unit = {}
    internal var onInsertTable: () -> Unit = {}
    internal var onToggleSelectionMode: () -> Unit = {}

    fun toggleStylePalette() = onToggleStylePalette()
    fun selectParagraphStyle(style: Int) = onSelectParagraphStyle(style)
    fun toggleInlineFormat(kind: InlineFormatKind) = onToggleInlineFormat(kind)
    fun toggleQuote() = onToggleQuote()
    fun adjustIndent(delta: Int) = onAdjustIndent(delta)
    fun openHashtag() = onOpenHashtag()
    fun pickImage() = onPickImage()
    fun pickFile() = onPickFile()
    fun insertTable() = onInsertTable()
    fun toggleSelectionMode() = onToggleSelectionMode()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NoteEditorPane(
    bundle: SelectedNoteBundle,
    document: NoteDocumentModel,
    writeState: NotesWriteUiState,
    cachedMediaPaths: Map<String, String>,
    failedMediaKeys: Set<String>,
    audioPlayerState: NoteAudioPlayerState,
    onDocumentChange: (NoteDocumentModel) -> Unit,
    onAttachUri: (Uri) -> Unit,
    onAddHashtag: (String, Int) -> Unit,
    onRequestMediaDownload: (NoteMediaEntity, String, Boolean) -> Unit,
    onRequestPreviewDownload: (NoteAttachmentEntity, Boolean, Boolean) -> Unit,
    onToggleAudio: (NoteMediaEntity, String, String, Long) -> Unit,
    onSeekAudio: (Long) -> Unit,
    onOpenImageLightbox: (File, String) -> Unit,
    onOpenWebFallback: () -> Unit,
    modifier: Modifier = Modifier,
    scrollModifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    showBottomToolbar: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
    externalController: NoteEditorController? = null,
    openStylePaletteInitially: Boolean = false,
    historyRevision: Int = 0,
    onRichTextChange: ((NoteDocumentModel, Boolean, Boolean) -> Unit)? = null,
    onInsertTable: ((afterParagraphIndex: Int) -> Unit)? = null,
    onSaveTable: ((attachmentId: String, updated: NoteTableModel) -> Unit)? = null,
    onRequestTransferBlocks: ((paragraphIndices: Set<Int>, move: Boolean) -> Unit)? = null,
    isTransferring: Boolean = false,
) {
    val editableDoc = remember(document) { NoteEditorDocumentHelper.ensureEditableDocument(document) }
    val paragraphs = editableDoc.paragraphs
    val emitChange: (NoteDocumentModel, Boolean, Boolean) -> Unit = { nextDoc, isComposing, allowCoalesce ->
        val handler = onRichTextChange
        if (handler != null) {
            handler(nextDoc, isComposing, allowCoalesce)
        } else {
            onDocumentChange(nextDoc)
        }
    }
    val accent = noteAccentColor()
    val textColor = noteTextColor()
    val secondaryColor = noteSecondaryTextColor()
    val cardBg = noteCardBackgroundColor()
    val outline = noteOutlineColor()
    val isDark = isSystemInDarkTheme()

    var focusedParagraphIndex by remember(bundle.note.recordName) { mutableIntStateOf(0) }
    var pendingFocusIndex by remember(bundle.note.recordName) { mutableStateOf<Int?>(null) }
    var showStylePalette by remember(bundle.note.recordName) { mutableStateOf(openStylePaletteInitially) }
    var showHashtagDialog by remember(bundle.note.recordName) { mutableStateOf(false) }
    var hashtagDraft by remember { mutableStateOf("") }
    var selectionMode by remember(bundle.note.recordName) { mutableStateOf(false) }
    var selectedIndices by remember(bundle.note.recordName) { mutableStateOf<Set<Int>>(emptySet()) }
    LaunchedEffect(paragraphs.size) {
        selectedIndices = selectedIndices.filter { it in paragraphs.indices }.toSet()
    }
    val dragController = remember(bundle.note.recordName) { NoteBlockDragController() }

    val commitBlockDrag: (Int, Set<Int>, Int) -> Unit = { fromIdx, dragSet, toGap ->
        val movingSet = if (dragSet.isNotEmpty()) dragSet else setOf(fromIdx)
        val nextDoc = if (movingSet.size > 1) {
            NoteEditorDocumentHelper.moveBlocks(editableDoc, movingSet, toGap)
        } else {
            NoteEditorDocumentHelper.moveBlock(editableDoc, fromIdx, toGap)
        }
        if (nextDoc != editableDoc) {
            emitChange(nextDoc, false, false)
        }
    }
    val toggleSelectIndex: (Int) -> Unit = { idx ->
        val next = selectedIndices.toMutableSet()
        if (!next.add(idx)) next.remove(idx)
        selectedIndices = next
        if (next.isNotEmpty() && !selectionMode) {
            selectionMode = true
        }
    }

    val selections = remember(bundle.note.recordName) { mutableStateMapOf<Int, TextRange>() }
    val compositions = remember(bundle.note.recordName) { mutableStateMapOf<Int, TextRange?>() }
    val focusRequesters = remember(bundle.note.recordName) { mutableMapOf<Int, FocusRequester>() }

    var lastSeenHistoryRevision by remember(bundle.note.recordName) { mutableIntStateOf(historyRevision) }
    if (historyRevision != lastSeenHistoryRevision) {
        lastSeenHistoryRevision = historyRevision
        compositions.clear()
        selectedIndices = emptySet()
        selectionMode = false
        val lastIdx = (paragraphs.lastIndex).coerceAtLeast(0)
        focusedParagraphIndex = focusedParagraphIndex.coerceIn(0, lastIdx)
        paragraphs.forEachIndexed { idx, p ->
            val len = NoteEditorDocumentHelper.editableTextOf(p).length
            val cur = selections[idx]
            selections[idx] = if (cur == null) {
                TextRange(len)
            } else {
                TextRange(cur.start.coerceIn(0, len), cur.end.coerceIn(0, len))
            }
        }
        pendingFocusIndex = focusedParagraphIndex
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                onAttachUri(uri)
            }
        },
    )
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            if (uri != null) {
                onAttachUri(uri)
            }
        },
    )

    if (showHashtagDialog) {
        AppAlertDialog(
            show = true,
            onDismissRequest = { showHashtagDialog = false },
            title = stringResource(R.string.notes_add_hashtag),
            confirmText = stringResource(R.string.notes_done),
            confirmEnabled = hashtagDraft.trim().trimStart('#').isNotBlank(),
            onConfirm = {
                val clean = hashtagDraft.trim()
                showHashtagDialog = false
                hashtagDraft = ""
                if (clean.isNotBlank()) {
                    onAddHashtag(clean, focusedParagraphIndex.coerceIn(0, (paragraphs.lastIndex).coerceAtLeast(0)))
                }
            },
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = {
                showHashtagDialog = false
                hashtagDraft = ""
            },
            useFilledConfirmInMaterial = true,
        ) {
            AppTextField(
                value = hashtagDraft,
                onValueChange = { hashtagDraft = it },
                placeholder = stringResource(R.string.notes_hashtag_hint),
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding(),
    ) {
        val layoutDir = LocalLayoutDirection.current
        val density = LocalDensity.current
        var scrollViewportHeightPx by remember { mutableFloatStateOf(0f) }
        val topPaddingPx = with(density) { contentPadding.calculateTopPadding().toPx() }

        // Edge auto-scroll while dragging any block near the top or bottom viewport boundary.
        LaunchedEffect(dragController.draggedIndex) {
            if (dragController.draggedIndex == null) return@LaunchedEffect
            while (isActive && dragController.draggedIndex != null) {
                val ptrInViewport = topPaddingPx + dragController.pointerYInContainerPx - scrollState.value
                val edgeZone = with(density) { 64.dp.toPx() }
                val step = when {
                    ptrInViewport < edgeZone && scrollState.value > 0 -> -18f
                    scrollViewportHeightPx > 0f &&
                        ptrInViewport > scrollViewportHeightPx - edgeZone &&
                        scrollState.value < scrollState.maxValue -> 18f
                    else -> 0f
                }
                if (step != 0f) {
                    val consumed = scrollState.scrollBy(step)
                    if (consumed != 0f) {
                        dragController.updateDrag(0f, consumed, paragraphs.size)
                    }
                }
                delay(16L)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .onSizeChanged { scrollViewportHeightPx = it.height.toFloat() }
                .then(scrollModifier)
                .verticalScroll(scrollState)
                .padding(
                    start = contentPadding.calculateStartPadding(layoutDir),
                    end = contentPadding.calculateEndPadding(layoutDir),
                    top = contentPadding.calculateTopPadding(),
                    bottom = contentPadding.calculateBottomPadding(),
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { dragController.updateContainerWidth(it.width.toFloat()) },
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val numberCounters = mutableMapOf<Int, Int>()
                    paragraphs.forEachIndexed { index, paragraph ->
                        if (paragraph.styleType == NoteParagraphStyles.NUMBER_LIST) {
                            val nextNum = (numberCounters[paragraph.indent] ?: 0) + 1
                            numberCounters[paragraph.indent] = nextNum
                            numberCounters.keys.filter { it > paragraph.indent }.forEach { numberCounters.remove(it) }
                        } else {
                            numberCounters.clear()
                        }
                        val numberIndex = if (paragraph.styleType == NoteParagraphStyles.NUMBER_LIST) {
                            numberCounters[paragraph.indent] ?: 1
                        } else {
                            0
                        }

                        val editableText = NoteEditorDocumentHelper.editableTextOf(paragraph)
                        val attachmentSpans = NoteEditorDocumentHelper.nonEditableAttachmentSpans(paragraph)
                        val blockAttachments = attachmentSpans.mapNotNull { sp ->
                            bundle.attachmentsById[sp.attachmentId]
                        }
                        val inlineHashtags = attachmentSpans.mapNotNull { sp ->
                            bundle.inlineById[sp.attachmentId]
                        }
                        val blockLabel = remember(paragraph, bundle.attachmentsById) {
                            describeNoteBlockLabel(paragraph, bundle.attachmentsById)
                        }

                        val requester = focusRequesters.getOrPut(index) { FocusRequester() }
                        if (pendingFocusIndex == index) {
                            LaunchedEffect(index, paragraphs.size) {
                                runCatching { requester.requestFocus() }
                                pendingFocusIndex = null
                            }
                        }

                        DraggableSelectableBlockContainer(
                            index = index,
                            totalBlocks = paragraphs.size,
                            selectionMode = selectionMode,
                            isSelected = index in selectedIndices,
                            dragController = dragController,
                            blockLabel = blockLabel,
                            accentColor = accent,
                            outlineColor = outline,
                            onToggleSelect = { toggleSelectIndex(index) },
                            onCommitDrag = commitBlockDrag,
                            selectedSet = selectedIndices,
                            showGrip = true,
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                val shouldShowTextInput = editableText.isNotEmpty() || blockAttachments.isEmpty()
                                if (shouldShowTextInput) {
                                    val rawSel = selections[index] ?: TextRange(editableText.length)
                                    val safeSel = TextRange(
                                        rawSel.start.coerceIn(0, editableText.length),
                                        rawSel.end.coerceIn(0, editableText.length),
                                    )
                                    val rawComp = compositions[index]
                                    val safeComp = rawComp?.let {
                                        val s = it.start.coerceIn(0, editableText.length)
                                        val e = it.end.coerceIn(0, editableText.length)
                                        if (s == e) null else TextRange(s, e)
                                    }
                                    val fieldValue = TextFieldValue(
                                        annotatedString = buildEditableParagraphAnnotatedString(
                                            paragraph = paragraph,
                                            textColor = if (paragraph.styleType == NoteParagraphStyles.CHECKLIST && paragraph.todoDone) {
                                                secondaryColor.copy(alpha = 0.72f)
                                            } else {
                                                textColor
                                            },
                                            todoDone = paragraph.styleType == NoteParagraphStyles.CHECKLIST && paragraph.todoDone,
                                        ),
                                        selection = safeSel,
                                        composition = safeComp,
                                    )

                                    EditorParagraphRow(
                                        paragraph = paragraph,
                                        numberIndex = numberIndex,
                                        fieldValue = fieldValue,
                                        focusRequester = requester,
                                        placeholder = when {
                                            index == 0 && paragraph.styleType == NoteParagraphStyles.TITLE ->
                                                stringResource(R.string.notes_title_placeholder)
                                            paragraphs.size == 1 && editableText.isEmpty() ->
                                                stringResource(R.string.notes_body_placeholder)
                                            else -> ""
                                        },
                                        accentColor = accent,
                                        textColor = textColor,
                                        secondaryColor = secondaryColor,
                                        surfaceTint = cardBg,
                                        onFocused = { focusedParagraphIndex = index },
                                        onToggleTodo = {
                                            emitChange(NoteEditorDocumentHelper.toggleTodoDone(editableDoc, index), false, false)
                                        },
                                        onValueChange = { nextTv ->
                                            selections[index] = nextTv.selection
                                            compositions[index] = nextTv.composition
                                            if (nextTv.text != editableText) {
                                                val (nextDoc, targetFocus) = NoteEditorDocumentHelper.applyTextChangeAndMaybeSplit(
                                                    doc = editableDoc,
                                                    paragraphIndex = index,
                                                    newText = nextTv.text,
                                                )
                                                if (targetFocus != index) {
                                                    compositions.remove(index)
                                                    selections[targetFocus] = TextRange.Zero
                                                    focusedParagraphIndex = targetFocus
                                                    pendingFocusIndex = targetFocus
                                                    emitChange(nextDoc, false, false)
                                                } else {
                                                    emitChange(nextDoc, nextTv.composition != null, true)
                                                }
                                            }
                                        },
                                        onBackspaceOnEmpty = {
                                            val (nextDoc, targetFocus) = NoteEditorDocumentHelper.handleBackspaceOnEmptyParagraph(
                                                doc = editableDoc,
                                                paragraphIndex = index,
                                            )
                                            if (nextDoc != editableDoc) {
                                                val prevText = nextDoc.paragraphs.getOrNull(targetFocus)?.let {
                                                    NoteEditorDocumentHelper.editableTextOf(it)
                                                }.orEmpty()
                                                selections[targetFocus] = TextRange(prevText.length)
                                                focusedParagraphIndex = targetFocus
                                                pendingFocusIndex = targetFocus
                                                emitChange(nextDoc, false, false)
                                            }
                                        },
                                    )
                                }

                                if (inlineHashtags.isNotEmpty()) {
                                    FlowRow(
                                        modifier = Modifier.padding(start = (paragraph.indent.coerceIn(0, 6) * 20).dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        inlineHashtags.forEach { tag ->
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(100))
                                                    .background(accent.copy(alpha = 0.14f))
                                                    .border(1.dp, outline.copy(alpha = 0.4f), RoundedCornerShape(100))
                                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Text(
                                                    text = tag.altText.ifBlank { "#${tag.tokenContentIdentifier}" },
                                                    color = accent,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium,
                                                )
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = stringResource(R.string.notes_remove_attachment),
                                                    tint = accent,
                                                    modifier = Modifier
                                                        .size(14.dp)
                                                        .clickable {
                                                            emitChange(
                                                                NoteEditorDocumentHelper.removeInlineOrAttachmentSpan(
                                                                    doc = editableDoc,
                                                                    paragraphIndex = index,
                                                                    attachmentId = tag.recordName,
                                                                ),
                                                                false,
                                                                false,
                                                            )
                                                        },
                                                )
                                            }
                                        }
                                    }
                                }

                                for (att in blockAttachments) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .pointerInput(index, paragraphs.size, selectedIndices, blockLabel) {
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = { startOffset ->
                                                        dragController.startDrag(
                                                            index = index,
                                                            selectedIndices = selectedIndices,
                                                            startXInBlock = startOffset.x,
                                                            startYInBlock = startOffset.y,
                                                            label = blockLabel,
                                                        )
                                                    },
                                                    onDrag = { change, dragAmount ->
                                                        change.consume()
                                                        dragController.updateDrag(dragAmount.x, dragAmount.y, paragraphs.size)
                                                    },
                                                    onDragEnd = {
                                                        dragController.endDrag()?.let { (fromIdx, set, gap) ->
                                                            commitBlockDrag(fromIdx, set, gap)
                                                        }
                                                    },
                                                    onDragCancel = {
                                                        dragController.cancelDrag()
                                                    },
                                                )
                                            },
                                    ) {
                                        NoteAttachmentBlock(
                                            attachment = att,
                                            attachmentsByNote = bundle.attachments,
                                            mediaById = bundle.mediaById,
                                            cachedMediaPaths = cachedMediaPaths,
                                            failedMediaKeys = failedMediaKeys,
                                            audioPlayerState = audioPlayerState,
                                            darkMode = isDark,
                                            onRequestMediaDownload = onRequestMediaDownload,
                                            onRequestPreviewDownload = onRequestPreviewDownload,
                                            onToggleAudio = onToggleAudio,
                                            onSeekAudio = onSeekAudio,
                                            onOpenImageLightbox = onOpenImageLightbox,
                                            onOpenWebFallback = onOpenWebFallback,
                                            isEditingTable = att.uti == "com.apple.notes.table",
                                            canEditTable = onSaveTable != null,
                                            onTableCommit = onSaveTable,
                                        )
                                        if (att.uti != "com.apple.paper") {
                                            AppActionTooltip(
                                                label = stringResource(R.string.notes_remove_attachment),
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(8.dp),
                                            ) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                                    shadowElevation = 2.dp,
                                                    modifier = Modifier
                                                        .size(28.dp)
                                                        .clip(CircleShape)
                                                        .clickable {
                                                            emitChange(
                                                                NoteEditorDocumentHelper.removeInlineOrAttachmentSpan(
                                                                    doc = editableDoc,
                                                                    paragraphIndex = index,
                                                                    attachmentId = att.recordName,
                                                                ),
                                                                false,
                                                                false,
                                                            )
                                                        },
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = Icons.Default.Close,
                                                            contentDescription = stringResource(R.string.notes_remove_attachment),
                                                            tint = secondaryColor,
                                                            modifier = Modifier.size(16.dp),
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

                NoteLiveDropCursorOverlay(
                    dragController = dragController,
                    accentColor = accent,
                    onAccentColor = noteOnAccentColor(),
                    totalBlocks = paragraphs.size,
                )
            }

            // Tapping trailing whitespace appends or focuses a bottom body line cleanly.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clickable {
                        val (ensuredDoc, idx) = NoteEditorDocumentHelper.ensureTrailingTextParagraph(editableDoc)
                        focusedParagraphIndex = idx
                        pendingFocusIndex = idx
                        if (ensuredDoc != editableDoc) {
                            emitChange(ensuredDoc, false, false)
                        } else {
                            runCatching { focusRequesters[idx]?.requestFocus() }
                        }
                    },
            )
        }

        val currentIdx = focusedParagraphIndex.coerceIn(0, (paragraphs.lastIndex).coerceAtLeast(0))
        val currentParagraph = paragraphs.getOrNull(currentIdx) ?: NoteParagraphModel()
        val currentSel = selections[currentIdx] ?: TextRange.Zero
        val activeFormats = NoteEditorDocumentHelper.activeFormatsAt(
            paragraph = currentParagraph,
            selectionStart = currentSel.start,
            selectionEnd = currentSel.end,
        )

        val toggleStylePaletteAction = { showStylePalette = !showStylePalette }
        val selectParagraphStyleAction: (Int) -> Unit = { style ->
            emitChange(NoteEditorDocumentHelper.setParagraphStyle(editableDoc, currentIdx, style), false, false)
        }
        val toggleInlineFormatAction: (InlineFormatKind) -> Unit = { kind ->
            emitChange(
                NoteEditorDocumentHelper.toggleInlineFormat(
                    doc = editableDoc,
                    paragraphIndex = currentIdx,
                    selectionStart = currentSel.start,
                    selectionEnd = currentSel.end,
                    kind = kind,
                ),
                false,
                false,
            )
        }
        val toggleQuoteAction = {
            emitChange(NoteEditorDocumentHelper.toggleBlockquote(editableDoc, currentIdx), false, false)
        }
        val adjustIndentAction: (Int) -> Unit = { delta ->
            emitChange(NoteEditorDocumentHelper.adjustIndent(editableDoc, currentIdx, delta), false, false)
        }
        val openHashtagAction = { showHashtagDialog = true }
        val pickImageAction = {
            imagePickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
        val pickFileAction = {
            filePickerLauncher.launch(arrayOf("*/*"))
        }

        val insertTableAction = {
            onInsertTable?.invoke(currentIdx)
            Unit
        }
        val toggleSelectionModeAction = {
            selectionMode = !selectionMode
            if (!selectionMode) {
                selectedIndices = emptySet()
            }
        }

        externalController?.let { ctrl ->
            ctrl.currentParagraph = currentParagraph
            ctrl.activeFormats = activeFormats
            ctrl.showStylePalette = showStylePalette
            ctrl.isUploadingAttachment = writeState.isUploadingAttachment
            ctrl.selectionMode = selectionMode
            ctrl.onToggleStylePalette = toggleStylePaletteAction
            ctrl.onSelectParagraphStyle = selectParagraphStyleAction
            ctrl.onToggleInlineFormat = toggleInlineFormatAction
            ctrl.onToggleQuote = toggleQuoteAction
            ctrl.onAdjustIndent = adjustIndentAction
            ctrl.onOpenHashtag = openHashtagAction
            ctrl.onPickImage = pickImageAction
            ctrl.onPickFile = pickFileAction
            ctrl.onInsertTable = insertTableAction
            ctrl.onToggleSelectionMode = toggleSelectionModeAction
        }

        val sortedSelected = selectedIndices.filter { it in paragraphs.indices }.sorted()
        val canMoveUp = sortedSelected.isNotEmpty() && sortedSelected.first() > 0
        val canMoveDown = sortedSelected.isNotEmpty() && sortedSelected.last() < paragraphs.lastIndex
        if (selectionMode || sortedSelected.isNotEmpty()) {
            BlockSelectionActionBar(
                selectedCount = sortedSelected.size,
                canMoveUp = canMoveUp,
                canMoveDown = canMoveDown,
                isTransferring = isTransferring,
                onMoveUp = {
                    if (canMoveUp) {
                        val gap = (sortedSelected.first() - 1).coerceAtLeast(0)
                        val nextDoc = NoteEditorDocumentHelper.moveBlocks(editableDoc, selectedIndices, gap)
                        if (nextDoc != editableDoc) {
                            selectedIndices = (gap until gap + sortedSelected.size).toSet()
                            emitChange(nextDoc, false, false)
                        }
                    }
                },
                onMoveDown = {
                    if (canMoveDown) {
                        val gap = (sortedSelected.last() + 2).coerceAtMost(paragraphs.size)
                        val nextDoc = NoteEditorDocumentHelper.moveBlocks(editableDoc, selectedIndices, gap)
                        if (nextDoc != editableDoc) {
                            val startIdx = (gap - sortedSelected.size).coerceAtLeast(0)
                            selectedIndices = (startIdx until startIdx + sortedSelected.size).toSet()
                            emitChange(nextDoc, false, false)
                        }
                    }
                },
                onMoveToNote = {
                    if (sortedSelected.isNotEmpty()) {
                        onRequestTransferBlocks?.invoke(sortedSelected.toSet(), true)
                    }
                },
                onCopyToNote = {
                    if (sortedSelected.isNotEmpty()) {
                        onRequestTransferBlocks?.invoke(sortedSelected.toSet(), false)
                    }
                },
                onDeleteSelected = {
                    if (sortedSelected.isNotEmpty()) {
                        val nextDoc = NoteEditorDocumentHelper.removeParagraphIndices(editableDoc, selectedIndices)
                        selectedIndices = emptySet()
                        selectionMode = false
                        emitChange(nextDoc, false, false)
                    }
                },
                onClearSelection = {
                    selectedIndices = emptySet()
                    selectionMode = false
                },
            )
        }

        if (showBottomToolbar) {
            EditorFormattingBottomBar(
                currentParagraph = currentParagraph,
                activeFormats = activeFormats,
                showStylePalette = showStylePalette,
                isUploadingAttachment = writeState.isUploadingAttachment,
                selectionMode = selectionMode,
                hasTableInsertAction = onInsertTable != null,
                accentColor = accent,
                onToggleStylePalette = toggleStylePaletteAction,
                onSelectParagraphStyle = selectParagraphStyleAction,
                onToggleInlineFormat = toggleInlineFormatAction,
                onToggleQuote = toggleQuoteAction,
                onAdjustIndent = adjustIndentAction,
                onOpenHashtag = openHashtagAction,
                onPickImage = pickImageAction,
                onPickFile = pickFileAction,
                onInsertTable = insertTableAction,
                onToggleSelectionMode = toggleSelectionModeAction,
            )
        }
    }
}

@Composable
private fun EditorParagraphRow(
    paragraph: NoteParagraphModel,
    numberIndex: Int,
    fieldValue: TextFieldValue,
    focusRequester: FocusRequester,
    placeholder: String,
    accentColor: Color,
    textColor: Color,
    secondaryColor: Color,
    surfaceTint: Color,
    onFocused: () -> Unit,
    onToggleTodo: () -> Unit,
    onValueChange: (TextFieldValue) -> Unit,
    onBackspaceOnEmpty: () -> Unit,
) {
    val indentPadding = (paragraph.indent.coerceIn(0, 6) * 20).dp
    val baseStyle = when (paragraph.styleType) {
        NoteParagraphStyles.TITLE -> MaterialTheme.typography.headlineMedium.copy(
            fontWeight = FontWeight.Bold,
            fontSize = 25.sp,
            lineHeight = 32.sp,
            color = textColor,
        )
        NoteParagraphStyles.HEADING -> MaterialTheme.typography.titleLarge.copy(
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            lineHeight = 27.sp,
            color = textColor,
        )
        NoteParagraphStyles.SUBHEADING -> MaterialTheme.typography.titleMedium.copy(
            fontWeight = FontWeight.SemiBold,
            fontSize = 17.sp,
            lineHeight = 24.sp,
            color = textColor,
        )
        NoteParagraphStyles.MONOSPACE -> MaterialTheme.typography.bodyMedium.copy(
            fontFamily = FontFamily.Monospace,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            color = textColor,
        )
        else -> MaterialTheme.typography.bodyLarge.copy(
            fontSize = 16.sp,
            lineHeight = 24.sp,
            color = textColor,
        )
    }

    val rowModifier = Modifier
        .fillMaxWidth()
        .padding(start = indentPadding)
        .let { m ->
            when {
                paragraph.styleType == NoteParagraphStyles.MONOSPACE -> m
                    .clip(RoundedCornerShape(8.dp))
                    .background(surfaceTint)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                paragraph.blockquote -> m
                    .clip(RoundedCornerShape(6.dp))
                    .background(surfaceTint.copy(alpha = 0.65f))
                    .padding(end = 10.dp, top = 4.dp, bottom = 4.dp)
                else -> m
            }
        }

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.Top,
    ) {
        if (paragraph.blockquote) {
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(accentColor)
            )
            Spacer(modifier = Modifier.width(10.dp))
        }

        when (paragraph.styleType) {
            NoteParagraphStyles.CHECKLIST -> {
                Box(
                    modifier = Modifier
                        .clickable(onClick = onToggleTodo)
                        .padding(top = 1.dp, end = 6.dp)
                        .size(26.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(if (paragraph.todoDone) accentColor else Color.Transparent)
                            .border(
                                width = 1.6.dp,
                                color = if (paragraph.todoDone) accentColor else secondaryColor.copy(alpha = 0.6f),
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (paragraph.todoDone) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = noteOnAccentColor(),
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }
            }
            NoteParagraphStyles.BULLET_LIST -> {
                Text(
                    text = "•",
                    color = textColor,
                    style = baseStyle,
                    modifier = Modifier.padding(end = 10.dp),
                )
            }
            NoteParagraphStyles.DASH_LIST -> {
                Text(
                    text = "—",
                    color = secondaryColor,
                    style = baseStyle,
                    modifier = Modifier.padding(end = 10.dp),
                )
            }
            NoteParagraphStyles.NUMBER_LIST -> {
                Text(
                    text = "$numberIndex.",
                    color = secondaryColor,
                    style = baseStyle.copy(fontWeight = FontWeight.Medium),
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            if (fieldValue.text.isEmpty() && placeholder.isNotEmpty()) {
                Text(
                    text = placeholder,
                    style = baseStyle.copy(color = secondaryColor.copy(alpha = 0.45f)),
                )
            }
            BasicTextField(
                value = fieldValue,
                onValueChange = onValueChange,
                textStyle = baseStyle,
                cursorBrush = SolidColor(accentColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { if (it.isFocused) onFocused() }
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown &&
                            ev.key == Key.Backspace &&
                            fieldValue.text.isEmpty()
                        ) {
                            onBackspaceOnEmpty()
                            true
                        } else {
                            false
                        }
                    },
            )
        }
    }
}

private fun buildEditableParagraphAnnotatedString(
    paragraph: NoteParagraphModel,
    textColor: Color,
    todoDone: Boolean,
): AnnotatedString = buildAnnotatedString {
    for (span in paragraph.spans) {
        if (span.attachmentId.isNotBlank() || span.text.isEmpty()) continue
        val decoration = when {
            span.underline && (span.strikethrough || todoDone) ->
                TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
            span.underline -> TextDecoration.Underline
            span.strikethrough || todoDone -> TextDecoration.LineThrough
            else -> TextDecoration.None
        }
        val bg = if (span.highlight > 0) Color(0xFFFFD60A).copy(alpha = 0.30f) else Color.Unspecified
        pushStyle(
            SpanStyle(
                color = textColor,
                fontWeight = if (span.bold) FontWeight.Bold else null,
                fontStyle = if (span.italic) FontStyle.Italic else null,
                textDecoration = decoration,
                background = bg,
            )
        )
        append(span.text)
        pop()
    }
}

@Composable
internal fun NoteFormatPalettePanel(
    currentParagraph: NoteParagraphModel,
    activeFormats: Set<InlineFormatKind>,
    accentColor: Color,
    onSelectParagraphStyle: (Int) -> Unit,
    onToggleInlineFormat: (InlineFormatKind) -> Unit,
    onToggleQuote: () -> Unit,
    onAdjustIndent: (Int) -> Unit,
    modifier: Modifier = Modifier,
    tooltipPreferAbove: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val styles = listOf(
                NoteParagraphStyles.TITLE to stringResource(R.string.notes_style_title),
                NoteParagraphStyles.HEADING to stringResource(R.string.notes_style_heading),
                NoteParagraphStyles.SUBHEADING to stringResource(R.string.notes_style_subheading),
                NoteParagraphStyles.BODY to stringResource(R.string.notes_style_body),
                NoteParagraphStyles.MONOSPACE to stringResource(R.string.notes_style_monospace),
            )
            styles.forEach { (styleCode, label) ->
                val selected = currentParagraph.styleType == styleCode
                ToolbarChip(
                    label = label,
                    selected = selected,
                    accentColor = accentColor,
                    onClick = { onSelectParagraphStyle(styleCode) },
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolbarIconButton(
                icon = Icons.Default.FormatBold,
                contentDescription = stringResource(R.string.notes_format_bold),
                selected = InlineFormatKind.BOLD in activeFormats,
                accentColor = accentColor,
                tooltipPreferAbove = tooltipPreferAbove,
                onClick = { onToggleInlineFormat(InlineFormatKind.BOLD) },
            )
            ToolbarIconButton(
                icon = Icons.Default.FormatItalic,
                contentDescription = stringResource(R.string.notes_format_italic),
                selected = InlineFormatKind.ITALIC in activeFormats,
                accentColor = accentColor,
                tooltipPreferAbove = tooltipPreferAbove,
                onClick = { onToggleInlineFormat(InlineFormatKind.ITALIC) },
            )
            ToolbarIconButton(
                icon = Icons.Default.FormatUnderlined,
                contentDescription = stringResource(R.string.notes_format_underline),
                selected = InlineFormatKind.UNDERLINE in activeFormats,
                accentColor = accentColor,
                tooltipPreferAbove = tooltipPreferAbove,
                onClick = { onToggleInlineFormat(InlineFormatKind.UNDERLINE) },
            )
            ToolbarIconButton(
                icon = Icons.Default.FormatStrikethrough,
                contentDescription = stringResource(R.string.notes_format_strike),
                selected = InlineFormatKind.STRIKETHROUGH in activeFormats,
                accentColor = accentColor,
                tooltipPreferAbove = tooltipPreferAbove,
                onClick = { onToggleInlineFormat(InlineFormatKind.STRIKETHROUGH) },
            )
            ToolbarIconButton(
                icon = Icons.Default.Highlight,
                contentDescription = stringResource(R.string.notes_format_highlight),
                selected = InlineFormatKind.HIGHLIGHT in activeFormats,
                accentColor = accentColor,
                tooltipPreferAbove = tooltipPreferAbove,
                onClick = { onToggleInlineFormat(InlineFormatKind.HIGHLIGHT) },
            )
            ToolbarIconButton(
                icon = Icons.Default.FormatQuote,
                contentDescription = stringResource(R.string.notes_style_quote),
                selected = currentParagraph.blockquote,
                accentColor = accentColor,
                tooltipPreferAbove = tooltipPreferAbove,
                onClick = onToggleQuote,
            )
            ToolbarIconButton(
                icon = Icons.AutoMirrored.Filled.FormatIndentDecrease,
                contentDescription = stringResource(R.string.notes_indent_decrease),
                selected = false,
                accentColor = accentColor,
                tooltipPreferAbove = tooltipPreferAbove,
                onClick = { onAdjustIndent(-1) },
            )
            ToolbarIconButton(
                icon = Icons.AutoMirrored.Filled.FormatIndentIncrease,
                contentDescription = stringResource(R.string.notes_indent_increase),
                selected = false,
                accentColor = accentColor,
                tooltipPreferAbove = tooltipPreferAbove,
                onClick = { onAdjustIndent(+1) },
            )
        }
    }
}

@Composable
private fun EditorFormattingBottomBar(
    currentParagraph: NoteParagraphModel,
    activeFormats: Set<InlineFormatKind>,
    showStylePalette: Boolean,
    isUploadingAttachment: Boolean,
    selectionMode: Boolean,
    hasTableInsertAction: Boolean,
    accentColor: Color,
    onToggleStylePalette: () -> Unit,
    onSelectParagraphStyle: (Int) -> Unit,
    onToggleInlineFormat: (InlineFormatKind) -> Unit,
    onToggleQuote: () -> Unit,
    onAdjustIndent: (Int) -> Unit,
    onOpenHashtag: () -> Unit,
    onPickImage: () -> Unit,
    onPickFile: () -> Unit,
    onInsertTable: () -> Unit,
    onToggleSelectionMode: () -> Unit,
) {
    Surface(
        color = noteCardBackgroundColor(),
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = noteOutlineColor().copy(alpha = 0.35f))
            if (showStylePalette) {
                NoteFormatPalettePanel(
                    currentParagraph = currentParagraph,
                    activeFormats = activeFormats,
                    accentColor = accentColor,
                    onSelectParagraphStyle = onSelectParagraphStyle,
                    onToggleInlineFormat = onToggleInlineFormat,
                    onToggleQuote = onToggleQuote,
                    onAdjustIndent = onAdjustIndent,
                    tooltipPreferAbove = true,
                )
                HorizontalDivider(color = noteOutlineColor().copy(alpha = 0.25f))
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolbarChip(
                    label = "Aa",
                    selected = showStylePalette,
                    accentColor = accentColor,
                    tooltip = stringResource(R.string.notes_format_aa),
                    tooltipPreferAbove = true,
                    onClick = onToggleStylePalette,
                )
                ToolbarIconButton(
                    icon = Icons.Default.CheckCircleOutline,
                    contentDescription = stringResource(R.string.notes_style_checklist),
                    selected = currentParagraph.styleType == NoteParagraphStyles.CHECKLIST,
                    accentColor = accentColor,
                    tooltipPreferAbove = true,
                    onClick = { onSelectParagraphStyle(NoteParagraphStyles.CHECKLIST) },
                )
                ToolbarIconButton(
                    icon = Icons.AutoMirrored.Filled.FormatListBulleted,
                    contentDescription = stringResource(R.string.notes_style_bullet),
                    selected = currentParagraph.styleType == NoteParagraphStyles.BULLET_LIST,
                    accentColor = accentColor,
                    tooltipPreferAbove = true,
                    onClick = { onSelectParagraphStyle(NoteParagraphStyles.BULLET_LIST) },
                )
                ToolbarChip(
                    label = "—",
                    selected = currentParagraph.styleType == NoteParagraphStyles.DASH_LIST,
                    accentColor = accentColor,
                    tooltip = stringResource(R.string.notes_style_dash),
                    tooltipPreferAbove = true,
                    onClick = { onSelectParagraphStyle(NoteParagraphStyles.DASH_LIST) },
                )
                ToolbarIconButton(
                    icon = Icons.Default.FormatListNumbered,
                    contentDescription = stringResource(R.string.notes_style_number),
                    selected = currentParagraph.styleType == NoteParagraphStyles.NUMBER_LIST,
                    accentColor = accentColor,
                    tooltipPreferAbove = true,
                    onClick = { onSelectParagraphStyle(NoteParagraphStyles.NUMBER_LIST) },
                )
                ToolbarIconButton(
                    icon = Icons.Default.Tag,
                    contentDescription = stringResource(R.string.notes_add_hashtag),
                    selected = false,
                    accentColor = accentColor,
                    tooltipPreferAbove = true,
                    onClick = onOpenHashtag,
                )
                ToolbarIconButton(
                    icon = Icons.Default.Image,
                    contentDescription = stringResource(R.string.notes_add_photo),
                    selected = false,
                    accentColor = accentColor,
                    enabled = !isUploadingAttachment,
                    tooltipPreferAbove = true,
                    onClick = onPickImage,
                )
                ToolbarIconButton(
                    icon = Icons.Default.AttachFile,
                    contentDescription = stringResource(R.string.notes_add_file),
                    selected = false,
                    accentColor = accentColor,
                    enabled = !isUploadingAttachment,
                    tooltipPreferAbove = true,
                    onClick = onPickFile,
                )
                if (hasTableInsertAction) {
                    ToolbarIconButton(
                        icon = Icons.Default.TableChart,
                        contentDescription = stringResource(R.string.notes_add_table),
                        selected = false,
                        accentColor = accentColor,
                        enabled = !isUploadingAttachment,
                        tooltipPreferAbove = true,
                        onClick = onInsertTable,
                    )
                }
                ToolbarIconButton(
                    icon = Icons.Default.DragIndicator,
                    contentDescription = stringResource(R.string.notes_organize_blocks),
                    selected = selectionMode,
                    accentColor = accentColor,
                    tooltipPreferAbove = true,
                    onClick = onToggleSelectionMode,
                )
                if (isUploadingAttachment) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AppCircularProgressIndicator(modifier = Modifier.size(16.dp))
                        Text(
                            text = stringResource(R.string.notes_uploading_attachment),
                            style = MaterialTheme.typography.labelSmall,
                            color = noteSecondaryTextColor(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolbarChip(
    label: String,
    selected: Boolean,
    accentColor: Color,
    tooltip: String? = null,
    tooltipPreferAbove: Boolean = false,
    onClick: () -> Unit,
) {
    AppActionTooltip(label = tooltip, preferAbove = tooltipPreferAbove) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (selected) accentColor.copy(alpha = 0.2f) else Color.Transparent,
            border = BorderStroke(
                width = 1.dp,
                color = if (selected) accentColor else noteOutlineColor().copy(alpha = 0.45f),
            ),
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onClick),
        ) {
            Text(
                text = label,
                color = if (selected) accentColor else noteTextColor(),
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun ToolbarIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    selected: Boolean,
    accentColor: Color,
    enabled: Boolean = true,
    tooltipPreferAbove: Boolean = false,
    onClick: () -> Unit,
) {
    AppActionTooltip(label = contentDescription, preferAbove = tooltipPreferAbove) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (selected) accentColor.copy(alpha = 0.2f) else Color.Transparent,
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = enabled, onClick = onClick),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = when {
                        !enabled -> noteSecondaryTextColor().copy(alpha = 0.38f)
                        selected -> accentColor
                        else -> noteTextColor()
                    },
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
