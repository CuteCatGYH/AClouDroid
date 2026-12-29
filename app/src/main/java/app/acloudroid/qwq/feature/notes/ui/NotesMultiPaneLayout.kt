package app.acloudroid.qwq.feature.notes.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.notes.data.NoteAttachmentEntity
import app.acloudroid.qwq.feature.notes.data.NoteDocumentModel
import app.acloudroid.qwq.feature.notes.data.NoteEntity
import app.acloudroid.qwq.feature.notes.data.NoteFolderEntity
import app.acloudroid.qwq.feature.notes.data.NoteMediaEntity
import app.acloudroid.qwq.feature.notes.data.NoteParagraphStyles
import app.acloudroid.qwq.feature.notes.data.NoteTableModel
import app.acloudroid.qwq.ui.design.AppActionTooltip
import app.acloudroid.qwq.ui.design.material1BottomDropShadow
import app.acloudroid.qwq.ui.design.AppBackdropHolder
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppFloatingActionButton
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppIcons
import app.acloudroid.qwq.ui.design.AppLinearProgressIndicator
import app.acloudroid.qwq.ui.design.AppPopupMenu
import app.acloudroid.qwq.ui.design.AppPopupMenuItem
import app.acloudroid.qwq.ui.design.AppPullToRefreshBox
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.design.GlassHighlightTier
import app.acloudroid.qwq.ui.design.LocalAppMaterialConfig
import app.acloudroid.qwq.ui.design.OneUILargeTopBar
import app.acloudroid.qwq.ui.design.appBackdropSource
import app.acloudroid.qwq.ui.design.appGlassOverlay
import app.acloudroid.qwq.ui.design.appGlassPill
import app.acloudroid.qwq.ui.design.rememberAppBackdrop
import app.acloudroid.qwq.ui.design.rememberOneUICollapsingHeaderState
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.OneUITokens
import app.acloudroid.qwq.ui.theme.UiStyle
import coil.compose.AsyncImage
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.io.File
import kotlin.math.roundToInt

@Immutable
private data class NotesChromeAppearance(
    val uiStyle: UiStyle,
    val useGlassMaterials: Boolean,
    val canvasBackground: Color,
    val sidebarContainer: Color,
    val floatingPillContainer: Color,
    val popoverContainer: Color,
    val accent: Color,
    val onAccent: Color,
    val selectedContainer: Color,
    val selectedContent: Color,
    val textColor: Color,
    val secondaryTextColor: Color,
    val borderColor: Color,
    val dividerColor: Color,
    val errorColor: Color,
    val showListDividers: Boolean,
    val sidebarCornerRadius: Dp,
    val listRowCornerRadius: Dp,
    val popoverCornerRadius: Dp,
)

@Composable
private fun rememberNotesChromeAppearance(): NotesChromeAppearance {
    val uiStyle = LocalUiStyle.current
    val blurActive = LocalAppMaterialConfig.current.isBlurActiveNow &&
        (uiStyle == UiStyle.MIUIX || uiStyle == UiStyle.ONE_UI)

    val canvasBackground = noteCanvasBackgroundColor()
    val accent = noteAccentColor()
    val onAccent = noteOnAccentColor()
    val selectedContainer = noteSelectedContainerColor()
    val selectedContent = noteSelectedContentColor()
    val textColor = noteTextColor()
    val secondaryTextColor = noteSecondaryTextColor()
    val dividerColor = noteDividerColor()

    val sidebarSurface = when (uiStyle) {
        UiStyle.MIUIX -> MiuixTheme.colorScheme.surfaceContainer
        UiStyle.ONE_UI -> MaterialTheme.colorScheme.surfaceContainer
        UiStyle.MATERIAL -> MaterialTheme.colorScheme.surfaceContainerLow
        UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.surfaceContainer
    }
    val pillSurface = when (uiStyle) {
        UiStyle.MIUIX -> MiuixTheme.colorScheme.surfaceContainerHigh
        UiStyle.ONE_UI -> MaterialTheme.colorScheme.surfaceContainerHigh
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val popoverSurface = when (uiStyle) {
        UiStyle.MIUIX -> MiuixTheme.colorScheme.surfaceContainerHigh
        UiStyle.ONE_UI -> MaterialTheme.colorScheme.surfaceContainerHigh
        UiStyle.MATERIAL -> MaterialTheme.colorScheme.surfaceContainerHighest
        UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.surfaceContainer
    }
    val border = when (uiStyle) {
        UiStyle.MIUIX -> MiuixTheme.colorScheme.outline.copy(alpha = 0.28f)
        UiStyle.ONE_UI -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
        UiStyle.MATERIAL -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.50f)
        UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.outlineVariant
    }
    val error = if (uiStyle == UiStyle.MIUIX) MiuixTheme.colorScheme.error else MaterialTheme.colorScheme.error

    return NotesChromeAppearance(
        uiStyle = uiStyle,
        useGlassMaterials = blurActive,
        canvasBackground = canvasBackground,
        sidebarContainer = if (blurActive) sidebarSurface.copy(alpha = 0.84f) else sidebarSurface,
        floatingPillContainer = if (blurActive) pillSurface.copy(alpha = 0.78f) else pillSurface,
        popoverContainer = if (blurActive) popoverSurface.copy(alpha = 0.90f) else popoverSurface,
        accent = accent,
        onAccent = onAccent,
        selectedContainer = selectedContainer,
        selectedContent = selectedContent,
        textColor = textColor,
        secondaryTextColor = secondaryTextColor,
        borderColor = border,
        dividerColor = dividerColor,
        errorColor = error,
        showListDividers = uiStyle != UiStyle.MIUIX,
        sidebarCornerRadius = when (uiStyle) {
            UiStyle.MIUIX -> 22.dp
            UiStyle.ONE_UI -> OneUITokens.CardCornerRadius
            UiStyle.MATERIAL -> 16.dp
            UiStyle.MATERIAL1 -> 2.dp
        },
        listRowCornerRadius = when (uiStyle) {
            UiStyle.MIUIX -> 16.dp
            UiStyle.ONE_UI -> OneUITokens.SmallCardCornerRadius
            UiStyle.MATERIAL -> 12.dp
            UiStyle.MATERIAL1 -> 2.dp
        },
        popoverCornerRadius = when (uiStyle) {
            UiStyle.MIUIX -> 20.dp
            UiStyle.ONE_UI -> OneUITokens.PopupCornerRadius
            UiStyle.MATERIAL -> 16.dp
            UiStyle.MATERIAL1 -> 2.dp
        },
    )
}

private fun Modifier.miuixNotesScrollIfNeeded(uiStyle: UiStyle): Modifier =
    if (uiStyle == UiStyle.MIUIX) {
        this.scrollEndHaptic().overScrollVertical()
    } else {
        this
    }

private object NotesChromeIcons {
    val sidebarLeft: ImageVector by lazy {
        ImageVector.Builder(
            name = "NotesSidebarLeft",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.7f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5.2f, 4.5f)
                lineTo(18.8f, 4.5f)
                quadTo(21f, 4.5f, 21f, 6.7f)
                lineTo(21f, 17.3f)
                quadTo(21f, 19.5f, 18.8f, 19.5f)
                lineTo(5.2f, 19.5f)
                quadTo(3f, 19.5f, 3f, 17.3f)
                lineTo(3f, 6.7f)
                quadTo(3f, 4.5f, 5.2f, 4.5f)
                close()
                moveTo(9.2f, 4.5f)
                lineTo(9.2f, 19.5f)
                moveTo(5.2f, 8.6f)
                lineTo(7.1f, 8.6f)
                moveTo(5.2f, 11.8f)
                lineTo(7.1f, 11.8f)
            }
        }.build()
    }

    val fullscreenExpand: ImageVector by lazy {
        ImageVector.Builder(
            name = "NotesFullscreenExpand",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.85f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5f, 10f)
                lineTo(5f, 5f)
                lineTo(10f, 5f)
                moveTo(5f, 5f)
                lineTo(10.5f, 10.5f)
                moveTo(19f, 14f)
                lineTo(19f, 19f)
                lineTo(14f, 19f)
                moveTo(19f, 19f)
                lineTo(13.5f, 13.5f)
            }
        }.build()
    }

    val fullscreenCollapse: ImageVector by lazy {
        ImageVector.Builder(
            name = "NotesFullscreenCollapse",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.85f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5f, 5f)
                lineTo(10.2f, 10.2f)
                moveTo(6.2f, 10.2f)
                lineTo(10.2f, 10.2f)
                lineTo(10.2f, 6.2f)
                moveTo(19f, 19f)
                lineTo(13.8f, 13.8f)
                moveTo(17.8f, 13.8f)
                lineTo(13.8f, 13.8f)
                lineTo(13.8f, 17.8f)
            }
        }.build()
    }
}

@Composable
internal fun NotesMultiPaneWorkspace(
    folders: List<NoteFolderEntity>,
    folderFilter: NoteFolderFilter,
    folderTitle: String,
    folderCounts: Map<String, Int>,
    allActiveCount: Int,
    sharedNotesCount: Int,
    trashCount: Int,
    notes: List<NoteEntity>,
    selectedNoteId: String?,
    selectedBundle: SelectedNoteBundle?,
    searchQuery: String,
    syncState: NotesSyncUiState,
    cachedMediaPaths: Map<String, String>,
    failedMediaKeys: Set<String>,
    audioPlayerState: NoteAudioPlayerState,
    writeState: NotesWriteUiState,
    isEditing: Boolean,
    draftDocument: NoteDocumentModel?,
    canUndo: Boolean,
    canRedo: Boolean,
    historyRevision: Int,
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
    onRequestMediaDownload: (NoteMediaEntity, String, Boolean) -> Unit,
    onRequestPreviewDownload: (NoteAttachmentEntity, Boolean, Boolean) -> Unit,
    onToggleAudio: (NoteMediaEntity, String, String, Long) -> Unit,
    onSeekAudio: (Long) -> Unit,
    onOpenImageLightbox: (File, String) -> Unit,
    unlockState: NoteUnlockUiState = NoteUnlockUiState(),
    onUnlockWithPassword: (String) -> Unit = {},
    onRelockSession: () -> Unit = {},
    onInsertTable: (afterParagraphIndex: Int) -> Unit = {},
    onSaveTable: (attachmentId: String, updated: NoteTableModel) -> Unit = { _, _ -> },
    onRequestTransferBlocks: (paragraphIndices: Set<Int>, move: Boolean) -> Unit = { _, _ -> },
    isTransferring: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val appearance = rememberNotesChromeAppearance()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(appearance.canvasBackground),
    ) {
        val availableWidthPx = constraints.maxWidth
        val availableWidthDp = maxWidth.value

        var splitState by rememberSaveable(stateSaver = NotesSplitPaneState.Saver) {
            mutableStateOf(NotesSplitPaneState())
        }

        val metrics = remember(availableWidthPx, availableWidthDp, splitState.mode) {
            computeNotesAdaptiveMetrics(availableWidthPx, availableWidthDp, splitState.mode)
        }

        // Collapse overlay sidebar if layout shrinks into OVERLAY mode; keep collapsed default when expanding.
        var lastBehavior by remember { mutableStateOf(metrics.sidebarBehavior) }
        LaunchedEffect(metrics.sidebarBehavior) {
            if (lastBehavior != metrics.sidebarBehavior) {
                if (metrics.sidebarBehavior == NotesSidebarBehavior.OVERLAY) {
                    splitState = splitState.copy(isSidebarOpen = false)
                }
                lastBehavior = metrics.sidebarBehavior
            }
        }

        val isOverlayMode = metrics.sidebarBehavior == NotesSidebarBehavior.OVERLAY
        val showOverlaySidebar = isOverlayMode && splitState.isSidebarOpen && !splitState.isFullscreenDetail

        BackHandler(enabled = showOverlaySidebar) {
            splitState = splitState.dismissOverlaySidebar()
        }

        val paneSpring = spring<Dp>(
            dampingRatio = 0.84f,
            stiffness = 430f,
        )
        val inlineSidebarTarget = if (!isOverlayMode && splitState.mode == NotesSplitMode.THREE_COLUMN) {
            metrics.sidebarWidthDp.dp
        } else {
            0.dp
        }
        val listSlotTarget = if (splitState.mode == NotesSplitMode.ONE_COLUMN) {
            0.dp
        } else {
            metrics.listWidthDp.dp
        }
        val animatedInlineSidebarWidth by animateDpAsState(
            targetValue = inlineSidebarTarget,
            animationSpec = paneSpring,
            label = "notesInlineSidebarW",
        )
        val animatedListWidth by animateDpAsState(
            targetValue = listSlotTarget,
            animationSpec = paneSpring,
            label = "notesListW",
        )

        val inlineSidebarBackdrop = rememberAppBackdrop(active = !isOverlayMode && animatedInlineSidebarWidth > 1.dp && appearance.useGlassMaterials)
        val workspaceContentBackdrop = rememberAppBackdrop(active = isOverlayMode && appearance.useGlassMaterials)

        Box(modifier = Modifier.fillMaxSize()) {
            // Base Workspace Row (recorded into workspaceContentBackdrop when in OVERLAY mode so Column 1 blurs Columns 2+3 beneath it!)
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .appBackdropSource(workspaceContentBackdrop),
            ) {
                // Inline Column 1 (wide tablets / desktop only)
                if (animatedInlineSidebarWidth > 0.5.dp) {
                    Box(
                        modifier = Modifier
                            .width(animatedInlineSidebarWidth)
                            .fillMaxHeight()
                            .clipToBounds(),
                    ) {
                        val fraction = (animatedInlineSidebarWidth.value / metrics.sidebarWidthDp).coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier
                                .requiredWidth(metrics.sidebarWidthDp.dp)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    translationX = (animatedInlineSidebarWidth - metrics.sidebarWidthDp.dp).toPx()
                                    alpha = fraction
                                },
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .appBackdropSource(inlineSidebarBackdrop)
                                    .background(appearance.canvasBackground),
                            )
                            val isMaterial = appearance.uiStyle == UiStyle.MATERIAL || appearance.uiStyle == UiStyle.MATERIAL1
                            NotesFloatingSidebarCard(
                                appearance = appearance,
                                backdrop = inlineSidebarBackdrop,
                                isOverlayElevation = false,
                                folders = folders,
                                selectedFilter = folderFilter,
                                folderCounts = folderCounts,
                                allActiveCount = allActiveCount,
                                sharedNotesCount = sharedNotesCount,
                                trashCount = trashCount,
                                onSelectFilter = { onSelectFolder(it) },
                                onCreateFolder = onCreateFolder,
                                onRenameFolder = onRenameFolder,
                                onDeleteFolder = onDeleteFolder,
                                onToggleSidebar = { splitState = splitState.toggleSidebar() },
                                modifier = if (isMaterial) {
                                    Modifier.fillMaxSize()
                                } else {
                                    Modifier
                                        .fillMaxSize()
                                        .statusBarsPadding()
                                        .navigationBarsPadding()
                                        .padding(start = 10.dp, top = 8.dp, bottom = 10.dp, end = 6.dp)
                                },
                            )
                        }
                    }

                    if (animatedInlineSidebarWidth > 2.dp && (appearance.uiStyle == UiStyle.MATERIAL || appearance.uiStyle == UiStyle.MATERIAL1)) {
                        VerticalDivider(
                            thickness = 0.8.dp,
                            color = appearance.dividerColor,
                        )
                    }
                }

                // Column 2: Notes List
                if (animatedListWidth > 0.5.dp) {
                    Box(
                        modifier = Modifier
                            .width(animatedListWidth)
                            .fillMaxHeight()
                            .clipToBounds(),
                    ) {
                        val fraction = (animatedListWidth.value / metrics.listWidthDp).coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier
                                .requiredWidth(metrics.listWidthDp.dp)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    translationX = (animatedListWidth - metrics.listWidthDp.dp).toPx()
                                    alpha = fraction
                                },
                        ) {
                            NotesMiddleListPane(
                                appearance = appearance,
                                showSidebarToggle = isOverlayMode || (!splitState.isSidebarOpen && !splitState.isFullscreenDetail),
                                folders = folders,
                                folderFilter = folderFilter,
                                folderTitle = folderTitle,
                                notes = notes,
                                selectedNoteId = selectedNoteId,
                                searchQuery = searchQuery,
                                syncState = syncState,
                                cachedMediaPaths = cachedMediaPaths,
                                onToggleSidebar = { splitState = splitState.toggleSidebar() },
                                onSelectNote = onSelectNote,
                                onCreateNote = onCreateNote,
                                onSearchChange = onSearchChange,
                                onRefresh = onRefresh,
                                onDismissError = onDismissError,
                                onRequestThumb = onRequestThumb,
                                onOpenWeb = onOpenWeb,
                                onRenameCurrentFolder = {
                                    val current = (folderFilter as? NoteFolderFilter.Folder)?.recordName
                                    val folder = folders.firstOrNull { it.recordName == current }
                                    if (folder != null) onRenameFolder(folder)
                                },
                                onDeleteCurrentFolder = {
                                    val current = (folderFilter as? NoteFolderFilter.Folder)?.recordName
                                    val folder = folders.firstOrNull { it.recordName == current }
                                    if (folder != null) onDeleteFolder(folder)
                                },
                            )
                        }
                    }

                    if (animatedListWidth > 2.dp) {
                        VerticalDivider(
                            thickness = 0.6.dp,
                            color = appearance.dividerColor,
                        )
                    }
                }

                // Column 3: Note Detail / Editor + Progressive Floating Toolbar
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    NotesDetailWorkspacePane(
                        appearance = appearance,
                        splitState = splitState,
                        metrics = metrics,
                        onToggleFullscreen = { splitState = splitState.toggleFullscreen() },
                        bundle = selectedBundle,
                        folders = folders,
                        isEditing = isEditing,
                        draftDocument = draftDocument,
                        canUndo = canUndo,
                        canRedo = canRedo,
                        historyRevision = historyRevision,
                        writeState = writeState,
                        cachedMediaPaths = cachedMediaPaths,
                        failedMediaKeys = failedMediaKeys,
                        audioPlayerState = audioPlayerState,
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
                        onOpenWebFallback = onOpenWeb,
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

            // Overlapping Column 1 Drawer (Foldables / Medium-Expanded widths < 860dp / < 2400px)
            if (isOverlayMode) {
                val scrimAlpha by animateFloatAsState(
                    targetValue = if (showOverlaySidebar) 0.36f else 0f,
                    animationSpec = tween(durationMillis = 200),
                    label = "notesOverlayScrim",
                )
                val drawerOffsetX by animateDpAsState(
                    targetValue = if (showOverlaySidebar) 0.dp else -(metrics.sidebarWidthDp + 24f).dp,
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 460f),
                    label = "notesOverlaySidebarOffset",
                )
                val scrimInteraction = remember { MutableInteractionSource() }

                if (scrimAlpha > 0.005f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = scrimAlpha))
                            .clickable(
                                interactionSource = scrimInteraction,
                                indication = null,
                                onClick = { splitState = splitState.dismissOverlaySidebar() },
                            ),
                    )
                }

                if (showOverlaySidebar || drawerOffsetX > -(metrics.sidebarWidthDp + 20f).dp) {
                    NotesFloatingSidebarCard(
                        appearance = appearance,
                        backdrop = workspaceContentBackdrop,
                        isOverlayElevation = true,
                        folders = folders,
                        selectedFilter = folderFilter,
                        folderCounts = folderCounts,
                        allActiveCount = allActiveCount,
                        sharedNotesCount = sharedNotesCount,
                        trashCount = trashCount,
                        onSelectFilter = { filter ->
                            onSelectFolder(filter)
                            splitState = splitState.dismissOverlaySidebar()
                        },
                        onCreateFolder = onCreateFolder,
                        onRenameFolder = onRenameFolder,
                        onDeleteFolder = onDeleteFolder,
                        onToggleSidebar = { splitState = splitState.dismissOverlaySidebar() },
                        modifier = if (appearance.uiStyle == UiStyle.MATERIAL || appearance.uiStyle == UiStyle.MATERIAL1) {
                            Modifier
                                .align(Alignment.CenterStart)
                                .width(metrics.sidebarWidthDp.dp)
                                .fillMaxHeight()
                                .offset { IntOffset(drawerOffsetX.roundToPx(), 0) }
                        } else {
                            Modifier
                                .align(Alignment.CenterStart)
                                .width(metrics.sidebarWidthDp.dp)
                                .fillMaxHeight()
                                .offset { IntOffset(drawerOffsetX.roundToPx(), 0) }
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .padding(start = 10.dp, top = 8.dp, bottom = 10.dp)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun NotesFloatingSidebarCard(
    appearance: NotesChromeAppearance,
    backdrop: AppBackdropHolder,
    isOverlayElevation: Boolean,
    folders: List<NoteFolderEntity>,
    selectedFilter: NoteFolderFilter,
    folderCounts: Map<String, Int>,
    allActiveCount: Int,
    sharedNotesCount: Int,
    trashCount: Int,
    onSelectFilter: (NoteFolderFilter) -> Unit,
    onCreateFolder: () -> Unit,
    onRenameFolder: (NoteFolderEntity) -> Unit,
    onDeleteFolder: (NoteFolderEntity) -> Unit,
    onToggleSidebar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var manageMode by remember { mutableStateOf(false) }
    var icloudExpanded by rememberSaveable { mutableStateOf(true) }

    val isMaterial = appearance.uiStyle == UiStyle.MATERIAL || appearance.uiStyle == UiStyle.MATERIAL1
    val isDockedDrawer = isMaterial && !isOverlayElevation
    val cardShape = when {
        isDockedDrawer || appearance.uiStyle == UiStyle.MATERIAL1 -> RectangleShape
        isMaterial -> RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
        else -> RoundedCornerShape(appearance.sidebarCornerRadius)
    }
    val headerBackdrop = rememberAppBackdrop(active = appearance.useGlassMaterials)
    val shadowElev = when {
        isDockedDrawer -> 0.dp
        isOverlayElevation -> 16.dp
        appearance.uiStyle == UiStyle.ONE_UI -> 6.dp
        appearance.uiStyle == UiStyle.MIUIX -> 4.dp
        else -> 3.dp
    }

    Box(
        modifier = modifier
            .then(if (shadowElev > 0.dp) Modifier.shadow(elevation = shadowElev, shape = cardShape) else Modifier)
            .clip(cardShape)
            .then(
                if (appearance.useGlassMaterials && backdrop.isActive) {
                    Modifier.appGlassOverlay(backdrop = backdrop, shape = cardShape, blurRadius = 28f)
                } else {
                    Modifier
                }
            )
            .background(appearance.sidebarContainer)
            .then(
                if (!isMaterial) {
                    Modifier.border(0.75.dp, appearance.borderColor, cardShape)
                } else {
                    Modifier
                }
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (isMaterial) Modifier.statusBarsPadding().navigationBarsPadding() else Modifier)
                .padding(horizontal = 10.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                NotesThemeChromeCapsule(
                    appearance = appearance,
                    backdrop = headerBackdrop,
                    onClick = { manageMode = !manageMode },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(if (manageMode) R.string.notes_done else R.string.notes_edit),
                        color = if (manageMode) appearance.accent else appearance.textColor,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NotesThemeChromeCircle(
                        appearance = appearance,
                        backdrop = headerBackdrop,
                        onClick = onCreateFolder,
                        icon = AppIcons.addFolder(),
                        contentDescription = stringResource(R.string.notes_new_folder),
                        size = 32.dp,
                    )
                    NotesThemeChromeCircle(
                        appearance = appearance,
                        backdrop = headerBackdrop,
                        onClick = onToggleSidebar,
                        icon = NotesChromeIcons.sidebarLeft,
                        contentDescription = stringResource(R.string.notes_toggle_sidebar),
                        size = 32.dp,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .appBackdropSource(headerBackdrop)
                    .miuixNotesScrollIfNeeded(appearance.uiStyle)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                SidebarThemeRow(
                    appearance = appearance,
                    icon = Icons.Default.Folder,
                    iconTint = if (selectedFilter == NoteFolderFilter.All) appearance.selectedContent else appearance.accent,
                    label = stringResource(R.string.notes_all_icloud),
                    count = allActiveCount,
                    selected = selectedFilter == NoteFolderFilter.All,
                    onClick = { onSelectFilter(NoteFolderFilter.All) },
                )

                val hasSharedFolders = remember(folders) { folders.any { it.isSharedFolder() } }
                if (sharedNotesCount > 0 || hasSharedFolders) {
                    SidebarThemeRow(
                        appearance = appearance,
                        icon = Icons.Default.People,
                        iconTint = if (selectedFilter == NoteFolderFilter.Shared) appearance.selectedContent else appearance.accent,
                        label = stringResource(R.string.notes_shared_smart_folder),
                        count = sharedNotesCount,
                        selected = selectedFilter == NoteFolderFilter.Shared,
                        onClick = { onSelectFilter(NoteFolderFilter.Shared) },
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { icloudExpanded = !icloudExpanded }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "iCloud",
                        color = appearance.secondaryTextColor,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Icon(
                        imageVector = if (icloudExpanded) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                        contentDescription = null,
                        tint = appearance.secondaryTextColor,
                        modifier = Modifier.size(16.dp),
                    )
                }

                AnimatedVisibility(visible = icloudExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        folders.forEach { folder ->
                            val label = resolveFolderEntityTitle(folder)
                            val isSelected = selectedFilter is NoteFolderFilter.Folder &&
                                selectedFilter.recordName == folder.recordName
                            val isShared = folder.isSharedFolder()
                            val isCustom = folder.recordName != NoteFolderEntity.DEFAULT_FOLDER_ID &&
                                folder.recordName != NoteFolderEntity.TRASH_FOLDER_ID &&
                                folder.folderRole != "default" && folder.folderRole != "trash"
                            val canManage = isCustom && folder.scope != "shared"
                            val rowCount = folderCounts[folder.recordName] ?: 0
                            var menuExpanded by remember { mutableStateOf(false) }

                            Box(modifier = Modifier.fillMaxWidth()) {
                                SidebarThemeRow(
                                    appearance = appearance,
                                    icon = if (isShared) Icons.Default.People else Icons.Default.Folder,
                                    iconTint = if (isSelected) appearance.selectedContent else appearance.accent,
                                    label = label,
                                    count = rowCount,
                                    selected = isSelected,
                                    trailingContent = if (canManage && manageMode) {
                                        {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                AppActionTooltip(label = stringResource(R.string.notes_rename_folder)) {
                                                    Icon(
                                                        imageVector = AppIcons.edit(),
                                                        contentDescription = stringResource(R.string.notes_rename_folder),
                                                        tint = if (isSelected) appearance.selectedContent else appearance.secondaryTextColor,
                                                        modifier = Modifier
                                                            .size(20.dp)
                                                            .clip(CircleShape)
                                                            .clickable { onRenameFolder(folder) }
                                                            .padding(2.dp),
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(4.dp))
                                                AppActionTooltip(label = stringResource(R.string.notes_delete_folder)) {
                                                    Icon(
                                                        imageVector = AppIcons.delete(),
                                                        contentDescription = stringResource(R.string.notes_delete_folder),
                                                        tint = appearance.errorColor,
                                                        modifier = Modifier
                                                            .size(20.dp)
                                                            .clip(CircleShape)
                                                            .clickable { onDeleteFolder(folder) }
                                                            .padding(2.dp),
                                                    )
                                                }
                                            }
                                        }
                                    } else if (canManage && isSelected) {
                                        {
                                            Box {
                                                AppActionTooltip(label = stringResource(R.string.notes_manage_folders)) {
                                                    Icon(
                                                        imageVector = AppIcons.more(),
                                                        contentDescription = stringResource(R.string.notes_manage_folders),
                                                        tint = appearance.selectedContent,
                                                        modifier = Modifier
                                                            .size(18.dp)
                                                            .clip(CircleShape)
                                                            .clickable { menuExpanded = true },
                                                    )
                                                }
                                                AppPopupMenu(
                                                    expanded = menuExpanded,
                                                    onDismissRequest = { menuExpanded = false },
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
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        onSelectFilter(NoteFolderFilter.Folder(folder.recordName, label))
                                    },
                                )
                            }
                        }

                        SidebarThemeRow(
                            appearance = appearance,
                            icon = Icons.Default.DeleteOutline,
                            iconTint = if (selectedFilter == NoteFolderFilter.Trash) {
                                appearance.selectedContent
                            } else {
                                appearance.secondaryTextColor
                            },
                            label = stringResource(R.string.notes_recently_deleted),
                            count = trashCount,
                            selected = selectedFilter == NoteFolderFilter.Trash,
                            onClick = { onSelectFilter(NoteFolderFilter.Trash) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarThemeRow(
    appearance: NotesChromeAppearance,
    icon: ImageVector,
    iconTint: Color,
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val rowBg = if (selected) appearance.selectedContainer else Color.Transparent
    val rowFg = if (selected) appearance.selectedContent else appearance.textColor
    val countFg = if (selected) appearance.selectedContent.copy(alpha = 0.85f) else appearance.secondaryTextColor
    val shape = if (appearance.uiStyle == UiStyle.MATERIAL) {
        CircleShape
    } else {
        RoundedCornerShape(appearance.listRowCornerRadius)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(rowBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            color = rowFg,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailingContent != null) {
            trailingContent()
        } else {
            Text(
                text = count.toString(),
                color = countFg,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun NotesMiddleListPane(
    appearance: NotesChromeAppearance,
    showSidebarToggle: Boolean,
    folders: List<NoteFolderEntity>,
    folderFilter: NoteFolderFilter,
    folderTitle: String,
    notes: List<NoteEntity>,
    selectedNoteId: String?,
    searchQuery: String,
    syncState: NotesSyncUiState,
    cachedMediaPaths: Map<String, String>,
    onToggleSidebar: () -> Unit,
    onSelectNote: (NoteEntity) -> Unit,
    onCreateNote: () -> Unit,
    onSearchChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onDismissError: () -> Unit,
    onRequestThumb: (NoteEntity) -> Unit,
    onOpenWeb: () -> Unit,
    onRenameCurrentFolder: () -> Unit,
    onDeleteCurrentFolder: () -> Unit,
) {
    val uiStyle = appearance.uiStyle
    val isOneUi = uiStyle == UiStyle.ONE_UI
    val isMiuix = uiStyle == UiStyle.MIUIX
    val isMaterial1 = uiStyle == UiStyle.MATERIAL1
    val isMaterial = uiStyle == UiStyle.MATERIAL || isMaterial1

    val listBackdrop = rememberAppBackdrop(active = appearance.useGlassMaterials)
    val oneUiHeaderState = rememberOneUICollapsingHeaderState()
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val oneUiExpandedHeight = app.acloudroid.qwq.ui.design.computeOneUILargeTopBarDefaultHeightDp(
        screenWidthDp = configuration.screenWidthDp,
        screenHeightDp = configuration.screenHeightDp,
    ).dp
    val countText = stringResource(R.string.notes_count_format, notes.size)
    val subtitleText = if (syncState.isSyncing) stringResource(R.string.notes_syncing) else countText
    val foldersById = remember(folders) { folders.associateBy { it.recordName } }
    val selectedFolderEntity = (folderFilter as? NoteFolderFilter.Folder)?.let { foldersById[it.recordName] }
    val isCustomFolderSelected = folderFilter is NoteFolderFilter.Folder &&
        folderFilter.recordName != NoteFolderEntity.DEFAULT_FOLDER_ID &&
        folderFilter.recordName != NoteFolderEntity.TRASH_FOLDER_ID &&
        selectedFolderEntity?.scope != "shared"
    val canCreateNote = folderFilter != NoteFolderFilter.Trash && !(selectedFolderEntity?.isReadOnlyShared() == true)
    var menuExpanded by remember { mutableStateOf(false) }

    val timeSections = remember(notes, folderFilter) {
        groupNotesByTimeSection(notes, isTrash = folderFilter == NoteFolderFilter.Trash)
    }

    val moreMenuControl: @Composable () -> Unit = {
        Box {
            NotesThemeChromeCircle(
                appearance = appearance,
                backdrop = listBackdrop,
                onClick = { menuExpanded = true },
                icon = AppIcons.more(),
                contentDescription = stringResource(R.string.notes_more_actions),
                size = 34.dp,
            )
            AppPopupMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                items = buildList {
                    add(
                        AppPopupMenuItem(
                            label = stringResource(R.string.notes_sync_now),
                            icon = AppIcons.refresh(),
                            onClick = onRefresh,
                        )
                    )
                    add(
                        AppPopupMenuItem(
                            label = stringResource(R.string.notes_open_in_web),
                            icon = Icons.AutoMirrored.Filled.OpenInNew,
                            onClick = onOpenWeb,
                        )
                    )
                    if (isCustomFolderSelected) {
                        add(
                            AppPopupMenuItem(
                                label = stringResource(R.string.notes_rename_folder),
                                icon = AppIcons.edit(),
                                dividerBefore = true,
                                onClick = onRenameCurrentFolder,
                            )
                        )
                        add(
                            AppPopupMenuItem(
                                label = stringResource(R.string.notes_delete_folder),
                                icon = AppIcons.delete(),
                                onClick = onDeleteCurrentFolder,
                            )
                        )
                    }
                },
            )
        }
    }

    val listBodyContent: @Composable (Modifier, Dp) -> Unit = { bodyModifier, indicatorTopOffset ->
        AppPullToRefreshBox(
            isRefreshing = syncState.isSyncing && notes.isNotEmpty(),
            onRefresh = onRefresh,
            indicatorTopOffset = indicatorTopOffset,
            modifier = bodyModifier,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        when {
                            isOneUi -> Modifier.nestedScroll(oneUiHeaderState.nestedScrollConnection)
                            isMiuix -> Modifier.miuixNotesScrollIfNeeded(uiStyle)
                            else -> Modifier
                        }
                    ),
                contentPadding = PaddingValues(
                    start = 10.dp,
                    end = 10.dp,
                    top = when {
                        isOneUi -> oneUiExpandedHeight + 8.dp
                        isMaterial -> 8.dp
                        else -> 68.dp
                    },
                    bottom = 92.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(
                    when {
                        isMiuix -> 6.dp
                        isOneUi -> 0.dp
                        else -> 2.dp
                    }
                ),
            ) {
                if (!isMaterial) {
                    item(key = "status_spacer_top") {
                        Spacer(modifier = Modifier.statusBarsPadding())
                    }
                }

                if (!isOneUi) {
                    item(key = "list_search_field") {
                        NotesMiddleSearchPill(
                            appearance = appearance,
                            backdrop = null,
                            searchQuery = searchQuery,
                            onSearchChange = onSearchChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp, vertical = 4.dp),
                        )
                    }
                }

                if (syncState.isSyncing && notes.isEmpty()) {
                    item(key = "list_sync_progress") {
                        AppLinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = if (isOneUi) 8.dp else 0.dp),
                        )
                    }
                }

                syncState.errorMessage?.let { err ->
                    item(key = "list_sync_error") {
                        AppGroupedCard(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = err,
                                    color = appearance.errorColor,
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

                if (notes.isEmpty() && !syncState.isSyncing) {
                    item(key = "list_empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = stringResource(
                                    if (searchQuery.isNotBlank()) R.string.notes_search_empty_title else R.string.notes_empty_title
                                ),
                                color = appearance.secondaryTextColor,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }

                timeSections.forEach { section ->
                    item(key = "hdr:${section.key}") {
                        Text(
                            text = resolveTimeSectionTitle(section.key),
                            color = if (isMaterial) {
                                appearance.accent
                            } else if (isOneUi) {
                                appearance.secondaryTextColor
                            } else {
                                appearance.textColor
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(
                                start = if (isOneUi) 14.dp else 10.dp,
                                end = if (isOneUi) 14.dp else 10.dp,
                                top = 14.dp,
                                bottom = if (isOneUi) 6.dp else 4.dp,
                            ),
                        )
                    }
                    itemsIndexed(section.notes, key = { _, it -> "${section.key}:${it.recordName}" }) { idx, note ->
                        val parentFolder = if (note.scope == "shared" && note.folderId == NoteFolderEntity.DEFAULT_FOLDER_ID) {
                            null
                        } else {
                            foldersById[note.folderId]
                        }
                        MultiPaneNoteListRow(
                            appearance = appearance,
                            note = note,
                            selected = selectedNoteId == note.recordName,
                            isShared = note.isSharedNote(parentFolder),
                            cachedMediaPaths = cachedMediaPaths,
                            onRequestThumb = { onRequestThumb(note) },
                            onClick = { onSelectNote(note) },
                            shapeOverride = if (isOneUi) {
                                noteGroupItemShape(idx, section.notes.size)
                            } else {
                                null
                            },
                            unselectedContainerOverride = when {
                                isOneUi || isMiuix -> noteCardBackgroundColor()
                                else -> Color.Transparent
                            },
                            showDividerOverride = when {
                                isOneUi -> idx < section.notes.lastIndex
                                isMiuix -> false
                                else -> appearance.showListDividers
                            },
                        )
                    }
                }
                if (notes.isNotEmpty()) {
                    item(key = "notes_multipane_footer_egg") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp, bottom = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            app.acloudroid.qwq.ui.easteregg.EasterEggEmptyText(
                                defaultText = "— 共 ${notes.size} 条备忘录 —",
                                quips = app.acloudroid.qwq.ui.easteregg.NOTES_FOOTER_QUIPS,
                                style = MaterialTheme.typography.labelMedium,
                                color = appearance.secondaryTextColor.copy(alpha = 0.72f),
                            )
                        }
                    }
                }
            }
        }
    }

    if (isMaterial) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(appearance.canvasBackground),
        ) {
            if (isMaterial1) {
                app.acloudroid.qwq.ui.design.Material1SmallTopBar(
                    title = folderTitle,
                    subtitle = subtitleText,
                    navigationIcon = {
                        if (showSidebarToggle) {
                            NotesThemeChromeCircle(
                                appearance = appearance,
                                backdrop = listBackdrop,
                                onClick = onToggleSidebar,
                                icon = NotesChromeIcons.sidebarLeft,
                                contentDescription = stringResource(R.string.notes_toggle_sidebar),
                                size = 40.dp,
                            )
                        }
                    },
                    actions = { moreMenuControl() },
                )
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AnimatedVisibility(
                                visible = showSidebarToggle,
                                enter = fadeIn(tween(180)) + expandHorizontally(expandFrom = Alignment.Start),
                                exit = fadeOut(tween(140)) + shrinkHorizontally(shrinkTowards = Alignment.Start),
                            ) {
                                NotesThemeChromeCircle(
                                    appearance = appearance,
                                    backdrop = listBackdrop,
                                    onClick = onToggleSidebar,
                                    icon = NotesChromeIcons.sidebarLeft,
                                    contentDescription = stringResource(R.string.notes_toggle_sidebar),
                                    size = 34.dp,
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 2.dp),
                            ) {
                                Text(
                                    text = folderTitle,
                                    color = appearance.textColor,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = subtitleText,
                                    color = appearance.secondaryTextColor,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            moreMenuControl()
                        }
                        HorizontalDivider(
                            thickness = 0.8.dp,
                            color = appearance.dividerColor,
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                listBodyContent(Modifier.fillMaxSize(), 0.dp)

                if (canCreateNote) {
                    AppFloatingActionButton(
                        onClick = onCreateNote,
                        containerColor = appearance.accent,
                        contentColor = appearance.onAccent,
                        tooltip = stringResource(R.string.notes_new_note),
                        tooltipPreferAbove = true,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(end = 16.dp, bottom = 16.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.notes_new_note),
                        )
                    }
                }
            }
        }
    } else {
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val ptrTopOffset = if (isOneUi) {
            statusTop + androidx.compose.ui.unit.lerp(
                oneUiExpandedHeight,
                OneUITokens.CollapsedTopBarHeight,
                oneUiHeaderState.collapsedFraction
            )
        } else {
            statusTop + 68.dp
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(appearance.canvasBackground),
        ) {
            listBodyContent(
                Modifier
                    .fillMaxSize()
                    .appBackdropSource(listBackdrop),
                ptrTopOffset,
            )

            if (isOneUi) {
                // One UI Viewing Area -> Interaction Area collapsing list header + bottom Search & FAB
                OneUILargeTopBar(
                    title = folderTitle,
                    subtitle = subtitleText,
                    scrollState = oneUiHeaderState,
                    backdrop = listBackdrop,
                    navigationIcon = {
                        if (showSidebarToggle) {
                            NotesThemeChromeCircle(
                                appearance = appearance,
                                backdrop = listBackdrop,
                                onClick = onToggleSidebar,
                                icon = NotesChromeIcons.sidebarLeft,
                                contentDescription = stringResource(R.string.notes_toggle_sidebar),
                                size = 34.dp,
                            )
                        }
                    },
                    actions = { moreMenuControl() },
                    modifier = Modifier.align(Alignment.TopCenter),
                )

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    NotesMiddleSearchPill(
                        appearance = appearance,
                        backdrop = listBackdrop,
                        searchQuery = searchQuery,
                        onSearchChange = onSearchChange,
                        modifier = Modifier.weight(1f),
                    )

                    if (canCreateNote) {
                        AppFloatingActionButton(
                            onClick = onCreateNote,
                            containerColor = appearance.accent,
                            contentColor = appearance.onAccent,
                            minSize = 48.dp,
                            useGlass = true,
                            backdrop = listBackdrop,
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
            } else {
                // MIUIX Top Floating Header Bar & BottomEnd FAB
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AnimatedVisibility(
                        visible = showSidebarToggle,
                        enter = fadeIn(tween(180)) + expandHorizontally(expandFrom = Alignment.Start),
                        exit = fadeOut(tween(140)) + shrinkHorizontally(shrinkTowards = Alignment.Start),
                    ) {
                        NotesThemeChromeCircle(
                            appearance = appearance,
                            backdrop = listBackdrop,
                            onClick = onToggleSidebar,
                            icon = NotesChromeIcons.sidebarLeft,
                            contentDescription = stringResource(R.string.notes_toggle_sidebar),
                            size = 34.dp,
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 2.dp),
                    ) {
                        Text(
                            text = folderTitle,
                            color = appearance.textColor,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = subtitleText,
                            color = appearance.secondaryTextColor,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    moreMenuControl()
                }

                if (canCreateNote) {
                    AppFloatingActionButton(
                        onClick = onCreateNote,
                        containerColor = appearance.accent,
                        contentColor = appearance.onAccent,
                        tooltip = stringResource(R.string.notes_new_note),
                        tooltipPreferAbove = true,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(end = 16.dp, bottom = 16.dp),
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

@Composable
private fun NotesMiddleSearchPill(
    appearance: NotesChromeAppearance,
    backdrop: AppBackdropHolder?,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isM1Search = appearance.uiStyle == UiStyle.MATERIAL1
    val searchRowContent: @Composable RowScope.() -> Unit = {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = stringResource(R.string.notes_search_short),
            tint = appearance.secondaryTextColor,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f)) {
            if (searchQuery.isEmpty()) {
                Text(
                    text = stringResource(R.string.notes_search_placeholder),
                    color = appearance.secondaryTextColor,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = appearance.textColor,
                    fontSize = 13.5.sp,
                ),
                cursorBrush = SolidColor(appearance.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (searchQuery.isNotEmpty()) {
            Spacer(modifier = Modifier.width(6.dp))
            AppActionTooltip(label = stringResource(R.string.notes_clear_search)) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.notes_clear_search),
                    tint = appearance.secondaryTextColor,
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .clickable { onSearchChange("") },
                )
            }
        }
    }
    if (isM1Search) {
        val isDark = app.acloudroid.qwq.ui.theme.LocalMaterial1Colors.current.isDark
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(2.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shadowElevation = 3.dp,
            tonalElevation = 0.dp,
            border = BorderStroke(
                0.5.dp,
                Color.Black.copy(alpha = if (isDark) 0.28f else 0.11f),
            ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = searchRowContent,
            )
        }
    } else {
        NotesThemeChromeCapsule(
            appearance = appearance,
            backdrop = backdrop,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
            modifier = modifier,
            content = searchRowContent,
        )
    }
}

@Composable
private fun MultiPaneNoteListRow(
    appearance: NotesChromeAppearance,
    note: NoteEntity,
    selected: Boolean,
    isShared: Boolean = false,
    cachedMediaPaths: Map<String, String>,
    onRequestThumb: () -> Unit,
    onClick: () -> Unit,
    shapeOverride: androidx.compose.ui.graphics.Shape? = null,
    unselectedContainerOverride: Color = Color.Transparent,
    showDividerOverride: Boolean = appearance.showListDividers,
) {
    val thumbKey = "thumb:${note.recordName}"
    val localThumb = cachedMediaPaths[thumbKey]

    LaunchedEffect(note.recordName, note.firstAttachmentThumbUrl) {
        if (note.firstAttachmentThumbUrl.isNotBlank() && localThumb == null) {
            onRequestThumb()
        }
    }

    val cardShape = shapeOverride ?: RoundedCornerShape(appearance.listRowCornerRadius)
    val rowBg = if (selected) appearance.selectedContainer else unselectedContainerOverride
    val titleColor = if (selected) appearance.selectedContent else appearance.textColor
    val subColor = if (selected) appearance.selectedContent.copy(alpha = 0.80f) else appearance.secondaryTextColor
    val badgeTint = if (selected) appearance.selectedContent else appearance.accent

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(rowBg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (note.isPinned) {
                        Icon(
                            imageVector = Icons.Default.PushPin,
                            contentDescription = null,
                            tint = badgeTint,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                    if (note.isLocked) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = badgeTint,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                    if (isShared) {
                        Icon(
                            imageVector = Icons.Default.People,
                            contentDescription = null,
                            tint = badgeTint,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                    Text(
                        text = note.title.ifBlank { stringResource(R.string.notes_untitled) },
                        color = titleColor,
                        style = MaterialTheme.typography.titleSmall,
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
                    color = subColor,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            val thumbShape = if (appearance.uiStyle == UiStyle.MATERIAL1) RoundedCornerShape(2.dp) else RoundedCornerShape(8.dp)
            if (localThumb != null) {
                AsyncImage(
                    model = File(localThumb),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(thumbShape),
                )
            } else if (note.firstAttachmentThumbUrl.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(thumbShape)
                        .background(appearance.dividerColor.copy(alpha = 0.45f)),
                )
            }
        }

        if (!selected && showDividerOverride) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 14.dp),
                thickness = if (appearance.uiStyle == UiStyle.ONE_UI) OneUITokens.DividerThickness else 0.5.dp,
                color = appearance.dividerColor,
            )
        }
    }
}

@Composable
private fun NotesDetailWorkspacePane(
    appearance: NotesChromeAppearance,
    splitState: NotesSplitPaneState,
    metrics: NotesAdaptiveMetrics,
    onToggleFullscreen: () -> Unit,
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
    onRequestMediaDownload: (NoteMediaEntity, String, Boolean) -> Unit,
    onRequestPreviewDownload: (NoteAttachmentEntity, Boolean, Boolean) -> Unit,
    onToggleAudio: (NoteMediaEntity, String, String, Long) -> Unit,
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
    val detailBackdrop = rememberAppBackdrop(active = appearance.useGlassMaterials)
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val editorController = remember(bundle?.note?.recordName) { NoteEditorController() }
    val detailScrollState = rememberSaveable(
        bundle?.note?.recordName,
        saver = ScrollState.Saver,
    ) { ScrollState(initial = 0) }
    var openFormatPaletteOnEdit by remember(bundle?.note?.recordName) { mutableStateOf(false) }
    var pendingEditAction by remember(bundle?.note?.recordName) { mutableStateOf<((NoteEditorController) -> Unit)?>(null) }

    LaunchedEffect(isEditing, bundle?.note?.recordName) {
        if (isEditing && pendingEditAction != null) {
            pendingEditAction?.invoke(editorController)
            pendingEditAction = null
        }
        if (!isEditing) {
            openFormatPaletteOnEdit = false
        }
    }

    val runOrEnterEdit: ((NoteEditorController) -> Unit) -> Unit = { action ->
        val note = bundle?.note
        val parentFolder = note?.let {
            if (it.scope == "shared" && it.folderId == NoteFolderEntity.DEFAULT_FOLDER_ID) null
            else folders.firstOrNull { f -> f.recordName == it.folderId }
        }
        if (note != null && !note.isLocked && !note.isTrashed && !note.isReadOnlyShared(parentFolder)) {
            if (isEditing) {
                action(editorController)
            } else {
                pendingEditAction = action
                onStartEdit()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(appearance.canvasBackground)
            .navigationBarsPadding(),
    ) {
        val barWidthDp = metrics.detailWidthDp
        val compressFormatToAa = metrics.compressFormatToAa
        val showSecondaryCenterTools = barWidthDp >= 520f

        // Layer 1: Scrollable Note Body / Editor
        Box(
            modifier = Modifier
                .fillMaxSize()
                .appBackdropSource(detailBackdrop),
        ) {
            if (bundle == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    app.acloudroid.qwq.ui.easteregg.EasterEggEmptyText(
                        defaultText = stringResource(R.string.notes_select_prompt),
                        quips = app.acloudroid.qwq.ui.easteregg.NOTES_EMPTY_QUIPS,
                        color = appearance.secondaryTextColor,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            } else {
                val note = bundle.note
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

                if (isEditing && !note.isLocked && !note.isTrashed && !isReadOnlyShared && draftDocument != null) {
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
                        showBottomToolbar = false,
                        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 78.dp, bottom = 36.dp),
                        externalController = editorController,
                        openStylePaletteInitially = openFormatPaletteOnEdit,
                        onInsertTable = onInsertTable,
                        onSaveTable = onSaveTable,
                        onRequestTransferBlocks = onRequestTransferBlocks,
                        isTransferring = isTransferring,
                        scrollModifier = Modifier.miuixNotesScrollIfNeeded(appearance.uiStyle),
                        scrollState = detailScrollState,
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding(),
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .miuixNotesScrollIfNeeded(appearance.uiStyle)
                            .verticalScroll(detailScrollState)
                            .padding(start = 24.dp, end = 24.dp, top = 74.dp, bottom = 36.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        writeState.errorMessage?.let { errMsg ->
                            AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = errMsg,
                                        color = appearance.errorColor,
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

                        val timestampText = formatNoteDateTimeLong(note.modTime)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = buildString {
                                    if (timestampText.isNotEmpty()) append(timestampText)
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
                                color = appearance.secondaryTextColor,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }

                        if (note.isTrashed) {
                            Text(
                                text = stringResource(R.string.notes_trashed_readonly_hint),
                                color = appearance.secondaryTextColor,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                            )
                        } else if (isReadOnlyShared) {
                            Text(
                                text = stringResource(R.string.notes_shared_readonly_banner),
                                color = appearance.accent,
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
                            onRequestEnterTableEdit = if (!note.isLocked && !note.isTrashed && !isReadOnlyShared) onStartEdit else null,
                            unlockState = unlockState,
                            onUnlockWithPassword = onUnlockWithPassword,
                            onRelockSession = onRelockSession,
                        )

                        Spacer(modifier = Modifier.height(36.dp))
                    }
                }
            }
        }

        // Layer 2: Progressive Floating Toolbar (or solid Material 1 ActionBar) & Format Popover
        val isM1Detail = appearance.uiStyle == UiStyle.MATERIAL1
        val m1DetailColors = app.acloudroid.qwq.ui.theme.LocalMaterial1Colors.current
        val detailBarTextColor = if (isM1Detail) m1DetailColors.appBarContent else appearance.textColor
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .then(
                    if (isM1Detail) {
                        Modifier
                    } else {
                        Modifier
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    }
                ),
            verticalArrangement = Arrangement.spacedBy(if (isM1Detail) 0.dp else 8.dp),
        ) {
            val activeNote = bundle?.note
            val activeParentFolder = remember(activeNote?.recordName, activeNote?.folderId, activeNote?.scope, folders) {
                activeNote?.let {
                    if (it.scope == "shared" && it.folderId == NoteFolderEntity.DEFAULT_FOLDER_ID) null
                    else folders.firstOrNull { f -> f.recordName == it.folderId }
                }
            }
            val editableNote = activeNote != null &&
                !activeNote.isLocked &&
                !activeNote.isTrashed &&
                !activeNote.isReadOnlyShared(activeParentFolder)
            var moreMenuExpanded by remember(activeNote?.recordName) { mutableStateOf(false) }

            val toolbarBarWrapper: @Composable (@Composable () -> Unit) -> Unit = { barRow ->
                if (isM1Detail) {
                    Surface(
                        color = m1DetailColors.appBarContainer,
                        contentColor = m1DetailColors.appBarContent,
                        shape = androidx.compose.ui.graphics.RectangleShape,
                        shadowElevation = 4.dp,
                        tonalElevation = 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .material1BottomDropShadow(
                                height = 5.dp,
                                alpha = if (m1DetailColors.isDark) 0.38f else 0.24f,
                            ),
                    ) {
                        androidx.compose.runtime.CompositionLocalProvider(
                            app.acloudroid.qwq.ui.design.LocalOnMaterial1AppBar provides true,
                            androidx.compose.material3.LocalContentColor provides m1DetailColors.appBarContent,
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(m1DetailColors.statusBarColor)
                                        .statusBarsPadding(),
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 56.dp)
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    barRow()
                                }
                            }
                        }
                    }
                } else {
                    barRow()
                }
            }

            toolbarBarWrapper {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // Left Group: Fullscreen Toggle + Undo/Redo History Capsule
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    NotesThemeChromeCircle(
                        appearance = appearance,
                        backdrop = detailBackdrop,
                        onClick = onToggleFullscreen,
                        icon = if (splitState.isFullscreenDetail) {
                            NotesChromeIcons.fullscreenCollapse
                        } else {
                            NotesChromeIcons.fullscreenExpand
                        },
                        contentDescription = stringResource(R.string.notes_toggle_fullscreen),
                        tint = appearance.textColor,
                        size = 34.dp,
                    )

                    val showUndoRedo = editableNote && (barWidthDp >= 400f || isEditing || canUndo || canRedo)
                    if (showUndoRedo) {
                        NotesThemeChromeCapsule(
                            appearance = appearance,
                            backdrop = detailBackdrop,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 3.dp),
                        ) {
                            GlassCapsuleIconButton(
                                icon = Icons.AutoMirrored.Filled.Undo,
                                contentDescription = stringResource(R.string.notes_undo),
                                tint = appearance.textColor,
                                enabled = canUndo,
                                onClick = onUndo,
                            )
                            ThemePillDivider(appearance = appearance)
                            GlassCapsuleIconButton(
                                icon = Icons.AutoMirrored.Filled.Redo,
                                contentDescription = stringResource(R.string.notes_redo),
                                tint = appearance.textColor,
                                enabled = canRedo,
                                onClick = onRedo,
                            )
                        }
                    }
                }

                // Center Capsule: Progressive Format / Checklist / Tag / Media Controls
                if (editableNote) {
                    NotesThemeChromeCapsule(
                        appearance = appearance,
                        backdrop = detailBackdrop,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 3.dp),
                    ) {
                        val formatActive = isEditing && editorController.showStylePalette
                        AppActionTooltip(label = stringResource(R.string.notes_format_aa)) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(100))
                                    .background(if (formatActive) appearance.selectedContainer else Color.Transparent)
                                    .clickable {
                                        if (isEditing) {
                                            editorController.toggleStylePalette()
                                        } else {
                                            openFormatPaletteOnEdit = true
                                            onStartEdit()
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (compressFormatToAa) "Aa" else stringResource(R.string.notes_format_short),
                                    color = if (isM1Detail) detailBarTextColor else if (formatActive) appearance.selectedContent else appearance.textColor,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        ThemePillDivider(appearance = appearance)

                        GlassCapsuleIconButton(
                            icon = Icons.Default.CheckCircleOutline,
                            contentDescription = stringResource(R.string.notes_style_checklist),
                            tint = if (isEditing && editorController.currentParagraph.styleType == NoteParagraphStyles.CHECKLIST) {
                                appearance.accent
                            } else {
                                appearance.textColor
                            },
                            onClick = {
                                runOrEnterEdit { ctrl ->
                                    ctrl.selectParagraphStyle(NoteParagraphStyles.CHECKLIST)
                                }
                            },
                        )

                        if (showSecondaryCenterTools) {
                            GlassCapsuleIconButton(
                                icon = Icons.AutoMirrored.Filled.FormatListBulleted,
                                contentDescription = stringResource(R.string.notes_style_bullet),
                                tint = if (isEditing && editorController.currentParagraph.styleType == NoteParagraphStyles.BULLET_LIST) {
                                    appearance.accent
                                } else {
                                    appearance.textColor
                                },
                                onClick = {
                                    runOrEnterEdit { ctrl ->
                                        ctrl.selectParagraphStyle(NoteParagraphStyles.BULLET_LIST)
                                    }
                                },
                            )
                            GlassCapsuleIconButton(
                                icon = Icons.Default.Tag,
                                contentDescription = stringResource(R.string.notes_add_hashtag),
                                tint = appearance.textColor,
                                onClick = { runOrEnterEdit { ctrl -> ctrl.openHashtag() } },
                            )
                        }

                        GlassCapsuleIconButton(
                            icon = Icons.Default.Image,
                            contentDescription = stringResource(R.string.notes_add_photo),
                            tint = appearance.textColor,
                            enabled = !writeState.isUploadingAttachment,
                            onClick = { runOrEnterEdit { ctrl -> ctrl.pickImage() } },
                        )

                        if (barWidthDp >= 560f) {
                            GlassCapsuleIconButton(
                                icon = Icons.Default.AttachFile,
                                contentDescription = stringResource(R.string.notes_add_file),
                                tint = appearance.textColor,
                                enabled = !writeState.isUploadingAttachment,
                                onClick = { runOrEnterEdit { ctrl -> ctrl.pickFile() } },
                            )
                            GlassCapsuleIconButton(
                                icon = Icons.Default.TableChart,
                                contentDescription = stringResource(R.string.notes_add_table),
                                tint = appearance.textColor,
                                enabled = !writeState.isUploadingAttachment,
                                onClick = { runOrEnterEdit { ctrl -> ctrl.insertTable() } },
                            )
                        }
                        if (barWidthDp >= 640f) {
                            GlassCapsuleIconButton(
                                icon = Icons.Default.DragIndicator,
                                contentDescription = stringResource(R.string.notes_organize_blocks),
                                tint = if (isEditing && editorController.selectionMode) {
                                    appearance.accent
                                } else {
                                    appearance.textColor
                                },
                                onClick = { runOrEnterEdit { ctrl -> ctrl.toggleSelectionMode() } },
                            )
                        }
                    }
                }

                // Right Group: Saving/Edit/Done + Share & More + Progressive Search
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (writeState.isSaving) {
                        NotesThemeChromeCircle(
                            appearance = appearance,
                            backdrop = detailBackdrop,
                            onClick = {},
                            size = 34.dp,
                            customContent = {
                                AppCircularProgressIndicator(modifier = Modifier.size(16.dp))
                            },
                        )
                    }

                    if (activeNote != null) {
                        if (activeNote.isTrashed) {
                            NotesThemeChromeCapsule(
                                appearance = appearance,
                                backdrop = detailBackdrop,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.notes_restore),
                                    color = appearance.accent,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(100))
                                        .clickable { onRestoreNote(activeNote) }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                )
                                ThemePillDivider(appearance = appearance)
                                GlassCapsuleIconButton(
                                    icon = AppIcons.delete(),
                                    contentDescription = stringResource(R.string.notes_delete_permanently),
                                    tint = appearance.errorColor,
                                    onClick = { onRequestPermanentDelete(activeNote) },
                                )
                            }
                        } else {
                            if (isEditing && editableNote) {
                                NotesThemeChromeCapsule(
                                    appearance = appearance,
                                    backdrop = detailBackdrop,
                                    tintOverride = appearance.accent,
                                    onClick = {
                                        focusManager.clearFocus()
                                        keyboardController?.hide()
                                        onDoneEdit()
                                    },
                                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 7.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.notes_done),
                                        color = appearance.onAccent,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }

                            NotesThemeChromeCapsule(
                                appearance = appearance,
                                backdrop = detailBackdrop,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 3.dp),
                            ) {
                                if (!isEditing && editableNote) {
                                    if (barWidthDp >= 380f) {
                                        val editLabel = stringResource(R.string.notes_edit)
                                        AppActionTooltip(label = editLabel) {
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(100))
                                                    .clickable(onClick = onStartEdit)
                                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Icon(
                                                    imageVector = AppIcons.edit(),
                                                    contentDescription = editLabel,
                                                    tint = detailBarTextColor,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Text(
                                                    text = editLabel,
                                                    color = detailBarTextColor,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        }
                                        ThemePillDivider(appearance = appearance)
                                    } else {
                                        GlassCapsuleIconButton(
                                            icon = AppIcons.edit(),
                                            contentDescription = stringResource(R.string.notes_edit),
                                            tint = appearance.textColor,
                                            onClick = onStartEdit,
                                        )
                                    }
                                }
                                if (showSecondaryCenterTools && !isEditing) {
                                    GlassCapsuleIconButton(
                                        icon = Icons.Default.Share,
                                        contentDescription = stringResource(R.string.notes_share),
                                        tint = appearance.textColor,
                                        onClick = { onShare(activeNote) },
                                    )
                                }
                                Box {
                                    GlassCapsuleIconButton(
                                        icon = AppIcons.more(),
                                        contentDescription = stringResource(R.string.notes_more_actions),
                                        tint = appearance.textColor,
                                        onClick = { moreMenuExpanded = true },
                                    )
                                    AppPopupMenu(
                                        expanded = moreMenuExpanded,
                                        onDismissRequest = { moreMenuExpanded = false },
                                        items = buildList {
                                            if (isEditing && editableNote) {
                                                add(
                                                    AppPopupMenuItem(
                                                        label = stringResource(R.string.notes_add_hashtag),
                                                        icon = Icons.Default.Tag,
                                                        onClick = { editorController.openHashtag() },
                                                    )
                                                )
                                                add(
                                                    AppPopupMenuItem(
                                                        label = stringResource(R.string.notes_add_file),
                                                        icon = Icons.Default.AttachFile,
                                                        onClick = { editorController.pickFile() },
                                                    )
                                                )
                                                add(
                                                    AppPopupMenuItem(
                                                        label = stringResource(R.string.notes_add_table),
                                                        icon = Icons.Default.TableChart,
                                                        onClick = { editorController.insertTable() },
                                                    )
                                                )
                                                add(
                                                    AppPopupMenuItem(
                                                        label = stringResource(R.string.notes_organize_blocks),
                                                        icon = Icons.Default.DragIndicator,
                                                        onClick = { editorController.toggleSelectionMode() },
                                                    )
                                                )
                                            } else if (editableNote) {
                                                add(
                                                    AppPopupMenuItem(
                                                        label = stringResource(R.string.notes_add_table),
                                                        icon = Icons.Default.TableChart,
                                                        onClick = { runOrEnterEdit { ctrl -> ctrl.insertTable() } },
                                                    )
                                                )
                                            }
                                            add(
                                                AppPopupMenuItem(
                                                    label = stringResource(
                                                        if (activeNote.isPinned) R.string.notes_unpin else R.string.notes_pin
                                                    ),
                                                    icon = Icons.Default.PushPin,
                                                    onClick = { onTogglePin(activeNote) },
                                                )
                                            )
                                            val canMoveFolder = if (activeNote.scope == "shared") {
                                                activeNote.shareRecordName.isBlank() &&
                                                    !activeNote.isReadOnlyShared(activeParentFolder) &&
                                                    folders.any { f ->
                                                        f.recordName != NoteFolderEntity.TRASH_FOLDER_ID &&
                                                            f.recordName != NoteFolderEntity.DEFAULT_FOLDER_ID &&
                                                            f.scope == activeNote.scope &&
                                                            f.zoneName == activeNote.zoneName &&
                                                            f.ownerRecordName == activeNote.ownerRecordName &&
                                                            f.recordName != activeNote.folderId &&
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
                                                        onClick = { onRequestMoveFolder(activeNote) },
                                                    )
                                                )
                                            }
                                            add(
                                                AppPopupMenuItem(
                                                    label = stringResource(R.string.notes_share),
                                                    icon = Icons.Default.Share,
                                                    onClick = { onShare(activeNote) },
                                                )
                                            )
                                            add(
                                                AppPopupMenuItem(
                                                    label = stringResource(R.string.notes_open_in_web_edit),
                                                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                                                    onClick = onOpenWebFallback,
                                                )
                                            )
                                            if (activeNote.scope != "shared") {
                                                add(
                                                    AppPopupMenuItem(
                                                        label = stringResource(R.string.notes_move_to_trash),
                                                        icon = AppIcons.delete(),
                                                        dividerBefore = true,
                                                        onClick = { onTrashNote(activeNote) },
                                                    )
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }

            // Floating Formatting Popover styled to match the active theme
            AnimatedVisibility(visible = isEditing && editableNote && editorController.showStylePalette) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    val popShape = RoundedCornerShape(appearance.popoverCornerRadius)
                    Box(
                        modifier = Modifier
                            .widthIn(max = 520.dp)
                            .shadow(10.dp, popShape)
                            .clip(popShape)
                            .then(
                                if (appearance.useGlassMaterials && detailBackdrop.isActive) {
                                    Modifier.appGlassOverlay(backdrop = detailBackdrop, shape = popShape, blurRadius = 28f)
                                } else {
                                    Modifier
                                }
                            )
                            .background(appearance.popoverContainer)
                            .border(0.75.dp, appearance.borderColor, popShape),
                    ) {
                        NoteFormatPalettePanel(
                            currentParagraph = editorController.currentParagraph,
                            activeFormats = editorController.activeFormats,
                            accentColor = appearance.accent,
                            onSelectParagraphStyle = { editorController.selectParagraphStyle(it) },
                            onToggleInlineFormat = { editorController.toggleInlineFormat(it) },
                            onToggleQuote = { editorController.toggleQuote() },
                            onAdjustIndent = { editorController.adjustIndent(it) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NotesThemeChromeCapsule(
    appearance: NotesChromeAppearance,
    backdrop: AppBackdropHolder?,
    modifier: Modifier = Modifier,
    tintOverride: Color? = null,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val onM1Bar = app.acloudroid.qwq.ui.design.LocalOnMaterial1AppBar.current
    if (onM1Bar) {
        val m1Shape = RoundedCornerShape(2.dp)
        Row(
            modifier = modifier
                .clip(m1Shape)
                .then(
                    if (tintOverride != null) {
                        Modifier.background(app.acloudroid.qwq.ui.theme.LocalMaterial1Colors.current.appBarContent.copy(alpha = 0.22f))
                    } else {
                        Modifier
                    }
                )
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(contentPadding),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
        return
    }
    val isM1 = appearance.uiStyle == UiStyle.MATERIAL1
    val shape = if (isM1) RoundedCornerShape(2.dp) else RoundedCornerShape(100)
    val bg = tintOverride ?: if (backdrop == null && appearance.useGlassMaterials) {
        appearance.floatingPillContainer.copy(alpha = 1f)
    } else if (isM1) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        appearance.floatingPillContainer
    }
    val elev = when {
        appearance.uiStyle == UiStyle.MATERIAL -> 0.dp
        isM1 -> 2.dp
        backdrop == null -> 1.dp
        else -> 4.dp
    }

    Row(
        modifier = modifier
            .then(if (elev > 0.dp) Modifier.shadow(elev, shape) else Modifier)
            .clip(shape)
            .then(
                if (appearance.useGlassMaterials && backdrop != null && backdrop.isActive && tintOverride == null) {
                    Modifier.appGlassPill(
                        backdrop = backdrop,
                        shape = shape,
                        tier = GlassHighlightTier.SMALL,
                        blurRadius = 24f,
                    )
                } else {
                    Modifier
                }
            )
            .background(bg)
            .border(0.7.dp, if (tintOverride != null) Color.Transparent else appearance.borderColor, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun NotesThemeChromeCircle(
    appearance: NotesChromeAppearance,
    backdrop: AppBackdropHolder,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    contentDescription: String? = null,
    tint: Color = appearance.textColor,
    size: Dp = 36.dp,
    customContent: (@Composable () -> Unit)? = null,
) {
    val onM1Bar = app.acloudroid.qwq.ui.design.LocalOnMaterial1AppBar.current
    if (onM1Bar) {
        val barFg = app.acloudroid.qwq.ui.theme.LocalMaterial1Colors.current.appBarContent
        AppActionTooltip(
            label = contentDescription,
            modifier = modifier,
        ) {
            Box(
                modifier = Modifier
                    .size(size)
                    .clip(RoundedCornerShape(2.dp))
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                if (customContent != null) {
                    customContent()
                } else if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = contentDescription,
                        tint = barFg,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
        return
    }
    val elev = if (appearance.uiStyle == UiStyle.MATERIAL) 0.dp else 4.dp
    AppActionTooltip(
        label = contentDescription,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .then(if (elev > 0.dp) Modifier.shadow(elev, CircleShape) else Modifier)
                .clip(CircleShape)
                .then(
                    if (appearance.useGlassMaterials && backdrop.isActive) {
                        Modifier.appGlassPill(
                            backdrop = backdrop,
                            shape = CircleShape,
                            tier = GlassHighlightTier.SMALL,
                            blurRadius = 24f,
                        )
                    } else {
                        Modifier
                    }
                )
                .background(appearance.floatingPillContainer)
                .border(0.7.dp, appearance.borderColor, CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (customContent != null) {
                customContent()
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = tint,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun GlassCapsuleIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val onM1Bar = app.acloudroid.qwq.ui.design.LocalOnMaterial1AppBar.current
    val resolvedTint = if (onM1Bar) {
        app.acloudroid.qwq.ui.theme.LocalMaterial1Colors.current.appBarContent
    } else {
        tint
    }
    AppActionTooltip(label = contentDescription) {
        Box(
            modifier = Modifier
                .size(if (onM1Bar) 36.dp else 30.dp)
                .clip(if (onM1Bar) RoundedCornerShape(2.dp) else CircleShape)
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) resolvedTint else resolvedTint.copy(alpha = 0.38f),
                modifier = Modifier.size(if (onM1Bar) 20.dp else 18.dp),
            )
        }
    }
}

@Composable
private fun ThemePillDivider(appearance: NotesChromeAppearance) {
    val onM1Bar = app.acloudroid.qwq.ui.design.LocalOnMaterial1AppBar.current
    Box(
        modifier = Modifier
            .padding(horizontal = 3.dp)
            .width(0.8.dp)
            .height(16.dp)
            .background(
                if (onM1Bar) app.acloudroid.qwq.ui.theme.LocalMaterial1Colors.current.appBarContent.copy(alpha = 0.26f)
                else appearance.dividerColor
            ),
    )
}

@Composable
private fun resolveTimeSectionTitle(key: NoteTimeBucketKey): String = when (key) {
    NoteTimeBucketKey.Pinned -> stringResource(R.string.notes_pinned_section)
    NoteTimeBucketKey.Today -> stringResource(R.string.notes_today)
    NoteTimeBucketKey.Past7Days -> stringResource(R.string.notes_past_7_days)
    NoteTimeBucketKey.Past30Days -> stringResource(R.string.notes_past_30_days)
    is NoteTimeBucketKey.YearMonth -> formatYearMonthHeading(key.year, key.monthZeroBased)
}
