package app.acloudroid.qwq.feature.notes.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.notes.data.NoteDocumentModel
import app.acloudroid.qwq.feature.notes.data.NoteEntity
import app.acloudroid.qwq.feature.notes.data.NoteFolderEntity
import app.acloudroid.qwq.feature.notes.data.NoteTableModel
import app.acloudroid.qwq.ui.design.AppActionTooltip
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppBottomSheet
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppFloatingActionButton
import app.acloudroid.qwq.ui.design.AppGroupDivider
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppIcons
import app.acloudroid.qwq.ui.design.AppLargeTopBar
import app.acloudroid.qwq.ui.design.AppLinearProgressIndicator
import app.acloudroid.qwq.ui.design.AppPopupMenu
import app.acloudroid.qwq.ui.design.AppPopupMenuItem
import app.acloudroid.qwq.ui.design.AppPrimaryButton
import app.acloudroid.qwq.ui.design.AppPullToRefreshBox
import app.acloudroid.qwq.ui.design.AppScaffold
import app.acloudroid.qwq.ui.design.AppSectionHeader
import app.acloudroid.qwq.ui.design.AppSmallTopBar
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.design.AppTextField
import app.acloudroid.qwq.ui.design.LocalPageBackdrop
import app.acloudroid.qwq.ui.design.appBackdropSource
import app.acloudroid.qwq.ui.design.appScreenHorizontalPadding
import app.acloudroid.qwq.ui.design.rememberAppBackdrop
import app.acloudroid.qwq.ui.design.rememberAppTopBarScrollBehavior
import app.acloudroid.qwq.ui.settings.SettingsSearchBar
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.OneUITokens
import app.acloudroid.qwq.ui.theme.UiStyle
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
fun NotesScreen(
    notesViewModel: NotesViewModel,
    windowSizeClass: WindowSizeClass?,
    contentPadding: PaddingValues = PaddingValues(),
    onDetailOpenChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uiStyle = LocalUiStyle.current

    val folders by notesViewModel.folders.collectAsStateWithLifecycle()
    val folderFilter by notesViewModel.folderFilter.collectAsStateWithLifecycle()
    val searchQuery by notesViewModel.searchQuery.collectAsStateWithLifecycle()
    val notes by notesViewModel.notes.collectAsStateWithLifecycle()
    val selectedNoteId by notesViewModel.selectedNoteId.collectAsStateWithLifecycle()
    val selectedBundle by notesViewModel.selectedNoteBundle.collectAsStateWithLifecycle()
    val syncState by notesViewModel.syncState.collectAsStateWithLifecycle()
    val allActiveCount by notesViewModel.allActiveCount.collectAsStateWithLifecycle()
    val sharedNotesCount by notesViewModel.sharedNotesCount.collectAsStateWithLifecycle()
    val trashCount by notesViewModel.trashCount.collectAsStateWithLifecycle()
    val folderCounts by notesViewModel.folderCounts.collectAsStateWithLifecycle()
    val cachedMediaPaths by notesViewModel.cachedMediaPaths.collectAsStateWithLifecycle()
    val failedMediaKeys by notesViewModel.failedMediaKeys.collectAsStateWithLifecycle()
    val audioPlayerState by notesViewModel.audioPlayerState.collectAsStateWithLifecycle()
    val writeState by notesViewModel.writeState.collectAsStateWithLifecycle()
    val isEditing by notesViewModel.isEditing.collectAsStateWithLifecycle()
    val draftDocument by notesViewModel.draftDocument.collectAsStateWithLifecycle()
    val canUndo by notesViewModel.canUndo.collectAsStateWithLifecycle()
    val canRedo by notesViewModel.canRedo.collectAsStateWithLifecycle()
    val editorHistoryRevision by notesViewModel.editorHistoryRevision.collectAsStateWithLifecycle()
    val unlockState by notesViewModel.unlockState.collectAsStateWithLifecycle()
    val transferCandidates by notesViewModel.transferCandidates.collectAsStateWithLifecycle()
    val isTransferring by notesViewModel.isTransferring.collectAsStateWithLifecycle()

    var transferRequest by remember { mutableStateOf<Pair<Set<Int>, Boolean>?>(null) }

    var showWebDialog by rememberSaveable { mutableStateOf(false) }
    var webDialogSubtitle by rememberSaveable { mutableStateOf("") }
    var lightboxTarget by remember { mutableStateOf<Pair<File, String>?>(null) }

    var showCreateFolderDialog by rememberSaveable { mutableStateOf(false) }
    var createFolderTitleDraft by rememberSaveable { mutableStateOf("") }
    var folderToRename by remember { mutableStateOf<NoteFolderEntity?>(null) }
    var renameFolderTitleDraft by remember { mutableStateOf("") }
    var folderToDelete by remember { mutableStateOf<NoteFolderEntity?>(null) }
    var moveFolderNoteTarget by remember { mutableStateOf<NoteEntity?>(null) }
    var permanentDeleteNoteTarget by remember { mutableStateOf<NoteEntity?>(null) }
    var shareSheetTarget by remember { mutableStateOf<NoteEntity?>(null) }

    // Clear pure-memory unlocked locked-note content when app enters background (not rotation/fold).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP &&
                (context as? Activity)?.isChangingConfigurations != true
            ) {
                notesViewModel.lockNoteSession(null)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val widthClass = windowSizeClass?.widthSizeClass ?: when {
        screenWidthDp < 600 -> WindowWidthSizeClass.Compact
        screenWidthDp < 840 -> WindowWidthSizeClass.Medium
        else -> WindowWidthSizeClass.Expanded
    }
    val isCompact = widthClass == WindowWidthSizeClass.Compact

    LaunchedEffect(Unit) {
        notesViewModel.onNotesTabEntered()
    }

    // Tell AppShell whether phone-mode full-screen detail view is covering the tab bar.
    val compactDetailOpen = isCompact && !selectedNoteId.isNullOrBlank()
    LaunchedEffect(compactDetailOpen) {
        onDetailOpenChange(compactDetailOpen)
    }
    DisposableEffect(Unit) {
        onDispose {
            onDetailOpenChange(false)
        }
    }

    if (showWebDialog) {
        NotesWebFallbackDialog(
            isChinaMainland = notesViewModel.isChinaMainland,
            subtitle = webDialogSubtitle,
            onDismiss = {
                showWebDialog = false
                notesViewModel.refresh(forceFull = false)
            }
        )
    }

    lightboxTarget?.let { (file, title) ->
        NotesImageLightboxDialog(
            imageFile = file,
            title = title,
            onShare = {
                runCatching {
                    val mime = when {
                        file.extension.equals("png", ignoreCase = true) -> "image/png"
                        file.extension.equals("heic", ignoreCase = true) -> "image/heic"
                        else -> "image/*"
                    }
                    context.startActivity(notesViewModel.buildShareFileIntent(context, file, mime))
                }
            },
            onDismiss = { lightboxTarget = null },
        )
    }

    val openWebFallback: (String) -> Unit = { sub ->
        webDialogSubtitle = sub
        showWebDialog = true
    }

    if (showCreateFolderDialog) {
        AppAlertDialog(
            show = true,
            onDismissRequest = { showCreateFolderDialog = false },
            title = stringResource(R.string.notes_new_folder),
            confirmText = stringResource(R.string.notes_done),
            confirmEnabled = createFolderTitleDraft.trim().isNotEmpty(),
            onConfirm = {
                val title = createFolderTitleDraft.trim()
                showCreateFolderDialog = false
                createFolderTitleDraft = ""
                if (title.isNotEmpty()) notesViewModel.createFolder(title)
            },
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = {
                showCreateFolderDialog = false
                createFolderTitleDraft = ""
            },
            useFilledConfirmInMaterial = true,
        ) {
            AppTextField(
                value = createFolderTitleDraft,
                onValueChange = { createFolderTitleDraft = it },
                placeholder = stringResource(R.string.notes_folder_name_hint),
            )
        }
    }

    folderToRename?.let { target ->
        AppAlertDialog(
            show = true,
            onDismissRequest = { folderToRename = null },
            title = stringResource(R.string.notes_rename_folder),
            confirmText = stringResource(R.string.notes_done),
            confirmEnabled = renameFolderTitleDraft.trim().isNotEmpty(),
            onConfirm = {
                val title = renameFolderTitleDraft.trim()
                folderToRename = null
                if (title.isNotEmpty()) notesViewModel.renameFolder(target.recordName, title)
            },
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = { folderToRename = null },
            useFilledConfirmInMaterial = true,
        ) {
            AppTextField(
                value = renameFolderTitleDraft,
                onValueChange = { renameFolderTitleDraft = it },
                placeholder = stringResource(R.string.notes_folder_name_hint),
            )
        }
    }

    folderToDelete?.let { target ->
        val folderTitle = resolveFolderEntityTitle(target)
        AppAlertDialog(
            show = true,
            onDismissRequest = { folderToDelete = null },
            title = stringResource(R.string.notes_delete_folder),
            summary = stringResource(R.string.notes_delete_folder_msg, folderTitle),
            confirmText = stringResource(R.string.notes_delete_folder),
            isDestructive = true,
            onConfirm = {
                folderToDelete = null
                notesViewModel.deleteFolder(target.recordName)
            },
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = { folderToDelete = null },
            useFilledConfirmInMaterial = true,
        )
    }

    permanentDeleteNoteTarget?.let { target ->
        AppAlertDialog(
            show = true,
            onDismissRequest = { permanentDeleteNoteTarget = null },
            title = stringResource(R.string.notes_delete_permanently_title),
            summary = stringResource(R.string.notes_delete_permanently_msg),
            confirmText = stringResource(R.string.notes_delete_permanently),
            isDestructive = true,
            onConfirm = {
                permanentDeleteNoteTarget = null
                notesViewModel.permanentDeleteNote(target.recordName)
            },
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = { permanentDeleteNoteTarget = null },
            useFilledConfirmInMaterial = true,
        )
    }

    shareSheetTarget?.let { initialNote ->
        val liveNote = remember(initialNote.recordName, notes) {
            notes.firstOrNull { it.recordName == initialNote.recordName } ?: initialNote
        }
        val parentFolder = remember(liveNote.folderId, folders) {
            folders.firstOrNull { it.recordName == liveNote.folderId }
        }
        val targetBundle = selectedBundle?.takeIf { it.note.recordName == liveNote.recordName }
        val fallbackSubTitle = liveNote.title.ifBlank { resolveFolderFilterName(folderFilter) }
        NotesShareBottomSheet(
            uiStyle = uiStyle,
            note = liveNote,
            parentFolder = parentFolder,
            parentFolderTitle = parentFolder?.let { resolveFolderEntityTitle(it) }.orEmpty(),
            bundle = targetBundle,
            notesViewModel = notesViewModel,
            onDismiss = { shareSheetTarget = null },
            onOpenWebShare = {
                shareSheetTarget = null
                openWebFallback(fallbackSubTitle)
            },
        )
    }

    moveFolderNoteTarget?.let { targetNote ->
        val moveTitle = stringResource(R.string.notes_move_to_folder)
        val destinationFolders = buildList {
            if (targetNote.scope != "shared" && folders.none { it.recordName == NoteFolderEntity.DEFAULT_FOLDER_ID }) {
                add(
                    NoteFolderEntity(
                        recordName = NoteFolderEntity.DEFAULT_FOLDER_ID,
                        title = stringResource(R.string.notes_default_folder),
                        folderRole = "default",
                    )
                )
            }
            addAll(
                folders.filter { folder ->
                    folder.recordName != NoteFolderEntity.TRASH_FOLDER_ID &&
                        folder.scope == targetNote.scope &&
                        folder.zoneName == targetNote.zoneName &&
                        folder.ownerRecordName == targetNote.ownerRecordName &&
                        !folder.isReadOnlyShared() &&
                        !(targetNote.scope == "shared" && folder.recordName == NoteFolderEntity.DEFAULT_FOLDER_ID)
                }
            )
        }
        AppBottomSheet(
            show = true,
            onDismissRequest = { moveFolderNoteTarget = null },
            title = moveTitle,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (uiStyle == UiStyle.MATERIAL) {
                    Text(
                        text = moveTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = noteTextColor(),
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                destinationFolders.forEach { folder ->
                    val isCurrent = targetNote.folderId == folder.recordName ||
                        (targetNote.folderId.isBlank() && folder.recordName == NoteFolderEntity.DEFAULT_FOLDER_ID)
                    val label = resolveFolderEntityTitle(folder)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isCurrent) noteAccentColor().copy(alpha = 0.14f) else noteCardBackgroundColor())
                            .clickable {
                                moveFolderNoteTarget = null
                                notesViewModel.moveNoteToFolder(targetNote.recordName, folder.recordName)
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            contentDescription = null,
                            tint = if (isCurrent) noteAccentColor() else noteSecondaryTextColor(),
                        )
                        Text(
                            text = label,
                            color = noteTextColor(),
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        if (isCurrent) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = noteAccentColor(),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    transferRequest?.let { (indices, isMove) ->
        TransferBlocksTargetDialog(
            isMove = isMove,
            selectedCount = indices.size,
            candidateNotes = transferCandidates,
            onSelectExistingNote = { target ->
                val sourceId = selectedNoteId ?: return@TransferBlocksTargetDialog
                transferRequest = null
                notesViewModel.transferBlocksToNote(
                    sourceNoteId = sourceId,
                    targetNoteId = target.recordName,
                    paragraphIndices = indices,
                    move = isMove,
                    createNewTarget = false,
                )
            },
            onCreateNewNoteAndTransfer = {
                val sourceId = selectedNoteId ?: return@TransferBlocksTargetDialog
                transferRequest = null
                notesViewModel.transferBlocksToNote(
                    sourceNoteId = sourceId,
                    targetNoteId = null,
                    paragraphIndices = indices,
                    move = isMove,
                    createNewTarget = true,
                )
            },
            onDismiss = { transferRequest = null },
        )
    }

    val folderDisplayName = resolveFolderFilterName(folderFilter)

    val onUnlockPasswordCb: (String) -> Unit = { password ->
        selectedBundle?.note?.recordName?.let { id ->
            notesViewModel.unlockNoteWithPassword(id, password)
        }
    }
    val onRelockSessionCb: () -> Unit = {
        selectedBundle?.note?.recordName?.let { id ->
            notesViewModel.lockNoteSession(id)
        }
    }
    val onInsertTableCb: (Int) -> Unit = { afterIdx ->
        selectedBundle?.note?.recordName?.let { id ->
            notesViewModel.insertNewTable(id, afterIdx)
        }
    }
    val onSaveTableCb: (String, NoteTableModel) -> Unit = { attachmentId, table ->
        selectedBundle?.note?.recordName?.let { id ->
            notesViewModel.saveTableAttachment(id, attachmentId, table)
        }
    }
    val onRequestTransferCb: (Set<Int>, Boolean) -> Unit = { indices, move ->
        val id = selectedBundle?.note?.recordName
        if (!id.isNullOrBlank() && indices.isNotEmpty()) {
            notesViewModel.loadTransferCandidates(id)
            transferRequest = indices to move
        }
    }

    if (isCompact) {
        // Phone single-pane mode: List <-> Animated Detail with Predictive Back
        Box(modifier = modifier.fillMaxSize()) {
            NotesListScaffoldPane(
                uiStyle = uiStyle,
                isWideMode = false,
                folders = folders,
                folderFilter = folderFilter,
                folderTitle = folderDisplayName,
                allActiveCount = allActiveCount,
                sharedNotesCount = sharedNotesCount,
                trashCount = trashCount,
                notes = notes,
                selectedNoteId = selectedNoteId,
                searchQuery = searchQuery,
                syncState = syncState,
                cachedMediaPaths = cachedMediaPaths,
                onSelectFolder = notesViewModel::selectFolder,
                onSearchChange = notesViewModel::setSearchQuery,
                onSelectNote = { notesViewModel.selectNote(it.recordName) },
                onCreateNote = notesViewModel::createAndEditNewNote,
                onCreateFolder = {
                    createFolderTitleDraft = ""
                    showCreateFolderDialog = true
                },
                onRenameFolder = { folder ->
                    renameFolderTitleDraft = folder.title.ifBlank { folder.recordName }
                    folderToRename = folder
                },
                onDeleteFolder = { folderToDelete = it },
                onRefresh = { notesViewModel.refresh(forceFull = false) },
                onDismissError = notesViewModel::dismissError,
                onRequestThumb = notesViewModel::ensureThumbDownloaded,
                onOpenWeb = { openWebFallback(folderDisplayName) },
                showFolderChips = true,
                extraBottomPadding = contentPadding.calculateBottomPadding(),
            )

            if (compactDetailOpen) {
                CompactNoteDetailOverlay(
                    bundle = selectedBundle,
                    folders = folders,
                    isEditing = isEditing,
                    draftDocument = draftDocument,
                    canUndo = canUndo,
                    canRedo = canRedo,
                    historyRevision = editorHistoryRevision,
                    writeState = writeState,
                    cachedMediaPaths = cachedMediaPaths,
                    failedMediaKeys = failedMediaKeys,
                    audioPlayerState = audioPlayerState,
                    onBack = {
                        notesViewModel.stopAudio()
                        notesViewModel.clearSelection()
                    },
                    onStartEdit = { notesViewModel.enterEditMode(selectedBundle) },
                    onDoneEdit = { notesViewModel.finishEditingAndSave(exitEditMode = true) },
                    onDraftChange = notesViewModel::updateDraftDocument,
                    onRichTextChange = { doc, isComposing, allowCoalesce ->
                        notesViewModel.updateDraftDocument(doc, isComposing, allowCoalesce)
                    },
                    onUndo = notesViewModel::undoEdit,
                    onRedo = notesViewModel::redoEdit,
                    onToggleChecklist = { paraIdx, done ->
                        selectedBundle?.note?.recordName?.let { id ->
                            notesViewModel.toggleChecklistItem(id, paraIdx, done)
                        }
                    },
                    onAttachUri = { uri ->
                        selectedBundle?.note?.recordName?.let { id ->
                            notesViewModel.attachUriToNote(id, uri)
                        }
                    },
                    onAddHashtag = { tag, paraIdx ->
                        selectedBundle?.note?.recordName?.let { id ->
                            notesViewModel.addHashtagToNote(id, tag, paraIdx)
                        }
                    },
                    onTogglePin = notesViewModel::togglePinNote,
                    onRequestMoveFolder = { moveFolderNoteTarget = it },
                    onTrashNote = { notesViewModel.trashNote(it.recordName) },
                    onRestoreNote = { notesViewModel.restoreNote(it.recordName) },
                    onRequestPermanentDelete = { permanentDeleteNoteTarget = it },
                    onDismissWriteError = notesViewModel::dismissWriteError,
                    onShare = { note -> shareSheetTarget = note },
                    onRequestMediaDownload = notesViewModel::ensureMediaDownloaded,
                    onRequestPreviewDownload = notesViewModel::ensureAttachmentPreviewDownloaded,
                    onToggleAudio = notesViewModel::toggleAudioPlayback,
                    onSeekAudio = notesViewModel::seekAudio,
                    onOpenImageLightbox = { file, title -> lightboxTarget = file to title },
                    onOpenWebFallback = { openWebFallback(selectedBundle?.note?.title.orEmpty()) },
                    unlockState = unlockState,
                    onUnlockWithPassword = onUnlockPasswordCb,
                    onRelockSession = onRelockSessionCb,
                    onInsertTable = onInsertTableCb,
                    onSaveTable = onSaveTableCb,
                    onRequestTransferBlocks = onRequestTransferCb,
                    isTransferring = isTransferring,
                )
            }
        }
    } else {
        // Tablet / Foldable Three-State Progressive Multi-Pane Mode (1-Col / 2-Col / 3-Col)
        NotesMultiPaneWorkspace(
            folders = folders,
            folderFilter = folderFilter,
            folderTitle = folderDisplayName,
            folderCounts = folderCounts,
            allActiveCount = allActiveCount,
            sharedNotesCount = sharedNotesCount,
            trashCount = trashCount,
            notes = notes,
            selectedNoteId = selectedNoteId,
            selectedBundle = selectedBundle,
            searchQuery = searchQuery,
            syncState = syncState,
            cachedMediaPaths = cachedMediaPaths,
            failedMediaKeys = failedMediaKeys,
            audioPlayerState = audioPlayerState,
            writeState = writeState,
            isEditing = isEditing,
            draftDocument = draftDocument,
            canUndo = canUndo,
            canRedo = canRedo,
            historyRevision = editorHistoryRevision,
            onSelectFolder = {
                notesViewModel.selectFolder(it)
                notesViewModel.clearSelection()
            },
            onSearchChange = notesViewModel::setSearchQuery,
            onSelectNote = { notesViewModel.selectNote(it.recordName) },
            onCreateNote = notesViewModel::createAndEditNewNote,
            onCreateFolder = {
                createFolderTitleDraft = ""
                showCreateFolderDialog = true
            },
            onRenameFolder = { folder ->
                renameFolderTitleDraft = folder.title.ifBlank { folder.recordName }
                folderToRename = folder
            },
            onDeleteFolder = { folderToDelete = it },
            onRefresh = { notesViewModel.refresh(forceFull = false) },
            onDismissError = notesViewModel::dismissError,
            onRequestThumb = notesViewModel::ensureThumbDownloaded,
            onOpenWeb = { openWebFallback(folderDisplayName) },
            onStartEdit = { notesViewModel.enterEditMode(selectedBundle) },
            onDoneEdit = { notesViewModel.finishEditingAndSave(exitEditMode = true) },
            onDraftChange = notesViewModel::updateDraftDocument,
            onRichTextChange = { doc, isComposing, allowCoalesce ->
                notesViewModel.updateDraftDocument(doc, isComposing, allowCoalesce)
            },
            onUndo = notesViewModel::undoEdit,
            onRedo = notesViewModel::redoEdit,
            onToggleChecklist = { paraIdx, done ->
                selectedBundle?.note?.recordName?.let { id ->
                    notesViewModel.toggleChecklistItem(id, paraIdx, done)
                }
            },
            onAttachUri = { uri ->
                selectedBundle?.note?.recordName?.let { id ->
                    notesViewModel.attachUriToNote(id, uri)
                }
            },
            onAddHashtag = { tag, paraIdx ->
                selectedBundle?.note?.recordName?.let { id ->
                    notesViewModel.addHashtagToNote(id, tag, paraIdx)
                }
            },
            onTogglePin = notesViewModel::togglePinNote,
            onRequestMoveFolder = { moveFolderNoteTarget = it },
            onTrashNote = { notesViewModel.trashNote(it.recordName) },
            onRestoreNote = { notesViewModel.restoreNote(it.recordName) },
            onRequestPermanentDelete = { permanentDeleteNoteTarget = it },
            onDismissWriteError = notesViewModel::dismissWriteError,
            onShare = { note -> shareSheetTarget = note },
            onRequestMediaDownload = notesViewModel::ensureMediaDownloaded,
            onRequestPreviewDownload = notesViewModel::ensureAttachmentPreviewDownloaded,
            onToggleAudio = notesViewModel::toggleAudioPlayback,
            onSeekAudio = notesViewModel::seekAudio,
            onOpenImageLightbox = { file, title -> lightboxTarget = file to title },
            unlockState = unlockState,
            onUnlockWithPassword = onUnlockPasswordCb,
            onRelockSession = onRelockSessionCb,
            onInsertTable = onInsertTableCb,
            onSaveTable = onSaveTableCb,
            onRequestTransferBlocks = onRequestTransferCb,
            isTransferring = isTransferring,
            modifier = modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun NotesListScaffoldPane(
    uiStyle: UiStyle,
    isWideMode: Boolean,
    folders: List<NoteFolderEntity>,
    folderFilter: NoteFolderFilter,
    folderTitle: String,
    allActiveCount: Int,
    sharedNotesCount: Int,
    trashCount: Int,
    notes: List<NoteEntity>,
    selectedNoteId: String?,
    searchQuery: String,
    syncState: NotesSyncUiState,
    cachedMediaPaths: Map<String, String>,
    onSelectFolder: (NoteFolderFilter) -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectNote: (NoteEntity) -> Unit,
    onCreateNote: () -> Unit,
    onCreateFolder: () -> Unit,
    onRenameFolder: (NoteFolderEntity) -> Unit,
    onDeleteFolder: (NoteFolderEntity) -> Unit,
    onRefresh: () -> Unit,
    onDismissError: () -> Unit,
    onRequestThumb: (NoteEntity) -> Unit,
    onOpenWeb: () -> Unit,
    showFolderChips: Boolean,
    extraBottomPadding: Dp = 0.dp,
) {
    val isOneUi = uiStyle == UiStyle.ONE_UI
    val scrollBehavior = rememberAppTopBarScrollBehavior()
    val pageBackdrop = rememberAppBackdrop()
    val blurScrollUnder = pageBackdrop.isActive
    val countText = stringResource(R.string.notes_count_format, notes.size)
    val subtitleText = if (syncState.isSyncing) stringResource(R.string.notes_syncing) else countText
    val accent = noteAccentColor()
    val fabContentColor = noteOnAccentColor()
    val selectedFolderEntity = remember(folderFilter, folders) {
        (folderFilter as? NoteFolderFilter.Folder)?.let { f ->
            folders.firstOrNull { it.recordName == f.recordName }
        }
    }
    val canCreateNote = folderFilter != NoteFolderFilter.Trash && !(selectedFolderEntity?.isReadOnlyShared() == true)

    CompositionLocalProvider(LocalPageBackdrop provides pageBackdrop) {
        AppScaffold(
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
            floatingActionButton = {
                if (canCreateNote && !isOneUi) {
                    AppFloatingActionButton(
                        onClick = onCreateNote,
                        containerColor = accent,
                        contentColor = fabContentColor,
                        tooltip = stringResource(R.string.notes_new_note),
                        tooltipPreferAbove = true,
                        modifier = Modifier.padding(bottom = extraBottomPadding),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.notes_new_note),
                        )
                    }
                }
            },
            topBar = {
                if (isWideMode || !isOneUi) {
                    AppSmallTopBar(
                        title = folderTitle,
                        subtitle = subtitleText,
                        actions = {
                            AppIconButton(
                                onClick = onRefresh,
                                enabled = !syncState.isSyncing,
                                tooltip = stringResource(R.string.notes_sync_now),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.notes_sync_now),
                                )
                            }
                            AppIconButton(
                                onClick = onOpenWeb,
                                tooltip = stringResource(R.string.notes_open_in_web),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = stringResource(R.string.notes_open_in_web),
                                )
                            }
                        },
                    )
                } else {
                    AppLargeTopBar(
                        title = folderTitle,
                        subtitle = subtitleText,
                        scrollBehavior = scrollBehavior,
                        actions = {
                            AppIconButton(
                                onClick = onRefresh,
                                enabled = !syncState.isSyncing,
                                tooltip = stringResource(R.string.notes_sync_now),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.notes_sync_now),
                                )
                            }
                            AppIconButton(
                                onClick = onOpenWeb,
                                tooltip = stringResource(R.string.notes_open_in_web),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = stringResource(R.string.notes_open_in_web),
                                )
                            }
                        },
                    )
                }
            }
        ) { innerPadding ->
            val pinnedNotes = remember(notes, folderFilter) {
                if (folderFilter == NoteFolderFilter.Trash) emptyList() else notes.filter { it.isPinned }
            }
            val regularNotes = remember(notes, folderFilter) {
                if (folderFilter == NoteFolderFilter.Trash) notes else notes.filter { !it.isPinned }
            }

            val hPad = appScreenHorizontalPadding()
            val scrollModifier = scrollBehavior.attachScrollModifier(Modifier)
            val topInset = innerPadding.calculateTopPadding()
            val bottomInset = innerPadding.calculateBottomPadding()
            val listTopPad = (if (blurScrollUnder) topInset else 0.dp) + 8.dp
            val listBottomPad = (if (blurScrollUnder) bottomInset else 0.dp) + extraBottomPadding + if (isOneUi) 84.dp else 24.dp

            Box(modifier = Modifier.fillMaxSize()) {
                AppPullToRefreshBox(
                    isRefreshing = syncState.isSyncing && notes.isNotEmpty(),
                    onRefresh = onRefresh,
                    indicatorTopOffset = if (blurScrollUnder) topInset else 0.dp,
                    modifier = Modifier
                        .fillMaxSize()
                        .appBackdropSource(pageBackdrop)
                        .then(if (blurScrollUnder) Modifier else Modifier.padding(top = topInset)),
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(scrollModifier),
                        contentPadding = PaddingValues(
                            start = hPad,
                            end = hPad,
                            top = listTopPad,
                            bottom = listBottomPad,
                        ),
                        verticalArrangement = Arrangement.spacedBy(if (isOneUi) 0.dp else 10.dp),
                    ) {
                        if (syncState.isSyncing && notes.isEmpty()) {
                            item(key = "sync_progress") {
                                AppLinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = if (isOneUi) 10.dp else 0.dp),
                                )
                            }
                        }

                        syncState.errorMessage?.let { err ->
                            item(key = "sync_error") {
                                AppGroupedCard(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = if (isOneUi) 10.dp else 0.dp),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = err,
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f),
                                        )
                                        AppTextActionButton(
                                            onClick = {
                                                onDismissError()
                                                onRefresh()
                                            },
                                            text = stringResource(R.string.notes_retry),
                                        )
                                    }
                                }
                            }
                        }

                        if (showFolderChips) {
                            item(key = "folder_chips") {
                                Box(modifier = Modifier.padding(bottom = if (isOneUi) 10.dp else 0.dp)) {
                                    NotesFolderChipRow(
                                        folders = folders,
                                        selectedFilter = folderFilter,
                                        allActiveCount = allActiveCount,
                                        sharedNotesCount = sharedNotesCount,
                                        trashCount = trashCount,
                                        onSelectFilter = onSelectFolder,
                                        onCreateFolder = onCreateFolder,
                                        onRenameFolder = onRenameFolder,
                                        onDeleteFolder = onDeleteFolder,
                                    )
                                }
                            }
                        }

                        if (!isOneUi) {
                            item(key = "search_field") {
                                AppTextField(
                                    value = searchQuery,
                                    onValueChange = onSearchChange,
                                    placeholder = stringResource(R.string.notes_search_placeholder),
                                    trailingIcon = if (searchQuery.isNotEmpty()) {
                                        {
                                            AppIconButton(onClick = { onSearchChange("") }) {
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = stringResource(R.string.action_close),
                                                )
                                            }
                                        }
                                    } else null,
                                )
                            }
                        }

                        if (notes.isEmpty() && !syncState.isSyncing) {
                            item(key = "empty_notes") {
                                NotesEmptyCard(
                                    isSearch = searchQuery.isNotBlank(),
                                    onRefresh = onRefresh,
                                )
                            }
                        }

                        if (pinnedNotes.isNotEmpty()) {
                            item(key = "pinned_header") {
                                AppSectionHeader(title = stringResource(R.string.notes_pinned_section))
                            }
                            itemsIndexed(pinnedNotes, key = { _, it -> "pin:${it.recordName}" }) { index, note ->
                                NoteSummaryCard(
                                    note = note,
                                    folders = folders,
                                    selected = selectedNoteId == note.recordName,
                                    cachedMediaPaths = cachedMediaPaths,
                                    onRequestThumb = { onRequestThumb(note) },
                                    onClick = { onSelectNote(note) },
                                    groupShape = if (isOneUi) noteGroupItemShape(index, pinnedNotes.size) else null,
                                    showBottomDivider = isOneUi && index < pinnedNotes.lastIndex,
                                )
                            }
                            if (regularNotes.isNotEmpty()) {
                                item(key = "regular_header") {
                                    AppSectionHeader(title = stringResource(R.string.notes_all_section))
                                }
                            }
                        } else if (isOneUi && regularNotes.isNotEmpty() && !showFolderChips) {
                            item(key = "oneui_top_gap") {
                                Spacer(modifier = Modifier.height(4.dp))
                            }
                        }

                        itemsIndexed(regularNotes, key = { _, it -> it.recordName }) { index, note ->
                            NoteSummaryCard(
                                note = note,
                                folders = folders,
                                selected = selectedNoteId == note.recordName,
                                cachedMediaPaths = cachedMediaPaths,
                                onRequestThumb = { onRequestThumb(note) },
                                onClick = { onSelectNote(note) },
                                groupShape = if (isOneUi) noteGroupItemShape(index, regularNotes.size) else null,
                                showBottomDivider = isOneUi && index < regularNotes.lastIndex,
                            )
                        }
                        if (notes.isNotEmpty()) {
                            item(key = "notes_list_footer_egg") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp, bottom = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    app.acloudroid.qwq.ui.easteregg.EasterEggEmptyText(
                                        defaultText = "— 共 ${notes.size} 条备忘录 —",
                                        quips = app.acloudroid.qwq.ui.easteregg.NOTES_FOOTER_QUIPS,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = noteSecondaryTextColor().copy(alpha = 0.72f),
                                    )
                                }
                            }
                        }
                    }
                }

                // One UI bottom Interaction Area: Frosted Glass Search Pill paired with + Circle FAB
                if (isOneUi) {
                    val imeBottomDp = with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp() }
                    val effectiveBottomPad = maxOf(
                        bottomInset + extraBottomPadding + 12.dp,
                        imeBottomDp + 12.dp,
                    )
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(
                                start = hPad,
                                end = hPad,
                                bottom = effectiveBottomPad,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SettingsSearchBar(
                            query = searchQuery,
                            onQueryChange = onSearchChange,
                            glassBackdrop = pageBackdrop,
                            placeholderText = stringResource(R.string.notes_search_placeholder),
                            modifier = Modifier.weight(1f),
                        )
                        if (canCreateNote) {
                            AppFloatingActionButton(
                                onClick = onCreateNote,
                                containerColor = accent,
                                contentColor = fabContentColor,
                                minSize = 48.dp,
                                useGlass = true,
                                backdrop = pageBackdrop,
                                tooltip = stringResource(R.string.notes_new_note),
                                tooltipPreferAbove = true,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = stringResource(R.string.notes_new_note),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotesFolderChipRow(
    folders: List<NoteFolderEntity>,
    selectedFilter: NoteFolderFilter,
    allActiveCount: Int,
    sharedNotesCount: Int,
    trashCount: Int,
    onSelectFilter: (NoteFolderFilter) -> Unit,
    onCreateFolder: () -> Unit,
    onRenameFolder: (NoteFolderEntity) -> Unit,
    onDeleteFolder: (NoteFolderEntity) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FolderPill(
            label = "${stringResource(R.string.notes_all_icloud)} ($allActiveCount)",
            selected = selectedFilter == NoteFolderFilter.All,
            onClick = { onSelectFilter(NoteFolderFilter.All) },
        )
        val hasSharedFolders = remember(folders) { folders.any { it.isSharedFolder() } }
        if (sharedNotesCount > 0 || hasSharedFolders) {
            FolderPill(
                label = "${stringResource(R.string.notes_shared_smart_folder)} ($sharedNotesCount)",
                selected = selectedFilter == NoteFolderFilter.Shared,
                onClick = { onSelectFilter(NoteFolderFilter.Shared) },
            )
        }
        folders.forEach { folder ->
            val label = resolveFolderEntityTitle(folder)
            val isSelected = selectedFilter is NoteFolderFilter.Folder &&
                selectedFilter.recordName == folder.recordName
            val isCustom = folder.recordName != NoteFolderEntity.DEFAULT_FOLDER_ID &&
                folder.recordName != NoteFolderEntity.TRASH_FOLDER_ID &&
                folder.folderRole != "default" && folder.folderRole != "trash"
            val canManage = isCustom && folder.scope != "shared"
            var menuExpanded by remember { mutableStateOf(false) }

            Box {
                FolderPill(
                    label = label,
                    selected = isSelected,
                    showMoreHint = canManage && isSelected,
                    onClick = {
                        if (isSelected && canManage) {
                            menuExpanded = true
                        } else {
                            onSelectFilter(NoteFolderFilter.Folder(folder.recordName, label))
                        }
                    },
                )
                if (canManage) {
                    AppPopupMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        alignEnd = false,
                        items = listOf(
                            AppPopupMenuItem(
                                label = stringResource(R.string.notes_rename_folder),
                                icon = AppIcons.edit(),
                                onClick = { onRenameFolder(folder) },
                            ),
                            AppPopupMenuItem(
                                label = stringResource(R.string.notes_delete_folder),
                                icon = AppIcons.delete(),
                                dividerBefore = true,
                                onClick = { onDeleteFolder(folder) },
                            ),
                        ),
                    )
                }
            }
        }
        FolderPill(
            label = "${stringResource(R.string.notes_recently_deleted)} ($trashCount)",
            selected = selectedFilter == NoteFolderFilter.Trash,
            onClick = { onSelectFilter(NoteFolderFilter.Trash) },
        )
        FolderPill(
            label = "+ ${stringResource(R.string.notes_new_folder)}",
            selected = false,
            onClick = onCreateFolder,
        )
    }
}

@Composable
private fun FolderPill(
    label: String,
    selected: Boolean,
    showMoreHint: Boolean = false,
    onClick: () -> Unit,
) {
    val accent = noteAccentColor()
    val isM1 = LocalUiStyle.current == UiStyle.MATERIAL1
    val pillShape = if (isM1) RoundedCornerShape(2.dp) else RoundedCornerShape(100)
    val bg = if (selected) accent.copy(alpha = 0.18f) else noteCardBackgroundColor()
    val border = if (selected) accent else noteOutlineColor().copy(alpha = 0.45f)
    val fg = if (selected) accent else noteTextColor()

    Row(
        modifier = Modifier
            .clip(pillShape)
            .background(bg)
            .border(if (isM1) 0.5.dp else 1.dp, border, pillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
        if (showMoreHint) {
            Icon(
                imageVector = AppIcons.more(),
                contentDescription = stringResource(R.string.notes_manage_folders),
                tint = fg,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

@Composable
private fun NoteSummaryCard(
    note: NoteEntity,
    folders: List<NoteFolderEntity>,
    selected: Boolean,
    cachedMediaPaths: Map<String, String>,
    onRequestThumb: () -> Unit,
    onClick: () -> Unit,
    groupShape: androidx.compose.ui.graphics.Shape? = null,
    showBottomDivider: Boolean = false,
) {
    val thumbKey = "thumb:${note.recordName}"
    val localThumb = cachedMediaPaths[thumbKey]

    LaunchedEffect(note.recordName, note.firstAttachmentThumbUrl) {
        if (note.firstAttachmentThumbUrl.isNotBlank() && localThumb == null) {
            onRequestThumb()
        }
    }

    val uiStyle = LocalUiStyle.current
    val accent = noteAccentColor()
    val parentFolder = remember(note.recordName, note.folderId, note.scope, folders) {
        if (note.scope == "shared" && note.folderId == NoteFolderEntity.DEFAULT_FOLDER_ID) {
            null
        } else {
            folders.firstOrNull { it.recordName == note.folderId }
        }
    }
    val isShared = note.isSharedNote(parentFolder)
    val shareOwner = note.effectiveShareOwner(parentFolder)
    val folderLabel = when {
        note.isTrashed -> stringResource(R.string.notes_recently_deleted)
        parentFolder != null -> resolveFolderEntityTitle(parentFolder)
        isShared -> stringResource(R.string.notes_shared_badge)
        else -> stringResource(R.string.notes_default_folder)
    }
    val cardSubLabel = if (!note.isTrashed && isShared && shareOwner.isNotBlank()) {
        "$folderLabel · ${stringResource(R.string.notes_shared_by_format, shareOwner)}"
    } else {
        folderLabel
    }

    val resolvedShape = groupShape ?: when (uiStyle) {
        UiStyle.ONE_UI -> RoundedCornerShape(OneUITokens.CardCornerRadius)
        UiStyle.MIUIX -> RoundedCornerShape(16.dp)
        UiStyle.MATERIAL -> RoundedCornerShape(14.dp)
        UiStyle.MATERIAL1 -> RoundedCornerShape(2.dp)
    }
    val containerBg = if (selected) noteSelectedContainerColor() else noteCardBackgroundColor()
    val borderStroke = when {
        selected -> BorderStroke(1.2.dp, accent.copy(alpha = 0.7f))
        uiStyle == UiStyle.MATERIAL -> BorderStroke(
            0.8.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        )
        else -> null
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(resolvedShape)
            .clickable(onClick = onClick),
        shape = resolvedShape,
        color = containerBg,
        border = borderStroke,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (note.isPinned) {
                            Icon(
                                imageVector = Icons.Default.PushPin,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        if (note.isLocked) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        if (isShared) {
                            Icon(
                                imageVector = Icons.Default.People,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = note.title.ifBlank { stringResource(R.string.notes_untitled) },
                            color = noteTextColor(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    val dateText = formatNoteTimestamp(note.modTime)
                    val bodyPreview = note.snippet.ifBlank {
                        note.plainText
                            .removePrefix(note.title)
                            .trim()
                            .lines()
                            .firstOrNull { it.isNotBlank() }
                            .orEmpty()
                    }.ifBlank {
                        stringResource(R.string.notes_no_additional_text)
                    }

                    Text(
                        text = if (dateText.isNotEmpty()) "$dateText  $bodyPreview" else bodyPreview,
                        color = noteSecondaryTextColor(),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Text(
                        text = cardSubLabel,
                        color = noteSecondaryTextColor().copy(alpha = 0.78f),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val thumbShape = if (uiStyle == UiStyle.MATERIAL1) RoundedCornerShape(2.dp) else RoundedCornerShape(10.dp)
                if (localThumb != null) {
                    AsyncImage(
                        model = File(localThumb),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(thumbShape),
                    )
                } else if (note.firstAttachmentThumbUrl.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(thumbShape)
                            .background(noteOutlineColor().copy(alpha = 0.16f)),
                    )
                }
            }
            if (showBottomDivider) {
                AppGroupDivider()
            }
        }
    }
}

@Composable
private fun CompactNoteDetailOverlay(
    bundle: SelectedNoteBundle?,
    folders: List<NoteFolderEntity>,
    isEditing: Boolean,
    draftDocument: NoteDocumentModel?,
    canUndo: Boolean,
    canRedo: Boolean,
    historyRevision: Int,
    writeState: NotesWriteUiState,
    cachedMediaPaths: Map<String, String>,
    failedMediaKeys: Set<String>,
    audioPlayerState: NoteAudioPlayerState,
    onBack: () -> Unit,
    onStartEdit: () -> Unit,
    onDoneEdit: () -> Unit,
    onDraftChange: (NoteDocumentModel) -> Unit,
    onRichTextChange: (NoteDocumentModel, Boolean, Boolean) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleChecklist: (Int, Boolean) -> Unit,
    onAttachUri: (Uri) -> Unit,
    onAddHashtag: (String, Int) -> Unit,
    onTogglePin: (NoteEntity) -> Unit,
    onRequestMoveFolder: (NoteEntity) -> Unit,
    onTrashNote: (NoteEntity) -> Unit,
    onRestoreNote: (NoteEntity) -> Unit,
    onRequestPermanentDelete: (NoteEntity) -> Unit,
    onDismissWriteError: () -> Unit,
    onShare: (NoteEntity) -> Unit,
    onRequestMediaDownload: (app.acloudroid.qwq.feature.notes.data.NoteMediaEntity, String, Boolean) -> Unit,
    onRequestPreviewDownload: (app.acloudroid.qwq.feature.notes.data.NoteAttachmentEntity, Boolean, Boolean) -> Unit,
    onToggleAudio: (app.acloudroid.qwq.feature.notes.data.NoteMediaEntity, String, String, Long) -> Unit,
    onSeekAudio: (Long) -> Unit,
    onOpenImageLightbox: (File, String) -> Unit,
    onOpenWebFallback: () -> Unit,
    unlockState: NoteUnlockUiState,
    onUnlockWithPassword: (String) -> Unit,
    onRelockSession: () -> Unit,
    onInsertTable: (afterParagraphIndex: Int) -> Unit,
    onSaveTable: (attachmentId: String, updated: NoteTableModel) -> Unit,
    onRequestTransferBlocks: (paragraphIndices: Set<Int>, move: Boolean) -> Unit,
    isTransferring: Boolean,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    val slideOffset = remember { Animatable(screenWidthPx.coerceAtLeast(1f)) }
    var isClosing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        slideOffset.animateTo(0f, animationSpec = tween(240, easing = FastOutSlowInEasing))
    }

    val performClose: () -> Unit = {
        if (!isClosing) {
            isClosing = true
            scope.launch {
                slideOffset.animateTo(screenWidthPx, animationSpec = tween(200, easing = FastOutSlowInEasing))
                onBack()
            }
        }
    }

    // PredictiveBackHandler handles both Android 14+ swipe back and 3-button back natively.
    PredictiveBackHandler(enabled = !isClosing) { progressFlow ->
        var lastProgress = 0f
        try {
            progressFlow.collect { event ->
                lastProgress = event.progress.coerceIn(0f, 1f)
                slideOffset.snapTo(lastProgress * screenWidthPx)
            }
            isClosing = true
            slideOffset.animateTo(screenWidthPx, animationSpec = tween(180, easing = FastOutSlowInEasing))
            onBack()
        } catch (_: CancellationException) {
            slideOffset.animateTo(0f, animationSpec = tween(180, easing = FastOutSlowInEasing))
        }
    }

    val surfaceColor = if (LocalUiStyle.current == UiStyle.MIUIX) {
        MiuixTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.background
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = slideOffset.value
            },
        color = surfaceColor,
    ) {
        NoteDetailPane(
            bundle = bundle,
            folders = folders,
            showBackButton = true,
            isEditing = isEditing,
            draftDocument = draftDocument,
            canUndo = canUndo,
            canRedo = canRedo,
            historyRevision = historyRevision,
            writeState = writeState,
            cachedMediaPaths = cachedMediaPaths,
            failedMediaKeys = failedMediaKeys,
            audioPlayerState = audioPlayerState,
            onBack = performClose,
            onStartEdit = onStartEdit,
            onDoneEdit = onDoneEdit,
            onDraftChange = onDraftChange,
            onRichTextChange = onRichTextChange,
            onUndo = onUndo,
            onRedo = onRedo,
            onToggleChecklist = onToggleChecklist,
            onAttachUri = onAttachUri,
            onAddHashtag = onAddHashtag,
            onTogglePin = onTogglePin,
            onRequestMoveFolder = onRequestMoveFolder,
            onTrashNote = onTrashNote,
            onRestoreNote = onRestoreNote,
            onRequestPermanentDelete = onRequestPermanentDelete,
            onDismissWriteError = onDismissWriteError,
            onShare = onShare,
            onRequestMediaDownload = onRequestMediaDownload,
            onRequestPreviewDownload = onRequestPreviewDownload,
            onToggleAudio = onToggleAudio,
            onSeekAudio = onSeekAudio,
            onOpenImageLightbox = onOpenImageLightbox,
            onOpenWebFallback = onOpenWebFallback,
            unlockState = unlockState,
            onUnlockWithPassword = onUnlockWithPassword,
            onRelockSession = onRelockSession,
            onInsertTable = onInsertTable,
            onSaveTable = onSaveTable,
            onRequestTransferBlocks = onRequestTransferBlocks,
            isTransferring = isTransferring,
        )
    }
}

@Composable
private fun NoteDetailPane(
    bundle: SelectedNoteBundle?,
    folders: List<NoteFolderEntity>,
    showBackButton: Boolean,
    isEditing: Boolean,
    draftDocument: NoteDocumentModel?,
    canUndo: Boolean,
    canRedo: Boolean,
    historyRevision: Int,
    writeState: NotesWriteUiState,
    cachedMediaPaths: Map<String, String>,
    failedMediaKeys: Set<String>,
    audioPlayerState: NoteAudioPlayerState,
    onBack: () -> Unit,
    onStartEdit: () -> Unit,
    onDoneEdit: () -> Unit,
    onDraftChange: (NoteDocumentModel) -> Unit,
    onRichTextChange: (NoteDocumentModel, Boolean, Boolean) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleChecklist: (Int, Boolean) -> Unit,
    onAttachUri: (Uri) -> Unit,
    onAddHashtag: (String, Int) -> Unit,
    onTogglePin: (NoteEntity) -> Unit,
    onRequestMoveFolder: (NoteEntity) -> Unit,
    onTrashNote: (NoteEntity) -> Unit,
    onRestoreNote: (NoteEntity) -> Unit,
    onRequestPermanentDelete: (NoteEntity) -> Unit,
    onDismissWriteError: () -> Unit,
    onShare: (NoteEntity) -> Unit,
    onRequestMediaDownload: (app.acloudroid.qwq.feature.notes.data.NoteMediaEntity, String, Boolean) -> Unit,
    onRequestPreviewDownload: (app.acloudroid.qwq.feature.notes.data.NoteAttachmentEntity, Boolean, Boolean) -> Unit,
    onToggleAudio: (app.acloudroid.qwq.feature.notes.data.NoteMediaEntity, String, String, Long) -> Unit,
    onSeekAudio: (Long) -> Unit,
    onOpenImageLightbox: (File, String) -> Unit,
    onOpenWebFallback: () -> Unit,
    unlockState: NoteUnlockUiState,
    onUnlockWithPassword: (String) -> Unit,
    onRelockSession: () -> Unit,
    onInsertTable: (afterParagraphIndex: Int) -> Unit,
    onSaveTable: (attachmentId: String, updated: NoteTableModel) -> Unit,
    onRequestTransferBlocks: (paragraphIndices: Set<Int>, move: Boolean) -> Unit,
    isTransferring: Boolean,
) {
    if (bundle == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                app.acloudroid.qwq.ui.easteregg.EasterEggEmptyText(
                    defaultText = stringResource(R.string.notes_select_prompt),
                    quips = app.acloudroid.qwq.ui.easteregg.NOTES_EMPTY_QUIPS,
                    color = noteSecondaryTextColor(),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
        return
    }

    val note = bundle.note
    val uiStyle = LocalUiStyle.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val parentFolder = remember(note.recordName, note.folderId, note.scope, folders) {
        if (note.scope == "shared" && note.folderId == NoteFolderEntity.DEFAULT_FOLDER_ID) {
            null
        } else {
            folders.firstOrNull { it.recordName == note.folderId }
        }
    }
    val isShared = note.isSharedNote(parentFolder)
    val isReadOnlyShared = note.isReadOnlyShared(parentFolder)
    val shareOwner = note.effectiveShareOwner(parentFolder)
    val folderTitle = when {
        parentFolder != null -> resolveFolderEntityTitle(parentFolder)
        isShared -> stringResource(R.string.notes_shared_badge)
        else -> stringResource(R.string.notes_default_folder)
    }
    var moreMenuExpanded by remember(note.recordName) { mutableStateOf(false) }
    val editorController = remember(note.recordName) { NoteEditorController() }
    val detailScrollState = rememberSaveable(
        note.recordName,
        saver = ScrollState.Saver,
    ) { ScrollState(initial = 0) }
    val editableNote = !note.isLocked && !note.isTrashed && !isReadOnlyShared

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        AppSmallTopBar(
            title = "",
            subtitle = "",
            modifier = if (uiStyle == UiStyle.MATERIAL) Modifier.statusBarsPadding() else Modifier,
            navigationIcon = {
                if (showBackButton) {
                    AppIconButton(
                        onClick = {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            onBack()
                        },
                        tooltip = stringResource(R.string.notes_back),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.notes_back),
                        )
                    }
                }
            },
            actions = {
                if (writeState.isSaving) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(end = 6.dp),
                    ) {
                        AppCircularProgressIndicator(modifier = Modifier.size(16.dp))
                        Text(
                            text = stringResource(R.string.notes_saving),
                            style = MaterialTheme.typography.labelMedium,
                            color = noteSecondaryTextColor(),
                        )
                    }
                }

                if (note.isTrashed) {
                    AppTextActionButton(
                        onClick = { onRestoreNote(note) },
                        text = stringResource(R.string.notes_restore),
                    )
                    AppIconButton(
                        onClick = { onRequestPermanentDelete(note) },
                        tooltip = stringResource(R.string.notes_delete_permanently),
                    ) {
                        Icon(
                            imageVector = AppIcons.delete(),
                            contentDescription = stringResource(R.string.notes_delete_permanently),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                } else {
                    if (editableNote) {
                        AppIconButton(
                            onClick = onUndo,
                            enabled = canUndo,
                            tooltip = stringResource(R.string.notes_undo),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Undo,
                                contentDescription = stringResource(R.string.notes_undo),
                            )
                        }
                        AppIconButton(
                            onClick = onRedo,
                            enabled = canRedo,
                            tooltip = stringResource(R.string.notes_redo),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Redo,
                                contentDescription = stringResource(R.string.notes_redo),
                            )
                        }
                    }
                    if (isEditing && editableNote) {
                        AppActionTooltip(label = stringResource(R.string.notes_done)) {
                            AppTextActionButton(
                                onClick = {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                    onDoneEdit()
                                },
                                text = stringResource(R.string.notes_done),
                            )
                        }
                    } else if (editableNote) {
                        AppActionTooltip(label = stringResource(R.string.notes_edit)) {
                            AppTextActionButton(
                                onClick = onStartEdit,
                                text = stringResource(R.string.notes_edit),
                            )
                        }
                    }

                    if (!isEditing) {
                        AppIconButton(
                            onClick = { onShare(note) },
                            tooltip = stringResource(R.string.notes_share),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = stringResource(R.string.notes_share),
                            )
                        }
                    }

                    Box {
                        AppIconButton(
                            onClick = { moreMenuExpanded = true },
                            tooltip = stringResource(R.string.notes_more_actions),
                        ) {
                            Icon(
                                imageVector = AppIcons.more(),
                                contentDescription = stringResource(R.string.notes_more_actions),
                            )
                        }
                        AppPopupMenu(
                            expanded = moreMenuExpanded,
                            onDismissRequest = { moreMenuExpanded = false },
                            items = buildList {
                                if (editableNote) {
                                    add(
                                        AppPopupMenuItem(
                                            label = stringResource(R.string.notes_add_table),
                                            icon = Icons.Default.TableChart,
                                            onClick = {
                                                if (isEditing) {
                                                    editorController.insertTable()
                                                } else {
                                                    onInsertTable(bundle.document.paragraphs.lastIndex.coerceAtLeast(0))
                                                }
                                            },
                                        )
                                    )
                                    if (isEditing) {
                                        add(
                                            AppPopupMenuItem(
                                                label = stringResource(R.string.notes_organize_blocks),
                                                icon = Icons.Default.DragIndicator,
                                                onClick = { editorController.toggleSelectionMode() },
                                            )
                                        )
                                    }
                                }
                                add(
                                    AppPopupMenuItem(
                                        label = stringResource(
                                            if (note.isPinned) R.string.notes_unpin else R.string.notes_pin
                                        ),
                                        icon = Icons.Default.PushPin,
                                        onClick = { onTogglePin(note) },
                                    )
                                )
                                val canMoveFolder = if (note.scope == "shared") {
                                    note.shareRecordName.isBlank() &&
                                        !isReadOnlyShared &&
                                        folders.any { f ->
                                            f.recordName != NoteFolderEntity.TRASH_FOLDER_ID &&
                                                f.recordName != NoteFolderEntity.DEFAULT_FOLDER_ID &&
                                                f.scope == note.scope &&
                                                f.zoneName == note.zoneName &&
                                                f.ownerRecordName == note.ownerRecordName &&
                                                f.recordName != note.folderId &&
                                                !f.isReadOnlyShared()
                                        }
                                } else {
                                    true
                                }
                                if (canMoveFolder) {
                                    add(
                                        AppPopupMenuItem(
                                            label = stringResource(R.string.notes_move_to_folder),
                                            icon = AppIcons.moveFile(),
                                            onClick = { onRequestMoveFolder(note) },
                                        )
                                    )
                                }
                                add(
                                    AppPopupMenuItem(
                                        label = stringResource(R.string.notes_share),
                                        icon = Icons.Default.Share,
                                        onClick = { onShare(note) },
                                    )
                                )
                                add(
                                    AppPopupMenuItem(
                                        label = stringResource(R.string.notes_open_in_web_edit),
                                        icon = Icons.AutoMirrored.Filled.OpenInNew,
                                        onClick = onOpenWebFallback,
                                    )
                                )
                                if (note.scope != "shared") {
                                    add(
                                        AppPopupMenuItem(
                                            label = stringResource(R.string.notes_move_to_trash),
                                            icon = AppIcons.delete(),
                                            dividerBefore = true,
                                            onClick = { onTrashNote(note) },
                                        )
                                    )
                                }
                            },
                        )
                    }
                }
            },
        )

        writeState.errorMessage?.let { errMsg ->
            AppGroupedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = errMsg,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    AppIconButton(onClick = onDismissWriteError) {
                        Icon(
                            imageVector = AppIcons.close(),
                            contentDescription = stringResource(R.string.action_close),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        if (isEditing && editableNote && draftDocument != null) {
            NoteEditorPane(
                bundle = bundle,
                document = draftDocument,
                writeState = writeState,
                cachedMediaPaths = cachedMediaPaths,
                failedMediaKeys = failedMediaKeys,
                audioPlayerState = audioPlayerState,
                onDocumentChange = onDraftChange,
                onRichTextChange = onRichTextChange,
                historyRevision = historyRevision,
                onAttachUri = onAttachUri,
                onAddHashtag = onAddHashtag,
                onRequestMediaDownload = onRequestMediaDownload,
                onRequestPreviewDownload = onRequestPreviewDownload,
                onToggleAudio = onToggleAudio,
                onSeekAudio = onSeekAudio,
                onOpenImageLightbox = onOpenImageLightbox,
                onOpenWebFallback = onOpenWebFallback,
                externalController = editorController,
                onInsertTable = onInsertTable,
                onSaveTable = onSaveTable,
                onRequestTransferBlocks = onRequestTransferBlocks,
                isTransferring = isTransferring,
                scrollState = detailScrollState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(detailScrollState)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val timestampText = formatNoteDateTimeLong(note.modTime)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = buildString {
                            if (timestampText.isNotEmpty()) {
                                append(timestampText)
                            }
                            if (note.isTrashed) {
                                if (isNotEmpty()) append(" · ")
                                append(stringResource(R.string.notes_trashed_banner))
                            } else if (folderTitle.isNotBlank()) {
                                if (isNotEmpty()) append(" · ")
                                append(folderTitle)
                            }
                            if (!note.isTrashed && isShared && shareOwner.isNotBlank()) {
                                if (isNotEmpty()) append(" · ")
                                append(stringResource(R.string.notes_shared_by_format, shareOwner))
                            }
                        },
                        color = noteSecondaryTextColor(),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                if (note.isTrashed) {
                    Text(
                        text = stringResource(R.string.notes_trashed_readonly_hint),
                        color = noteSecondaryTextColor(),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                } else if (isReadOnlyShared) {
                    Text(
                        text = stringResource(R.string.notes_shared_readonly_banner),
                        color = noteAccentColor(),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }

                NoteRichContentBody(
                    bundle = if (draftDocument != null) bundle.copy(document = draftDocument) else bundle,
                    cachedMediaPaths = cachedMediaPaths,
                    failedMediaKeys = failedMediaKeys,
                    audioPlayerState = audioPlayerState,
                    onRequestMediaDownload = onRequestMediaDownload,
                    onRequestPreviewDownload = onRequestPreviewDownload,
                    onToggleAudio = onToggleAudio,
                    onSeekAudio = onSeekAudio,
                    onOpenImageLightbox = onOpenImageLightbox,
                    onOpenWebFallback = onOpenWebFallback,
                    onToggleChecklist = onToggleChecklist,
                    onRequestEnterTableEdit = if (editableNote) onStartEdit else null,
                    unlockState = unlockState,
                    onUnlockWithPassword = onUnlockWithPassword,
                    onRelockSession = onRelockSession,
                )

                Spacer(modifier = Modifier.height(36.dp))
            }
        }
    }
}

@Composable
private fun NotesEmptyCard(
    isSearch: Boolean,
    onRefresh: () -> Unit,
) {
    AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(
                    if (isSearch) R.string.notes_search_empty_title else R.string.notes_empty_title
                ),
                color = noteTextColor(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (!isSearch) {
                Text(
                    text = stringResource(R.string.notes_empty_desc),
                    color = noteSecondaryTextColor(),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                AppPrimaryButton(
                    onClick = onRefresh,
                ) {
                    Text(text = stringResource(R.string.notes_sync_now))
                }
            }
        }
    }
}

@Composable
private fun resolveFolderFilterName(filter: NoteFolderFilter): String = when (filter) {
    NoteFolderFilter.All -> stringResource(R.string.notes_all_icloud)
    NoteFolderFilter.Shared -> stringResource(R.string.notes_shared_smart_folder)
    NoteFolderFilter.Trash -> stringResource(R.string.notes_recently_deleted)
    is NoteFolderFilter.Folder -> filter.title
}

@Composable
internal fun resolveFolderEntityTitle(folder: NoteFolderEntity): String = when {
    folder.recordName == NoteFolderEntity.DEFAULT_FOLDER_ID || folder.folderRole == "default" ->
        stringResource(R.string.notes_default_folder)
    folder.recordName == NoteFolderEntity.TRASH_FOLDER_ID || folder.folderRole == "trash" ->
        stringResource(R.string.notes_recently_deleted)
    else -> folder.title.ifBlank { folder.recordName }
}

internal fun formatNoteTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    val now = System.currentTimeMillis()
    val diff = now - millis
    val oneDay = 24L * 60L * 60L * 1000L
    return if (diff in 0 until oneDay) {
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(millis))
    } else {
        DateFormat.getDateInstance(DateFormat.SHORT).format(Date(millis))
    }
}

internal fun formatNoteDateTimeLong(millis: Long): String {
    if (millis <= 0L) return ""
    return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))
}

@Composable
private fun NotesShareBottomSheet(
    uiStyle: UiStyle,
    note: NoteEntity,
    parentFolder: NoteFolderEntity?,
    parentFolderTitle: String,
    bundle: SelectedNoteBundle?,
    notesViewModel: NotesViewModel,
    onDismiss: () -> Unit,
    onOpenWebShare: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isExporting by remember { mutableStateOf(false) }

    val sheetTitle = stringResource(R.string.notes_share_sheet_title)
    val noteTitle = note.title.ifBlank { stringResource(R.string.notes_untitled) }
    val effectiveShareUrl = note.effectiveShareUrl(parentFolder)
    val isFolderShare = note.isFolderLevelShareUrl(parentFolder)
    val canExport = !note.isLocked || (bundle?.isSessionUnlocked == true)

    fun copyToClipboard(label: String, text: String, toastRes: Int) {
        val ok = runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
        }.isSuccess
        if (ok) {
            Toast.makeText(context, context.getString(toastRes), Toast.LENGTH_SHORT).show()
        }
    }

    AppBottomSheet(
        show = true,
        onDismissRequest = { if (!isExporting) onDismiss() },
        title = sheetTitle,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (uiStyle == UiStyle.MATERIAL) {
                Text(
                    text = sheetTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = noteTextColor(),
                )
            }
            Text(
                text = noteTitle,
                style = MaterialTheme.typography.bodySmall,
                color = noteSecondaryTextColor(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (isExporting) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppLinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = stringResource(R.string.notes_share_exporting),
                        style = MaterialTheme.typography.labelMedium,
                        color = noteSecondaryTextColor(),
                    )
                }
            }

            if (effectiveShareUrl.isNotBlank() || (!note.isLocked && !note.isTrashed && note.scope != "shared")) {
                Text(
                    text = stringResource(R.string.notes_share_section_collab),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = noteSecondaryTextColor(),
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (effectiveShareUrl.isNotBlank()) {
                    if (isFolderShare && parentFolderTitle.isNotBlank()) {
                        Text(
                            text = stringResource(R.string.notes_share_folder_link_badge, parentFolderTitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = noteAccentColor(),
                        )
                    }
                    Surface(
                        color = shareSheetItemContainerColor(uiStyle),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = effectiveShareUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = noteSecondaryTextColor(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                    ShareSheetActionRow(
                        icon = Icons.Default.ContentCopy,
                        title = stringResource(R.string.notes_share_copy_link),
                        enabled = !isExporting,
                        onClick = {
                            copyToClipboard("iCloud Share Link", effectiveShareUrl, R.string.notes_share_link_copied)
                            onDismiss()
                        },
                    )
                    ShareSheetActionRow(
                        icon = Icons.Default.Link,
                        title = stringResource(R.string.notes_share_send_link),
                        enabled = !isExporting,
                        onClick = {
                            onDismiss()
                            runCatching {
                                context.startActivity(
                                    notesViewModel.buildShareLinkIntent(effectiveShareUrl, noteTitle)
                                )
                            }
                        },
                    )
                    if (note.scope != "shared") {
                        ShareSheetActionRow(
                            icon = Icons.AutoMirrored.Filled.OpenInNew,
                            title = stringResource(R.string.notes_share_manage_in_web),
                            enabled = !isExporting,
                            onClick = onOpenWebShare,
                        )
                    }
                } else {
                    ShareSheetActionRow(
                        icon = Icons.Default.People,
                        title = stringResource(R.string.notes_share_create_in_web),
                        subtitle = stringResource(R.string.notes_share_create_in_web_desc),
                        enabled = !isExporting,
                        onClick = onOpenWebShare,
                    )
                }
            }

            Text(
                text = stringResource(R.string.notes_share_section_export),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = noteSecondaryTextColor(),
                modifier = Modifier.padding(top = 6.dp),
            )

            if (!canExport || bundle == null) {
                Surface(
                    color = shareSheetItemContainerColor(uiStyle),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = noteSecondaryTextColor(),
                        )
                        Text(
                            text = stringResource(R.string.notes_share_locked_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = noteSecondaryTextColor(),
                        )
                    }
                }
            } else {
                ShareSheetActionRow(
                    icon = Icons.Default.PictureAsPdf,
                    title = stringResource(R.string.notes_share_as_pdf),
                    subtitle = stringResource(R.string.notes_share_as_pdf_desc),
                    enabled = !isExporting,
                    onClick = {
                        scope.launch {
                            isExporting = true
                            val result = notesViewModel.exportNoteToPdfFile(bundle)
                            isExporting = false
                            result.fold(
                                onSuccess = { file ->
                                    onDismiss()
                                    runCatching {
                                        context.startActivity(
                                            notesViewModel.buildShareFileIntent(context, file, "application/pdf")
                                        )
                                    }
                                },
                                onFailure = { err ->
                                    Toast.makeText(
                                        context,
                                        context.getString(
                                            R.string.notes_share_export_failed,
                                            err.localizedMessage ?: err.javaClass.simpleName,
                                        ),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                            )
                        }
                    },
                )
                ShareSheetActionRow(
                    icon = Icons.Default.Description,
                    title = stringResource(R.string.notes_share_as_markdown),
                    enabled = !isExporting,
                    onClick = {
                        scope.launch {
                            isExporting = true
                            val result = notesViewModel.exportNoteToMarkdownFile(bundle)
                            isExporting = false
                            result.fold(
                                onSuccess = { file ->
                                    onDismiss()
                                    runCatching {
                                        context.startActivity(
                                            notesViewModel.buildShareFileIntent(context, file, "text/markdown")
                                        )
                                    }
                                },
                                onFailure = { err ->
                                    Toast.makeText(
                                        context,
                                        context.getString(
                                            R.string.notes_share_export_failed,
                                            err.localizedMessage ?: err.javaClass.simpleName,
                                        ),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                            )
                        }
                    },
                )
                ShareSheetActionRow(
                    icon = Icons.Default.ContentCopy,
                    title = stringResource(R.string.notes_share_copy_markdown),
                    enabled = !isExporting,
                    onClick = {
                        val md = notesViewModel.buildNoteMarkdownText(bundle)
                        copyToClipboard("Markdown Note", md, R.string.notes_share_markdown_copied)
                        onDismiss()
                    },
                )
            }
        }
    }
}

@Composable
private fun shareSheetItemContainerColor(uiStyle: UiStyle): Color = when (uiStyle) {
    UiStyle.MIUIX -> MiuixTheme.colorScheme.surface
    UiStyle.ONE_UI -> MaterialTheme.colorScheme.surfaceContainerHigh
    UiStyle.MATERIAL -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.surfaceContainer
}

@Composable
private fun ShareSheetActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val uiStyle = LocalUiStyle.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(shareSheetItemContainerColor(uiStyle))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) noteAccentColor() else noteSecondaryTextColor().copy(alpha = 0.5f),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = if (enabled) noteTextColor() else noteSecondaryTextColor(),
                fontWeight = FontWeight.Medium,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = noteSecondaryTextColor(),
                )
            }
        }
    }
}
