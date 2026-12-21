package app.acloudroid.qwq.feature.drive.ui

import app.acloudroid.qwq.R
import androidx.compose.ui.res.stringResource

import android.content.Context
import android.util.Log
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.acloudroid.qwq.ui.FeatureWebViewScreen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import app.acloudroid.qwq.data.settings.DriveDisplayMode
import app.acloudroid.qwq.data.settings.DriveSortField
import app.acloudroid.qwq.data.settings.DriveSortOrder
import app.acloudroid.qwq.di.rememberAppContainer
import app.acloudroid.qwq.feature.drive.data.DownloadStatus
import app.acloudroid.qwq.feature.drive.data.DriveDownloadTaskState
import app.acloudroid.qwq.feature.drive.data.db.DriveItemEntity
import app.acloudroid.qwq.feature.drive.data.db.DriveUploadEntity
import app.acloudroid.qwq.feature.drive.data.db.DriveUploadStatus
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageLoaderFactory
import app.acloudroid.qwq.ui.design.AppActionTooltip
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppFloatingActionButton
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppIcons
import app.acloudroid.qwq.ui.design.AppLargeTopBar
import app.acloudroid.qwq.ui.design.AppLinearProgressIndicator
import app.acloudroid.qwq.ui.design.AppPopupMenu
import app.acloudroid.qwq.ui.design.AppPopupMenuItem
import app.acloudroid.qwq.ui.design.AppPullToRefreshBox
import app.acloudroid.qwq.ui.design.AppScaffold
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.design.AppSmallTopBar
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.design.AppTextField
import kotlin.coroutines.cancellation.CancellationException
import app.acloudroid.qwq.ui.design.AppTopBarScrollBehavior
import app.acloudroid.qwq.ui.design.LocalPageBackdrop
import app.acloudroid.qwq.ui.design.appBackdropSource
import app.acloudroid.qwq.ui.design.rememberAppBackdrop
import app.acloudroid.qwq.ui.design.rememberAppTopBarScrollBehavior
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun DriveEntry(
    viewModel: DriveViewModel,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    DriveScreen(viewModel = viewModel, contentPadding = contentPadding)
}

@Composable
fun DriveScreen(
    viewModel: DriveViewModel,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val context = LocalContext.current
    val container = rememberAppContainer()
    val repository = container.driveRepository
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val trashState by viewModel.trashState.collectAsStateWithLifecycle()
    val trashRootTitle = stringResource(R.string.drive_action_trash)
    val imageLoader = remember(context) {
        ICloudImageLoaderFactory.get(context, container)
    }

    var createFolderTarget by remember { mutableStateOf(false) }
    var renameTargetItem by remember { mutableStateOf<DriveItemEntity?>(null) }
    var moveTargetItems by remember { mutableStateOf<List<DriveItemEntity>>(emptyList()) }
    var deleteTargetItems by remember { mutableStateOf<List<DriveItemEntity>>(emptyList()) }

    var showChinaUploadLimitDialog by remember { mutableStateOf(false) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.uploadFiles(uris, context)
        }
    }

    val isOneUi = LocalUiStyle.current == UiStyle.ONE_UI
    val oneUiScrollBehavior = rememberAppTopBarScrollBehavior()
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val latestState by rememberUpdatedState(state)
    var restoredFolderKey by remember { mutableStateOf<String?>(null) }
    var lastDisplayMode by remember { mutableStateOf(state.displayMode) }
    var pendingHeaderCollapse by remember { mutableStateOf(false) }

    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val haptic = LocalHapticFeedback.current
    val savedGridCols by viewModel.driveGridColumns.collectAsStateWithLifecycle()
    val defaultGridCols = when {
        screenWidthDp > 840 -> 5
        screenWidthDp >= 600 -> 4
        else -> 3
    }
    val minGridCols = 2
    val maxGridCols = when {
        screenWidthDp > 840 -> 8
        screenWidthDp >= 600 -> 6
        else -> 5
    }
    val gridColumns = if (savedGridCols in minGridCols..maxGridCols) savedGridCols else defaultGridCols
    val latestGridColumns by rememberUpdatedState(gridColumns)
    val latestMinGridCols by rememberUpdatedState(minGridCols)
    val latestMaxGridCols by rememberUpdatedState(maxGridCols)
    var isPinchingGrid by remember { mutableStateOf(false) }

    fun applyOneUiHeaderCollapse(shouldCollapse: Boolean) {
        val header = oneUiScrollBehavior.oneUi ?: return
        if (!shouldCollapse) {
            pendingHeaderCollapse = false
            header.heightOffset = 0f
        } else if (header.heightOffsetLimit < 0f) {
            pendingHeaderCollapse = false
            header.heightOffset = header.heightOffsetLimit
        } else {
            pendingHeaderCollapse = true
        }
    }

    fun saveCurrentScrollPosition(drivewsid: String) {
        val snapshot = latestState
        if (drivewsid.isBlank()) return
        if (snapshot.itemsDrivewsid != drivewsid || snapshot.items.isEmpty()) return
        val (idx, off) = if (snapshot.displayMode == DriveDisplayMode.GRID) {
            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        } else {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
        val headerCollapsed = (oneUiScrollBehavior.oneUi?.collapsedFraction ?: 0f) >= 0.5f ||
            idx > 0 || off > 0
        viewModel.saveScrollPosition(drivewsid, idx, off, headerCollapsed)
    }

    // Restore scroll position & One UI header collapse state ONLY after Room has emitted
    // the target folder's items (`itemsDrivewsid == currentDrivewsid`), so `scrollToItem`
    // never clamps against the previous folder's items and never flashes the parent to top.
    LaunchedEffect(state.currentDrivewsid, state.itemsDrivewsid, state.items.size) {
        val targetId = state.currentDrivewsid
        if (targetId.isBlank() || state.itemsDrivewsid != targetId) return@LaunchedEffect

        if (state.items.isEmpty()) {
            val emptyKey = "$targetId:empty"
            if (restoredFolderKey != emptyKey && restoredFolderKey != "$targetId:loaded") {
                applyOneUiHeaderCollapse(false)
                restoredFolderKey = emptyKey
            }
            return@LaunchedEffect
        }

        val loadedKey = "$targetId:loaded"
        if (restoredFolderKey == loadedKey) return@LaunchedEffect

        val saved = viewModel.getScrollPosition(targetId)
        if (saved != null) {
            val resolved = saved.resolveForItemCount(state.items.size)
            applyOneUiHeaderCollapse(resolved.headerCollapsed)
            // Only scroll the currently mounted Lazy container: calling `scrollToItem` on an
            // unmounted LazyListState/LazyGridState suspends on `awaitFirstLayout()` indefinitely
            // and would block restoring the active container!
            if (state.displayMode == DriveDisplayMode.GRID) {
                gridState.scrollToItem(resolved.index, resolved.offset)
            } else {
                listState.scrollToItem(resolved.index, resolved.offset)
            }
        } else {
            applyOneUiHeaderCollapse(false)
            if (state.displayMode == DriveDisplayMode.GRID) {
                gridState.scrollToItem(0, 0)
            } else {
                listState.scrollToItem(0, 0)
            }
        }
        restoredFolderKey = loadedKey
    }

    // Keep scroll anchor & One UI header collapse state synchronized across LIST <-> GRID switches.
    LaunchedEffect(state.displayMode) {
        val previous = lastDisplayMode
        lastDisplayMode = state.displayMode
        if (previous == state.displayMode) return@LaunchedEffect
        if (state.itemsDrivewsid != state.currentDrivewsid || state.items.isEmpty()) return@LaunchedEffect
        val saved = viewModel.getScrollPosition(state.currentDrivewsid) ?: return@LaunchedEffect
        val resolved = saved.resolveForItemCount(state.items.size)
        applyOneUiHeaderCollapse(resolved.headerCollapsed)
        if (state.displayMode == DriveDisplayMode.GRID) {
            gridState.scrollToItem(resolved.index, resolved.offset)
        } else {
            listState.scrollToItem(resolved.index, resolved.offset)
        }
    }

    // One UI header-scroll invariant: observed via snapshotFlow strictly when One UI is active
    // so reading `firstVisibleItemScrollOffset` NEVER recomposes DriveScreen on every scroll pixel.
    LaunchedEffect(isOneUi, state.displayMode, state.currentDrivewsid, state.itemsDrivewsid, restoredFolderKey) {
        if (!isOneUi) return@LaunchedEffect
        val targetId = state.currentDrivewsid
        if (state.itemsDrivewsid != targetId || restoredFolderKey != "$targetId:loaded") {
            return@LaunchedEffect
        }
        snapshotFlow {
            val header = oneUiScrollBehavior.oneUi
            val scrolling = if (state.displayMode == DriveDisplayMode.GRID) {
                gridState.isScrollInProgress
            } else {
                listState.isScrollInProgress
            }
            val idx = if (state.displayMode == DriveDisplayMode.GRID) {
                gridState.firstVisibleItemIndex
            } else {
                listState.firstVisibleItemIndex
            }
            val off = if (state.displayMode == DriveDisplayMode.GRID) {
                gridState.firstVisibleItemScrollOffset
            } else {
                listState.firstVisibleItemScrollOffset
            }
            val limit = header?.heightOffsetLimit ?: 0f
            Triple(scrolling, idx > 0 || off > 0, limit < 0f)
        }.collect { (scrolling, isScrolledDown, hasLimit) ->
            if (scrolling) {
                pendingHeaderCollapse = false
                return@collect
            }
            val header = oneUiScrollBehavior.oneUi ?: return@collect
            if (!hasLimit) return@collect
            if (pendingHeaderCollapse) {
                header.heightOffset = header.heightOffsetLimit
                pendingHeaderCollapse = false
            } else if (isScrolledDown && header.collapsedFraction < 0.99f) {
                header.heightOffset = header.heightOffsetLimit
            }
        }
    }

    DisposableEffect(state.currentDrivewsid) {
        val currentId = state.currentDrivewsid
        onDispose {
            saveCurrentScrollPosition(currentId)
        }
    }

    val isPreviewOpen = state.previewingItem != null ||
        state.documentPreviewItem != null ||
        state.webIWorkItem != null
    var predictiveBackProgress by remember { mutableFloatStateOf(0f) }
    var predictiveBackEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    val canHandleDriveBack = !trashState.isOpen && (
        state.isSelectionMode || state.isSearchActive || isPreviewOpen || state.canGoUp
    )
    PredictiveBackHandler(enabled = canHandleDriveBack) { progressFlow ->
        try {
            progressFlow.collect { event ->
                predictiveBackProgress = event.progress
                predictiveBackEdge = event.swipeEdge
            }
            predictiveBackProgress = 0f
            when {
                state.isSelectionMode -> viewModel.clearSelection()
                state.isSearchActive -> viewModel.closeSearch()
                isPreviewOpen -> viewModel.closePreview()
                state.canGoUp -> {
                    saveCurrentScrollPosition(state.currentDrivewsid)
                    viewModel.goUp()
                }
            }
        } catch (_: CancellationException) {
            predictiveBackProgress = 0f
        }
    }

    val pageBackdrop = rememberAppBackdrop(active = !isPreviewOpen && !trashState.isOpen)
    val blurScrollUnder = pageBackdrop.isActive
    val density = LocalDensity.current
    var bannerHeightPx by remember { mutableIntStateOf(0) }
    val bannerHeightDp = with(density) { bannerHeightPx.toDp() }
    val driveBackShiftPx = with(density) { 28.dp.toPx() }
    val predictiveBackMod = if (predictiveBackProgress > 0.001f && !isPreviewOpen) {
        val p = predictiveBackProgress
        val sign = if (predictiveBackEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
        Modifier.graphicsLayer {
            val s = 1f - 0.045f * p
            scaleX = s
            scaleY = s
            translationX = sign * p * driveBackShiftPx
            alpha = (1f - 0.16f * p).coerceIn(0f, 1f)
        }
    } else {
        Modifier
    }

    Box(modifier = Modifier.fillMaxSize()) {
    CompositionLocalProvider(LocalPageBackdrop provides pageBackdrop) {
        AppScaffold(
            topBar = {
                DriveHeader(
                    state = state,
                    onGoUp = if (state.canGoUp) {
                        {
                            saveCurrentScrollPosition(state.currentDrivewsid)
                            viewModel.goUp()
                        }
                    } else {
                        null
                    },
                    scrollBehavior = if (isOneUi) oneUiScrollBehavior else null,
                    onCrumbClick = { index ->
                        saveCurrentScrollPosition(state.currentDrivewsid)
                        viewModel.navigateTo(index)
                    },
                    onOpenSearch = viewModel::openSearch,
                    onCloseSearch = viewModel::closeSearch,
                    onSearchQueryChange = viewModel::updateSearchQuery,
                    onClearSelection = viewModel::clearSelection,
                    onSelectAll = viewModel::selectAllVisible,
                    onRefresh = viewModel::refresh,
                    onSync = viewModel::syncIncremental,
                    onCreateFolderClick = { createFolderTarget = true },
                    onOpenTrashClick = { viewModel.openTrash(trashRootTitle) },
                    onSetDisplayMode = { newMode ->
                        if (newMode != state.displayMode) {
                            saveCurrentScrollPosition(state.currentDrivewsid)
                        }
                        viewModel.setDisplayMode(newMode)
                    },
                    onSetSortField = viewModel::setSortField,
                    onToggleSortOrder = viewModel::toggleSortOrder
                )
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            modifier = Modifier.fillMaxSize()
        ) { innerPadding ->
            val topInset = innerPadding.calculateTopPadding()
            val bottomInset = contentPadding.calculateBottomPadding()
            val contentTopOffset = (if (blurScrollUnder) topInset else 0.dp) + bannerHeightDp
            val contentBottomOffset = if (blurScrollUnder) bottomInset else 0.dp

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (blurScrollUnder) {
                            Modifier
                        } else {
                            Modifier.padding(top = topInset, bottom = bottomInset)
                        }
                    )
            ) {
                if (state.isSearchActive) {
                    DriveSearchResultsPane(
                        query = state.searchQuery,
                        results = state.searchResults,
                        imageLoader = imageLoader,
                        topPadding = contentTopOffset,
                        bottomPadding = contentBottomOffset,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(predictiveBackMod)
                            .appBackdropSource(pageBackdrop),
                        onClickItem = { item ->
                            if (item.isContainer) {
                                saveCurrentScrollPosition(state.currentDrivewsid)
                                viewModel.enterSearchFolder(item)
                            } else {
                                viewModel.previewItem(item, context)
                            }
                        }
                    )
                } else {
                AppPullToRefreshBox(
                    isRefreshing = state.isRefreshing,
                    onRefresh = viewModel::refresh,
                    indicatorTopOffset = contentTopOffset,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(predictiveBackMod)
                        .appBackdropSource(pageBackdrop)
                ) {
                    when {
                        state.isInitialLoading && state.items.isEmpty() -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                AppCircularProgressIndicator()
                            }
                        }

                        state.items.isEmpty() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = stringResource(R.string.drive_empty_folder),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (state.isRefreshing) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = stringResource(R.string.drive_rechecking),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.outline
                                        )
                                    }
                                }
                            }
                        }

                        state.displayMode == DriveDisplayMode.GRID -> {
                            val isMiuix = LocalUiStyle.current == UiStyle.MIUIX
                            val gridSpacing = if (isMiuix) 10.dp else 8.dp
                            val estimatedCellWidthDp = ((screenWidthDp - 24f) / gridColumns.coerceAtLeast(1))
                            val gridPinchModifier = Modifier.pointerInput(Unit) {
                                awaitEachGesture {
                                    var accumulatedZoom = 1.0f
                                    var pinchingStarted = false
                                    try {
                                        while (true) {
                                            val event = awaitPointerEvent(PointerEventPass.Initial)
                                            val activePointers = event.changes.filter { it.pressed }
                                            if (activePointers.size >= 2) {
                                                if (!pinchingStarted) {
                                                    pinchingStarted = true
                                                    isPinchingGrid = true
                                                }
                                                val zoomChange = event.calculateZoom()
                                                accumulatedZoom *= zoomChange
                                                event.changes.forEach { change ->
                                                    change.consume()
                                                }
                                                val curCols = latestGridColumns
                                                val newCols = when {
                                                    accumulatedZoom > 1.22f && curCols > latestMinGridCols -> curCols - 1
                                                    accumulatedZoom < 0.80f && curCols < latestMaxGridCols -> curCols + 1
                                                    else -> null
                                                }
                                                if (newCols != null) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    viewModel.setDriveGridColumns(newCols)
                                                    accumulatedZoom = 1.0f
                                                }
                                            } else if (pinchingStarted || activePointers.isEmpty()) {
                                                break
                                            }
                                        }
                                    } finally {
                                        if (pinchingStarted) {
                                            isPinchingGrid = false
                                        }
                                    }
                                }
                            }
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(gridColumns),
                                state = gridState,
                                userScrollEnabled = !isPinchingGrid,
                                contentPadding = PaddingValues(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = contentTopOffset + 8.dp,
                                    bottom = contentBottomOffset + 88.dp
                                ),
                                horizontalArrangement = Arrangement.spacedBy(gridSpacing),
                                verticalArrangement = Arrangement.spacedBy(gridSpacing),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(gridPinchModifier)
                                    .then(
                                        when {
                                            isOneUi -> oneUiScrollBehavior.attachScrollModifier(Modifier)
                                            isMiuix -> Modifier.scrollEndHaptic().overScrollVertical()
                                            else -> Modifier
                                        }
                                    )
                            ) {
                        items(
                            items = state.items,
                            key = { it.drivewsid },
                            contentType = { if (it.isContainer) "container" else "file" }
                        ) { item ->
                            val taskState = state.downloadTasks[item.drivewsid]
                            val isIWork = isIWorkFile(item)
                            val isSelectable = item.type != DriveItemEntity.TYPE_APP_LIBRARY
                            val isSelected = item.drivewsid in state.selectedIds
                            DriveGridItem(
                                item = item,
                                imageLoader = imageLoader,
                                cellWidthDp = estimatedCellWidthDp,
                                selectionMode = state.isSelectionMode,
                                isSelected = isSelected,
                                onClick = {
                                    if (state.isSelectionMode) {
                                        if (isSelectable) viewModel.toggleSelection(item.drivewsid)
                                    } else if (item.isContainer) {
                                        saveCurrentScrollPosition(state.currentDrivewsid)
                                        viewModel.enter(item)
                                    } else {
                                        viewModel.previewItem(item, context)
                                    }
                                },
                                onLongClick = if (isSelectable) {
                                    {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        viewModel.toggleSelection(item.drivewsid)
                                    }
                                } else {
                                    null
                                },
                                onDownloadClick = { viewModel.downloadItemToDownloads(item) },
                                onCancelClick = { viewModel.cancelDownload(item.drivewsid) },
                                onRenameClick = { renameTargetItem = item },
                                onMoveClick = {
                                    viewModel.loadContainersForMove()
                                    moveTargetItems = listOf(item)
                                },
                                onDeleteClick = { deleteTargetItems = listOf(item) },
                                onShareClick = { viewModel.shareItem(item, context) },
                                onIWorkWebClick = if (isIWork) { { viewModel.openIWorkWebSuite(item) } } else null,
                                taskState = taskState
                            )
                        }
                    }
                }

                        else -> {
                            val style = LocalUiStyle.current
                            val isMiuix = style == UiStyle.MIUIX
                            val isOneUi = style == UiStyle.ONE_UI
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(
                                    top = contentTopOffset + if (isMiuix || isOneUi) 8.dp else 0.dp,
                                    bottom = contentBottomOffset + 88.dp
                                ),
                                verticalArrangement = if (isMiuix) Arrangement.spacedBy(8.dp) else Arrangement.Top,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(
                                        when {
                                            isOneUi -> oneUiScrollBehavior.attachScrollModifier(Modifier)
                                            isMiuix -> Modifier.scrollEndHaptic().overScrollVertical()
                                            else -> Modifier
                                        }
                                    )
                            ) {
                                items(
                                    count = state.items.size,
                                    key = { state.items[it].drivewsid },
                                    contentType = { if (state.items[it].isContainer) "container" else "file" }
                                ) { index ->
                                    val item = state.items[index]
                                    val taskState = state.downloadTasks[item.drivewsid]
                                    val isIWork = isIWorkFile(item)
                                    val isSelectable = item.type != DriveItemEntity.TYPE_APP_LIBRARY
                                    val isSelected = item.drivewsid in state.selectedIds
                                    val rowClick = {
                                        if (state.isSelectionMode) {
                                            if (isSelectable) viewModel.toggleSelection(item.drivewsid)
                                        } else if (item.isContainer) {
                                            saveCurrentScrollPosition(state.currentDrivewsid)
                                            viewModel.enter(item)
                                        } else {
                                            viewModel.previewItem(item, context)
                                        }
                                    }
                                    val rowLongClick: (() -> Unit)? = if (isSelectable) {
                                        {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            viewModel.toggleSelection(item.drivewsid)
                                        }
                                    } else {
                                        null
                                    }
                                    when {
                                        isMiuix -> {
                                            AppGroupedCard(
                                                modifier = Modifier.padding(horizontal = 12.dp)
                                            ) {
                                                DriveItemRow(
                                                    item = item,
                                                    imageLoader = imageLoader,
                                                    selectionMode = state.isSelectionMode,
                                                    isSelected = isSelected,
                                                    onClick = rowClick,
                                                    onLongClick = rowLongClick,
                                                    onDownloadClick = { viewModel.downloadItemToDownloads(item) },
                                                    onCancelClick = { viewModel.cancelDownload(item.drivewsid) },
                                                    onRenameClick = { renameTargetItem = item },
                                                    onMoveClick = {
                                                        viewModel.loadContainersForMove()
                                                        moveTargetItems = listOf(item)
                                                    },
                                                    onDeleteClick = { deleteTargetItems = listOf(item) },
                                                    onShareClick = { viewModel.shareItem(item, context) },
                                                    onIWorkWebClick = if (isIWork) { { viewModel.openIWorkWebSuite(item) } } else null,
                                                    taskState = taskState
                                                )
                                            }
                                        }

                                        isOneUi -> {
                                            // Samsung My Files continuous 26dp Focus Block with O(1) LazyColumn recycling
                                            val radius = app.acloudroid.qwq.ui.theme.OneUITokens.CardCornerRadius
                                            val isFirst = index == 0
                                            val isLast = index == state.items.lastIndex
                                            val rowShape = when {
                                                isFirst && isLast -> RoundedCornerShape(radius)
                                                isFirst -> RoundedCornerShape(topStart = radius, topEnd = radius)
                                                isLast -> RoundedCornerShape(bottomStart = radius, bottomEnd = radius)
                                                else -> androidx.compose.ui.graphics.RectangleShape
                                            }
                                            Surface(
                                                shape = rowShape,
                                                color = MaterialTheme.colorScheme.surfaceContainer,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 20.dp)
                                            ) {
                                                Column {
                                                    DriveItemRow(
                                                        item = item,
                                                        imageLoader = imageLoader,
                                                        selectionMode = state.isSelectionMode,
                                                        isSelected = isSelected,
                                                        onClick = rowClick,
                                                        onLongClick = rowLongClick,
                                                        onDownloadClick = { viewModel.downloadItemToDownloads(item) },
                                                        onCancelClick = { viewModel.cancelDownload(item.drivewsid) },
                                                        onRenameClick = { renameTargetItem = item },
                                                        onMoveClick = {
                                                            viewModel.loadContainersForMove()
                                                            moveTargetItems = listOf(item)
                                                        },
                                                        onDeleteClick = { deleteTargetItems = listOf(item) },
                                                        onShareClick = { viewModel.shareItem(item, context) },
                                                        onIWorkWebClick = if (isIWork) { { viewModel.openIWorkWebSuite(item) } } else null,
                                                        taskState = taskState
                                                    )
                                                    if (!isLast) {
                                                        HorizontalDivider(
                                                            modifier = Modifier.padding(
                                                                horizontal = app.acloudroid.qwq.ui.theme.OneUITokens.DividerInset
                                                            ),
                                                            thickness = app.acloudroid.qwq.ui.theme.OneUITokens.DividerThickness,
                                                            color = MaterialTheme.colorScheme.outlineVariant
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        else -> {
                                            DriveItemRow(
                                                item = item,
                                                imageLoader = imageLoader,
                                                selectionMode = state.isSelectionMode,
                                                isSelected = isSelected,
                                                onClick = rowClick,
                                                onLongClick = rowLongClick,
                                                onDownloadClick = { viewModel.downloadItemToDownloads(item) },
                                                onCancelClick = { viewModel.cancelDownload(item.drivewsid) },
                                                onRenameClick = { renameTargetItem = item },
                                                onMoveClick = {
                                                    viewModel.loadContainersForMove()
                                                    moveTargetItems = listOf(item)
                                                },
                                                onDeleteClick = { deleteTargetItems = listOf(item) },
                                                onShareClick = { viewModel.shareItem(item, context) },
                                                onIWorkWebClick = if (isIWork) { { viewModel.openIWorkWebSuite(item) } } else null,
                                                taskState = taskState
                                            )
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 72.dp),
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
            }
                }
                }

                // Banners float cleanly below the top bar above appBackdropSource
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .then(if (blurScrollUnder) Modifier.padding(top = topInset) else Modifier)
                        .onSizeChanged { bannerHeightPx = it.height }
                ) {
                    if (state.isSyncing) {
                        AppLinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                        )
                    }

                    if (state.activeUploads.isNotEmpty()) {
                        DriveUploadBanner(
                            activeUploads = state.activeUploads,
                            onCancelUpload = viewModel::cancelUpload,
                            onRetryUpload = viewModel::retryUpload
                        )
                    }

                    state.lastSyncSummary?.let { summary ->
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp)
                        )
                    }

                    state.errorMessage?.let { message ->
                        DriveErrorBanner(message = message, onDismiss = viewModel::dismissError)
                    }

                    state.downloadMessage?.let { message ->
                        DriveNoticeBanner(message = message, onDismiss = viewModel::dismissDownloadMessage)
                    }
                }

                AnimatedVisibility(
                    visible = state.displayMode == DriveDisplayMode.GRID && isPinchingGrid,
                    enter = fadeIn(animationSpec = tween(120)) + scaleIn(initialScale = 0.85f),
                    exit = fadeOut(animationSpec = tween(150)) + scaleOut(targetScale = 0.85f),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = contentTopOffset + 12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.95f),
                        tonalElevation = 6.dp,
                        shadowElevation = 4.dp
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.GridView,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.photos_grid_columns_count, gridColumns),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                val selectedItems = remember(state.items, state.selectedIds) {
                    if (state.selectedIds.isEmpty()) emptyList()
                    else state.items.filter { it.drivewsid in state.selectedIds }
                }

                if (!state.isSelectionMode && !state.isSearchActive) {
                    AppFloatingActionButton(
                        onClick = {
                            val sessionManager = container.sessionManager
                            val isChina = sessionManager.isChinaMainland()
                            val hasShownNotice = sessionManager.hasShownChinaUploadNotice()
                            if (isChina && !hasShownNotice) {
                                showChinaUploadLimitDialog = true
                            } else {
                                filePickerLauncher.launch("*/*")
                            }
                        },
                        tooltip = stringResource(R.string.drive_action_upload),
                        tooltipPreferAbove = true,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(bottom = contentBottomOffset)
                            .padding(24.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.add(),
                            contentDescription = stringResource(R.string.drive_action_upload)
                        )
                    }
                }

                AnimatedVisibility(
                    visible = state.isSelectionMode && selectedItems.isNotEmpty(),
                    enter = fadeIn(tween(150)) + expandVertically(),
                    exit = fadeOut(tween(120)) + shrinkVertically(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = contentBottomOffset + 12.dp, start = 16.dp, end = 16.dp)
                ) {
                    DriveBatchActionBar(
                        selectedItems = selectedItems,
                        onDownload = { viewModel.downloadItemsToDownloads(selectedItems) },
                        onMove = {
                            viewModel.loadContainersForMove()
                            moveTargetItems = selectedItems
                        },
                        onDelete = { deleteTargetItems = selectedItems }
                    )
                }

                // Mount D7 Overlays
                state.previewingItem?.let { previewItem ->
                    DriveMediaViewer(
                        item = previewItem,
                        repository = repository,
                        onDismiss = viewModel::closePreview
                    )
                }

                state.documentPreviewItem?.let { docItem ->
                    DriveDocumentViewer(
                        item = docItem,
                        repository = repository,
                        onDownloadClick = { viewModel.downloadItemToDownloads(docItem) },
                        onShareClick = { viewModel.shareItem(docItem, context) },
                        onOpenExternal = { file -> viewModel.openItemExternally(docItem, context, file) },
                        onDismiss = viewModel::closePreview
                    )
                }

                state.webIWorkItem?.let { webItem ->
                    val sessionManager = container.sessionManager
                    DriveIWorkWebDialog(
                        item = webItem,
                        isChinaMainland = sessionManager.isChinaMainland(),
                        onDismiss = viewModel::closePreview
                    )
                }
            }
        }
    }

        if (trashState.isOpen) {
            DriveTrashOverlay(
                state = trashState,
                imageLoader = imageLoader,
                contentPadding = contentPadding,
                onClose = viewModel::closeTrash,
                onRefresh = viewModel::refreshTrash,
                onEnterFolder = viewModel::enterTrashFolder,
                onGoUp = { viewModel.goUpTrash() },
                onCrumbClick = viewModel::navigateToTrashCrumb,
                onToggleSelect = viewModel::toggleTrashSelection,
                onSelectAll = viewModel::selectAllTrash,
                onClearSelection = viewModel::clearTrashSelection,
                onRecoverItems = viewModel::recoverTrashItems,
                onPermanentlyDeleteItems = viewModel::permanentlyDeleteTrashItems,
                onDismissError = viewModel::dismissTrashError,
                onDismissNotice = viewModel::dismissTrashNotice
            )
        }
    }

    if (createFolderTarget) {
        CreateFolderDialog(
            onDismiss = { createFolderTarget = false },
            onConfirm = { folderName ->
                createFolderTarget = false
                viewModel.createFolder(folderName)
            }
        )
    }

    renameTargetItem?.let { item ->
        RenameDialog(
            item = item,
            onDismiss = { renameTargetItem = null },
            onConfirm = { newName ->
                renameTargetItem = null
                viewModel.renameItem(item, newName)
            }
        )
    }

    if (moveTargetItems.isNotEmpty()) {
        val containers by viewModel.allContainers.collectAsStateWithLifecycle()
        val targets = moveTargetItems
        MoveDialog(
            items = targets,
            allContainers = containers,
            currentFolderId = state.currentDrivewsid,
            onDismiss = { moveTargetItems = emptyList() },
            onConfirm = { targetDrivewsId ->
                moveTargetItems = emptyList()
                viewModel.moveItems(targets, targetDrivewsId)
            }
        )
    }

    if (deleteTargetItems.isNotEmpty()) {
        val targets = deleteTargetItems
        DeleteConfirmDialog(
            items = targets,
            onDismiss = { deleteTargetItems = emptyList() },
            onConfirm = {
                deleteTargetItems = emptyList()
                viewModel.deleteItems(targets)
            }
        )
    }

    if (showChinaUploadLimitDialog) {
        ChinaUploadNoticeDialog(
            onDismiss = { showChinaUploadLimitDialog = false },
            onContinue = {
                container.sessionManager.setHasShownChinaUploadNotice(true)
                showChinaUploadLimitDialog = false
                filePickerLauncher.launch("*/*")
            }
        )
    }
}

private fun isIWorkFile(item: DriveItemEntity): Boolean {
    val ext = item.extension?.lowercase()?.trim() ?: ""
    val name = item.name.lowercase()
    return ext == "pages" || ext == "numbers" || ext == "key" || ext == "keynote" ||
        name.contains("pages") || name.contains("numbers") || name.contains("keynote")
}

@Composable
private fun DriveHeader(
    state: DriveUiState,
    onGoUp: (() -> Unit)? = null,
    scrollBehavior: AppTopBarScrollBehavior? = null,
    onCrumbClick: (Int) -> Unit,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onRefresh: () -> Unit,
    onSync: () -> Unit,
    onCreateFolderClick: () -> Unit,
    onOpenTrashClick: () -> Unit,
    onSetDisplayMode: (DriveDisplayMode) -> Unit,
    onSetSortField: (DriveSortField) -> Unit,
    onToggleSortOrder: () -> Unit
) {
    if (state.isSelectionMode) {
        val selectableCount = state.items.count { it.type != DriveItemEntity.TYPE_APP_LIBRARY }
        val allSelected = selectableCount > 0 && state.selectedIds.size >= selectableCount
        AppSmallTopBar(
            title = stringResource(R.string.drive_selected_count, state.selectedIds.size),
            navigationIcon = {
                AppIconButton(
                    onClick = onClearSelection,
                    tooltip = stringResource(R.string.action_cancel)
                ) {
                    Icon(AppIcons.close(), contentDescription = stringResource(R.string.action_cancel))
                }
            },
            actions = {
                AppTextActionButton(
                    text = stringResource(
                        if (allSelected) R.string.drive_trash_action_deselect_all else R.string.drive_trash_action_select_all
                    ),
                    onClick = if (allSelected) onClearSelection else onSelectAll
                )
            }
        )
        return
    }

    if (state.isSearchActive) {
        AppSmallTopBar(
            title = stringResource(R.string.drive_search_title),
            navigationIcon = {
                AppIconButton(
                    onClick = onCloseSearch,
                    tooltip = stringResource(R.string.action_back)
                ) {
                    Icon(AppIcons.back(), contentDescription = stringResource(R.string.action_back))
                }
            },
            bottomContent = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    AppTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = stringResource(R.string.drive_search_hint),
                        singleLine = true,
                        trailingIcon = if (state.searchQuery.isNotEmpty()) {
                            {
                                AppIconButton(
                                    onClick = { onSearchQueryChange("") },
                                    tooltip = stringResource(R.string.action_close)
                                ) {
                                    Icon(AppIcons.close(), contentDescription = stringResource(R.string.action_close))
                                }
                            }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        )
        return
    }

    var sortMenuExpanded by remember { mutableStateOf(false) }
    var moreMenuExpanded by remember { mutableStateOf(false) }
    val style = LocalUiStyle.current
    val isMiuix = style == UiStyle.MIUIX || style == UiStyle.ONE_UI

    val sortMenuItems = DriveSortField.entries.map { field ->
        AppPopupMenuItem(
            label = stringResource(field.labelRes),
            selected = state.sortField == field,
            onClick = { onSetSortField(field) }
        )
    } + AppPopupMenuItem(
        label = stringResource(
            R.string.drive_sort_order_format,
            if (state.sortOrder == DriveSortOrder.ASCENDING) stringResource(R.string.drive_sort_order_asc) else stringResource(R.string.drive_sort_order_desc)
        ),
        icon = if (state.sortOrder == DriveSortOrder.ASCENDING) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
        dividerBefore = true,
        onClick = onToggleSortOrder
    )

    val moreMenuItems = listOf(
        AppPopupMenuItem(
            label = stringResource(R.string.drive_action_sync),
            icon = Icons.Default.Sync,
            enabled = !state.isSyncing,
            onClick = onSync
        ),
        AppPopupMenuItem(
            label = stringResource(R.string.drive_action_refresh_all),
            icon = AppIcons.refresh(),
            enabled = !state.isRefreshing,
            onClick = onRefresh
        ),
        AppPopupMenuItem(
            label = stringResource(R.string.drive_action_trash),
            icon = AppIcons.delete(),
            dividerBefore = true,
            onClick = onOpenTrashClick
        )
    )

    val headerActions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        AppIconButton(
            onClick = onOpenSearch,
            tooltip = stringResource(R.string.drive_search_title)
        ) {
            Icon(
                imageVector = AppIcons.search(),
                contentDescription = stringResource(R.string.drive_search_title)
            )
        }

        AppIconButton(
            onClick = {
                val newMode = if (state.displayMode == DriveDisplayMode.LIST) {
                    DriveDisplayMode.GRID
                } else {
                    DriveDisplayMode.LIST
                }
                onSetDisplayMode(newMode)
            },
            tooltip = stringResource(R.string.drive_action_switch_view)
        ) {
            Icon(
                imageVector = if (state.displayMode == DriveDisplayMode.LIST) AppIcons.gridView() else AppIcons.listView(),
                contentDescription = stringResource(R.string.drive_action_switch_view)
            )
        }

        Box {
            AppIconButton(
                onClick = { sortMenuExpanded = true },
                tooltip = stringResource(R.string.drive_action_sort)
            ) {
                Icon(AppIcons.sort(), contentDescription = stringResource(R.string.drive_action_sort))
            }
            AppPopupMenu(
                expanded = sortMenuExpanded,
                onDismissRequest = { sortMenuExpanded = false },
                items = sortMenuItems
            )
        }

        AppIconButton(
            onClick = onCreateFolderClick,
            tooltip = stringResource(R.string.drive_action_new_folder)
        ) {
            Icon(AppIcons.addFolder(), contentDescription = stringResource(R.string.drive_action_new_folder))
        }

        Box {
            AppIconButton(
                onClick = { moreMenuExpanded = true },
                tooltip = stringResource(R.string.drive_action_more)
            ) {
                Icon(AppIcons.more(), contentDescription = stringResource(R.string.drive_action_more))
            }
            AppPopupMenu(
                expanded = moreMenuExpanded,
                onDismissRequest = { moreMenuExpanded = false },
                items = moreMenuItems
            )
        }
    }

    val breadcrumbs: @Composable () -> Unit = {
        if (state.trail.size > 1) {
            LazyRow(
                modifier = Modifier.padding(
                    horizontal = if (style == UiStyle.ONE_UI) 20.dp else 16.dp,
                    vertical = 4.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(state.trail.size) { index ->
                    val crumb = state.trail[index]
                    val isLast = index == state.trail.lastIndex
                    val onM1Bar = style == UiStyle.MATERIAL1
                    val barFg = androidx.compose.material3.LocalContentColor.current
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = crumb.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = when {
                                onM1Bar && isLast -> barFg
                                onM1Bar -> barFg.copy(alpha = 0.72f)
                                isLast -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.primary
                            },
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(if (onM1Bar) 2.dp else 4.dp))
                                .clickable(enabled = !isLast) { onCrumbClick(index) }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                        if (!isLast) {
                            Icon(
                                AppIcons.chevronRight(),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (onM1Bar) barFg.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                }
            }
        }
    }

    when (style) {
        UiStyle.ONE_UI -> {
            AppLargeTopBar(
                title = state.currentName,
                navigationIcon = {
                    if (onGoUp != null) {
                        AppIconButton(onClick = onGoUp) {
                            Icon(
                                AppIcons.back(),
                                contentDescription = stringResource(R.string.action_back)
                            )
                        }
                    }
                },
                actions = headerActions,
                bottomContent = breadcrumbs,
                scrollBehavior = scrollBehavior
            )
        }

        UiStyle.MIUIX, UiStyle.MATERIAL, UiStyle.MATERIAL1 -> {
            AppSmallTopBar(
                title = state.currentName,
                navigationIcon = {
                    if (onGoUp != null) {
                        AppIconButton(onClick = onGoUp) {
                            Icon(
                                AppIcons.back(),
                                contentDescription = stringResource(R.string.action_back)
                            )
                        }
                    }
                },
                actions = headerActions,
                bottomContent = breadcrumbs
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DriveItemRow(
    item: DriveItemEntity,
    imageLoader: coil.ImageLoader,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onDownloadClick: () -> Unit,
    onCancelClick: () -> Unit,
    onRenameClick: () -> Unit,
    onMoveClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onShareClick: () -> Unit,
    onIWorkWebClick: (() -> Unit)? = null,
    taskState: DriveDownloadTaskState? = null
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) {
                    Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
                } else {
                    Modifier
                }
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            val isSelectable = item.type != DriveItemEntity.TYPE_APP_LIBRARY
            Icon(
                imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = when {
                    !isSelectable -> MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                    isSelected -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(12.dp))
        }
        DriveItemIcon(item = item, imageLoader = imageLoader)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.displayName,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val sub = subtitleFor(item)
            if (sub.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (taskState?.status == DownloadStatus.DOWNLOADING) {
                Spacer(Modifier.height(4.dp))
                val progress = (taskState.progressPercent / 100f).coerceIn(0f, 1f)
                AppLinearProgressIndicator(
                    progress = progress,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (!selectionMode) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (taskState?.status == DownloadStatus.DOWNLOADING || taskState?.status == DownloadStatus.QUEUED) {
                AppActionTooltip(label = stringResource(R.string.drive_action_cancel_dl)) {
                    IconButton(onClick = onCancelClick) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.drive_action_cancel_dl),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            } else {
                if (item.isDownloadable) {
                    AppIconButton(
                        onClick = onDownloadClick,
                        tooltip = stringResource(R.string.drive_action_dl_item)
                    ) {
                        Icon(
                            imageVector = AppIcons.download(),
                            contentDescription = stringResource(R.string.drive_action_dl_item),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Box {
                    AppIconButton(
                        onClick = { menuExpanded = true },
                        tooltip = stringResource(R.string.drive_action_more)
                    ) {
                        Icon(
                            AppIcons.more(),
                            contentDescription = stringResource(R.string.drive_action_more),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (menuExpanded) {
                        val itemMenu = buildDriveItemMenuItems(
                            item = item,
                            onClick = onClick,
                            onDownloadClick = onDownloadClick,
                            onShareClick = onShareClick,
                            onIWorkWebClick = onIWorkWebClick,
                            onRenameClick = onRenameClick,
                            onMoveClick = onMoveClick,
                            onDeleteClick = onDeleteClick
                        )
                        AppPopupMenu(
                            expanded = true,
                            onDismissRequest = { menuExpanded = false },
                            items = itemMenu
                        )
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun buildDriveItemMenuItems(
    item: DriveItemEntity,
    onClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onShareClick: () -> Unit,
    onIWorkWebClick: (() -> Unit)?,
    onRenameClick: () -> Unit,
    onMoveClick: () -> Unit,
    onDeleteClick: () -> Unit
): List<AppPopupMenuItem> {
    val result = mutableListOf<AppPopupMenuItem>()
    if (item.isDownloadable) {
        result += AppPopupMenuItem(
            label = stringResource(R.string.drive_action_preview),
            icon = Icons.Default.Visibility,
            onClick = onClick
        )
        result += AppPopupMenuItem(
            label = stringResource(R.string.drive_action_download),
            icon = AppIcons.download(),
            onClick = onDownloadClick
        )
        result += AppPopupMenuItem(
            label = stringResource(R.string.drive_action_share),
            icon = AppIcons.share(),
            onClick = onShareClick
        )
        if (onIWorkWebClick != null) {
            result += AppPopupMenuItem(
                label = stringResource(R.string.drive_action_iwork),
                icon = Icons.Default.Language,
                onClick = onIWorkWebClick
            )
        }
    }
    result += AppPopupMenuItem(
        label = stringResource(R.string.drive_action_rename),
        icon = AppIcons.edit(),
        dividerBefore = item.isDownloadable,
        onClick = onRenameClick
    )
    result += AppPopupMenuItem(
        label = stringResource(R.string.drive_action_move),
        icon = AppIcons.moveFile(),
        onClick = onMoveClick
    )
    result += AppPopupMenuItem(
        label = stringResource(R.string.drive_action_move_to_trash),
        icon = AppIcons.delete(),
        onClick = onDeleteClick
    )
    return result
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DriveGridItem(
    item: DriveItemEntity,
    imageLoader: coil.ImageLoader,
    cellWidthDp: Float = 120f,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onDownloadClick: () -> Unit,
    onCancelClick: () -> Unit,
    onRenameClick: () -> Unit,
    onMoveClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onShareClick: () -> Unit,
    onIWorkWebClick: (() -> Unit)? = null,
    taskState: DriveDownloadTaskState? = null
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val useSurfaceCard = LocalUiStyle.current != UiStyle.MATERIAL1
    val isCompactTile = cellWidthDp < 105f
    val isUltraDenseTile = cellWidthDp < 84f
    val tilePadding = if (isCompactTile) 6.dp else 10.dp
    val iconBoxHeight = if (isUltraDenseTile) 44.dp else if (isCompactTile) 54.dp else 72.dp
    val mediaIconSize = if (isUltraDenseTile) 40.dp else if (isCompactTile) 48.dp else 64.dp
    val fileIconSize = if (isUltraDenseTile) 36.dp else if (isCompactTile) 42.dp else 56.dp
    val actionButtonSize = if (isCompactTile) 26.dp else 32.dp
    val actionIconSize = if (isCompactTile) 15.dp else 18.dp
    val isSelectable = item.type != DriveItemEntity.TYPE_APP_LIBRARY

    AppGroupedCard(
        containerColor = when {
            isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            useSurfaceCard -> null
            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        },
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) {
                    Modifier.border(
                        width = 1.5.dp,
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(
                            when (LocalUiStyle.current) {
                                UiStyle.MATERIAL1 -> 2.dp
                                UiStyle.ONE_UI -> 26.dp
                                UiStyle.MATERIAL -> 20.dp
                                UiStyle.MIUIX -> 16.dp
                            }
                        )
                    )
                } else {
                    Modifier
                }
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick
                )
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(tilePadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(iconBoxHeight),
                contentAlignment = Alignment.Center
            ) {
                DriveItemLargeIcon(
                    item = item,
                    imageLoader = imageLoader,
                    mediaSize = mediaIconSize,
                    iconSize = fileIconSize
                )
            }

            Spacer(Modifier.height(4.dp))

            Text(
                text = item.displayName,
                style = if (isCompactTile) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            val sub = subtitleFor(item)
            if (sub.isNotBlank() && !isUltraDenseTile) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }

            if (taskState?.status == DownloadStatus.DOWNLOADING) {
                Spacer(Modifier.height(4.dp))
                val progress = (taskState.progressPercent / 100f).coerceIn(0f, 1f)
                AppLinearProgressIndicator(
                    progress = progress,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (!selectionMode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (taskState?.status == DownloadStatus.DOWNLOADING || taskState?.status == DownloadStatus.QUEUED) {
                    AppIconButton(
                        onClick = onCancelClick,
                        modifier = Modifier.size(actionButtonSize),
                        tooltip = stringResource(R.string.drive_action_cancel_dl)
                    ) {
                        Icon(
                            imageVector = AppIcons.close(),
                            contentDescription = stringResource(R.string.drive_action_cancel_dl),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(actionIconSize)
                        )
                    }
                } else {
                    if (item.isDownloadable && !isUltraDenseTile) {
                        AppIconButton(
                            onClick = onDownloadClick,
                            modifier = Modifier.size(actionButtonSize),
                            tooltip = stringResource(R.string.drive_action_dl_item)
                        ) {
                            Icon(
                                imageVector = AppIcons.download(),
                                contentDescription = stringResource(R.string.drive_action_dl_item),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(actionIconSize)
                            )
                        }
                    }
                    Box {
                        AppIconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.size(actionButtonSize),
                            tooltip = stringResource(R.string.drive_action_more)
                        ) {
                            Icon(
                                AppIcons.more(),
                                contentDescription = stringResource(R.string.drive_action_more),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(actionIconSize)
                            )
                        }
                        if (menuExpanded) {
                            val itemMenu = buildDriveItemMenuItems(
                                item = item,
                                onClick = onClick,
                                onDownloadClick = onDownloadClick,
                                onShareClick = onShareClick,
                                onIWorkWebClick = onIWorkWebClick,
                                onRenameClick = onRenameClick,
                                onMoveClick = onMoveClick,
                                onDeleteClick = onDeleteClick
                            )
                            AppPopupMenu(
                                expanded = true,
                                onDismissRequest = { menuExpanded = false },
                                items = itemMenu
                            )
                        }
                    }
                }
            }
            }
        }
        if (selectionMode && isSelectable) {
            Icon(
                imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(20.dp)
            )
        }
        }
    }
}

@Composable
private fun DriveItemLargeIcon(
    item: DriveItemEntity,
    imageLoader: coil.ImageLoader,
    mediaSize: androidx.compose.ui.unit.Dp = 64.dp,
    iconSize: androidx.compose.ui.unit.Dp = 56.dp
) {
    val ext = item.extension?.lowercase()?.trim() ?: ""
    val isMedia = !item.isContainer && isMediaDriveItem(ext)
    if (isMedia) {
        DriveMediaThumbnail(
            item = item,
            ext = ext,
            imageLoader = imageLoader,
            cornerRadius = 8.dp,
            modifier = Modifier.size(mediaSize),
            fallbackModifier = Modifier.size(iconSize)
        )
    } else {
        DriveItemIcon(item = item, imageLoader = imageLoader, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun DriveMediaThumbnail(
    item: DriveItemEntity,
    ext: String,
    imageLoader: coil.ImageLoader,
    cornerRadius: androidx.compose.ui.unit.Dp,
    modifier: Modifier,
    fallbackModifier: Modifier = modifier
) {
    val context = LocalContext.current
    val repository = rememberAppContainer().driveRepository
    val isVideo = isVideoDriveItem(ext)

    var thumbData by remember(item.drivewsid) { mutableStateOf<Any?>(null) }
    var loadFailed by remember(item.drivewsid) { mutableStateOf(false) }
    var loadSucceeded by remember(item.drivewsid) { mutableStateOf(false) }

    LaunchedEffect(item.drivewsid) {
        loadFailed = false
        loadSucceeded = false
        thumbData = repository.resolveMediaThumbnail(item) ?: item.iconUrl
    }

    val resolvedData = thumbData
    if (resolvedData != null && !loadFailed) {
        val thumbKey = "drive_thumb_${item.drivewsid}"
        val request = remember(resolvedData, thumbKey) {
            ImageRequest.Builder(context)
                .data(resolvedData)
                .size(256)
                .memoryCacheKey(thumbKey)
                .diskCacheKey(thumbKey)
                .crossfade(true)
                .build()
        }
        Box(
            modifier = modifier.clip(RoundedCornerShape(cornerRadius)),
            contentAlignment = Alignment.Center
        ) {
            if (!loadSucceeded) {
                DriveFallbackFileIcon(ext = ext, modifier = fallbackModifier)
            }
            AsyncImage(
                model = request,
                imageLoader = imageLoader,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                onSuccess = { loadSucceeded = true },
                onError = { loadFailed = true },
                modifier = Modifier.fillMaxSize()
            )
            if (isVideo && loadSucceeded) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .size(18.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.58f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = androidx.compose.ui.graphics.Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
    } else {
        DriveFallbackFileIcon(ext = ext, modifier = fallbackModifier)
    }
}

@Composable
internal fun DriveItemIcon(
    item: DriveItemEntity,
    imageLoader: coil.ImageLoader,
    modifier: Modifier = Modifier.size(40.dp)
) {
    val context = LocalContext.current
    val iconUrl = item.iconUrl
    val ext = item.extension?.lowercase()?.trim() ?: ""

    when {
        item.type == DriveItemEntity.TYPE_APP_LIBRARY && !iconUrl.isNullOrBlank() -> {
            val iconKey = remember(iconUrl) {
                "drive_icon_${app.acloudroid.qwq.feature.drive.data.image.DriveIconFetcher.stableCacheKey(iconUrl)}"
            }
            val request = remember(iconUrl, iconKey) {
                ImageRequest.Builder(context)
                    .data(iconUrl)
                    .size(256)
                    .memoryCacheKey(iconKey)
                    .diskCacheKey(iconKey)
                    .crossfade(true)
                    .build()
            }
            var iconLoaded by remember(iconUrl) { mutableStateOf(false) }
            Box(modifier = modifier, contentAlignment = Alignment.Center) {
                if (!iconLoaded) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = stringResource(R.string.drive_icon_folder),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxSize()
                    )
                }
                AsyncImage(
                    model = request,
                    imageLoader = imageLoader,
                    contentDescription = item.name,
                    contentScale = ContentScale.Fit,
                    onSuccess = { iconLoaded = true },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        item.isContainer -> {
            Icon(
                imageVector = Icons.Default.Folder,
                contentDescription = stringResource(R.string.drive_icon_folder),
                tint = MaterialTheme.colorScheme.primary,
                modifier = modifier
            )
        }

        isMediaDriveItem(ext) -> {
            DriveMediaThumbnail(
                item = item,
                ext = ext,
                imageLoader = imageLoader,
                cornerRadius = 4.dp,
                modifier = modifier
            )
        }

        else -> {
            DriveFallbackFileIcon(ext = ext, modifier = modifier)
        }
    }
}

@Composable
private fun DriveFallbackFileIcon(
    ext: String,
    modifier: Modifier
) {
    when {
        ext in setOf("jpg", "jpeg", "png", "heic", "heif", "gif", "webp", "bmp") -> {
            Icon(
                imageVector = Icons.Default.Image,
                contentDescription = stringResource(R.string.drive_icon_image),
                tint = MaterialTheme.colorScheme.primary,
                modifier = modifier
            )
        }

        ext in setOf("mp4", "mov", "m4v", "avi", "mkv") -> {
            Icon(
                imageVector = Icons.Default.Movie,
                contentDescription = stringResource(R.string.drive_icon_video),
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = modifier
            )
        }

        ext in setOf("mp3", "m4a", "wav", "flac", "aac") -> {
            Icon(
                imageVector = Icons.Default.AudioFile,
                contentDescription = stringResource(R.string.drive_icon_audio),
                tint = MaterialTheme.colorScheme.secondary,
                modifier = modifier
            )
        }

        ext == "pdf" -> {
            Icon(
                imageVector = Icons.Default.PictureAsPdf,
                contentDescription = "PDF",
                tint = MaterialTheme.colorScheme.error,
                modifier = modifier
            )
        }

        ext in setOf("zip", "tar", "gz", "rar", "7z") -> {
            Icon(
                imageVector = Icons.Default.FolderZip,
                contentDescription = stringResource(R.string.drive_icon_archive),
                tint = MaterialTheme.colorScheme.secondary,
                modifier = modifier
            )
        }

        ext in setOf("pages", "numbers", "key", "keynote", "doc", "docx", "xls", "xlsx", "ppt", "pptx") -> {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Article,
                contentDescription = stringResource(R.string.drive_icon_doc),
                tint = MaterialTheme.colorScheme.primary,
                modifier = modifier
            )
        }

        ext in setOf("txt", "json", "xml", "html", "kt", "java", "py", "md", "c", "cpp") -> {
            Icon(
                imageVector = Icons.Default.Description,
                contentDescription = stringResource(R.string.drive_icon_text),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = modifier
            )
        }

        else -> {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                contentDescription = stringResource(R.string.drive_icon_file),
                tint = MaterialTheme.colorScheme.secondary,
                modifier = modifier
            )
        }
    }
}

internal fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(java.util.Locale.US, "%.1f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> String.format(java.util.Locale.US, "%.0f KB", bytes / (1L shl 10).toDouble())
    bytes > 0 -> "$bytes B"
    else -> ""
}

@Composable
private fun subtitleFor(item: DriveItemEntity): String {
    if (item.isContainer) {
        val count = item.directChildrenCount
        val countUnknown = item.type == DriveItemEntity.TYPE_APP_LIBRARY && !item.childrenFetched && count == 0
        val countText = if (!countUnknown && count >= 0) stringResource(R.string.drive_item_count_suffix, count) else ""
        val modText = item.dateModified ?: ""
        return listOf(countText, modText).filter { it.isNotBlank() }.joinToString(" · ")
    }

    val sizeText = formatSize(item.size)
    val modText = item.dateModified ?: ""
    return listOf(sizeText, modText).filter { it.isNotBlank() }.joinToString(" · ")
}

@Composable
internal fun DriveErrorBanner(message: String, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.drive_action_close_hint))
            }
        }
    }
}

@Composable
internal fun DriveNoticeBanner(message: String, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.drive_action_close_hint))
            }
        }
    }
}

@Composable
private fun DriveUploadBanner(
    activeUploads: List<DriveUploadEntity>,
    onCancelUpload: (Long) -> Unit,
    onRetryUpload: (Long) -> Unit
) {
    if (activeUploads.isEmpty()) return

    var isExpanded by remember { mutableStateOf(false) }

    val preparingList = activeUploads.filter { it.status == DriveUploadStatus.PREPARING }
    val queuedCount = activeUploads.count { it.status == DriveUploadStatus.QUEUED }
    val uploadingList = activeUploads.filter { it.status == DriveUploadStatus.UPLOADING }
    val failedList = activeUploads.filter { it.status == DriveUploadStatus.FAILED }

    val activeCount = preparingList.size + queuedCount + uploadingList.size
    val headline = when {
        failedList.isNotEmpty() && activeCount > 0 ->
            stringResource(R.string.drive_upload_prog_mixed, activeCount, failedList.size)
        failedList.isNotEmpty() ->
            stringResource(R.string.drive_upload_prog_failed, failedList.size)
        uploadingList.isNotEmpty() ->
            stringResource(R.string.drive_upload_prog_uploading, uploadingList.size) +
                if (queuedCount + preparingList.size > 0) stringResource(R.string.drive_upload_prog_queued, queuedCount + preparingList.size) else ""
        preparingList.isNotEmpty() -> {
            val sample = preparingList.firstOrNull()?.speedText?.takeIf { it.isNotBlank() }
            if (preparingList.size == 1 && sample != null) sample
            else stringResource(R.string.drive_upload_prog_preparing, preparingList.size)
        }
        queuedCount > 0 ->
            stringResource(R.string.drive_upload_prog_only_queued, queuedCount)
        else -> ""
    }

    if (headline.isBlank()) return

    val containerColor = if (failedList.isNotEmpty()) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val contentColor = if (failedList.isNotEmpty()) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }

    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isExpanded = !isExpanded }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppCircularProgressIndicator(
                    size = 18.dp,
                    color = contentColor
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = headline,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (isExpanded) stringResource(R.string.drive_upload_collapse) else stringResource(R.string.drive_upload_expand)
                )
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
                ) {
                    HorizontalDivider(
                        color = contentColor.copy(alpha = 0.2f),
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                    activeUploads.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.filename,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val statusText = when (item.status) {
                                    DriveUploadStatus.PREPARING ->
                                        item.speedText?.takeIf { it.isNotBlank() }
                                            ?: stringResource(R.string.drive_upload_status_preparing)
                                    DriveUploadStatus.QUEUED -> stringResource(R.string.drive_upload_status_queued)
                                    DriveUploadStatus.UPLOADING -> {
                                        item.speedText?.takeIf { it.isNotBlank() } ?: run {
                                            val pct = if (item.filesize > 0) ((item.bytesUploaded * 100) / item.filesize).toInt().coerceIn(0, 100) else 0
                                            stringResource(R.string.drive_upload_status_active, pct)
                                        }
                                    }
                                    DriveUploadStatus.FAILED -> {
                                        val cleanErr = app.acloudroid.qwq.util.UploadErrorFormatter
                                            .formatQueueErrorBrief(item.errorMessage)
                                            .ifBlank { stringResource(R.string.drive_upload_status_unknown_err) }
                                        stringResource(R.string.drive_upload_status_failed, cleanErr)
                                    }
                                    DriveUploadStatus.SUCCESS -> stringResource(R.string.drive_upload_status_success)
                                    else -> item.status
                                }
                                Text(
                                    text = statusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = contentColor.copy(alpha = 0.7f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (item.status == DriveUploadStatus.FAILED) {
                                TextButton(onClick = { onRetryUpload(item.id) }) {
                                    Text(stringResource(R.string.drive_upload_retry), color = contentColor)
                                }
                            }
                            AppActionTooltip(label = stringResource(R.string.drive_upload_cancel)) {
                                IconButton(
                                    onClick = { onCancelUpload(item.id) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.drive_upload_cancel),
                                        tint = contentColor,
                                        modifier = Modifier.size(16.dp)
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

@Composable
private fun CreateFolderDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var folderName by remember { mutableStateOf("") }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.drive_modal_new_folder_title),
        confirmText = stringResource(R.string.drive_modal_new_folder_btn),
        confirmEnabled = folderName.isNotBlank(),
        onConfirm = { onConfirm(folderName) },
        dismissText = stringResource(R.string.action_cancel)
    ) {
        AppTextField(
            value = folderName,
            onValueChange = { folderName = it },
            label = stringResource(R.string.drive_modal_new_folder_label),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun RenameDialog(
    item: DriveItemEntity,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf(item.name) }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.drive_action_rename),
        confirmText = stringResource(R.string.action_confirm),
        confirmEnabled = name.isNotBlank() && name != item.name,
        onConfirm = { onConfirm(name) },
        dismissText = stringResource(R.string.action_cancel)
    ) {
        AppTextField(
            value = name,
            onValueChange = { name = it },
            label = stringResource(R.string.drive_modal_rename_label),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

private data class PickerCrumb(
    val drivewsid: String,
    val name: String
)

@Composable
private fun HierarchicalFolderPickerDialog(
    title: String,
    confirmButtonText: String,
    allContainers: List<DriveItemEntity>,
    isLoading: Boolean = false,
    initialFolderId: String = DriveItemEntity.ROOT_DRIVEWSID,
    excludedFolderIds: Set<String> = emptySet(),
    currentParentFolderId: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (folderId: String, folderPath: String, folderName: String) -> Unit
) {
    val defaultRootName = "iCloud Drive"

    var trail by remember(allContainers, initialFolderId) {
        val containerMap = allContainers.associateBy { it.drivewsid }
        val chain = mutableListOf<PickerCrumb>()
        var curr: String? = initialFolderId
        while (curr != null) {
            if (curr == DriveItemEntity.ROOT_DRIVEWSID) {
                chain.add(0, PickerCrumb(DriveItemEntity.ROOT_DRIVEWSID, defaultRootName))
                break
            }
            val c = containerMap[curr]
            if (c != null) {
                chain.add(0, PickerCrumb(c.drivewsid, c.name))
                curr = c.parentDrivewsid
            } else {
                chain.add(0, PickerCrumb(DriveItemEntity.ROOT_DRIVEWSID, defaultRootName))
                break
            }
        }
        if (chain.isEmpty()) {
            chain.add(PickerCrumb(DriveItemEntity.ROOT_DRIVEWSID, defaultRootName))
        }
        mutableStateOf<List<PickerCrumb>>(chain)
    }

    val currentCrumb = trail.last()
    val currentFolderId = currentCrumb.drivewsid
    val currentFolderName = currentCrumb.name

    val currentFolderPath = remember(trail) {
        if (trail.size <= 1) "/" else "/" + trail.drop(1).joinToString("/") { it.name }
    }

    val childFolders = remember(allContainers, currentFolderId, excludedFolderIds) {
        val containerMap = allContainers.associateBy { it.drivewsid }
        fun isExcluded(id: String): Boolean {
            if (excludedFolderIds.isEmpty()) return false
            var curr: String? = id
            while (curr != null) {
                if (curr in excludedFolderIds) return true
                if (curr == DriveItemEntity.ROOT_DRIVEWSID) break
                curr = containerMap[curr]?.parentDrivewsid
            }
            return false
        }

        allContainers.filter { container ->
            container.parentDrivewsid == currentFolderId && !isExcluded(container.drivewsid)
        }.sortedBy { it.name.lowercase() }
    }

    val canConfirm = !isLoading && (currentParentFolderId == null || currentFolderId != currentParentFolderId)

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = title,
        confirmText = confirmButtonText,
        confirmEnabled = canConfirm,
        onConfirm = { onConfirm(currentFolderId, currentFolderPath, currentFolderName) },
        dismissText = stringResource(R.string.action_cancel)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = 8.dp)
        ) {
            if (trail.size > 1) {
                AppActionTooltip(label = stringResource(R.string.drive_modal_move_up)) {
                    IconButton(
                        onClick = { if (trail.size > 1) trail = trail.dropLast(1) },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.drive_modal_move_up),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = currentFolderPath,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                contentAlignment = Alignment.Center
            ) {
                AppCircularProgressIndicator(size = 32.dp)
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Active Target Banner
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.drive_modal_move_current, currentFolderName),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (childFolders.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.drive_modal_move_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                    ) {
                        items(childFolders, key = { it.drivewsid }) { subfolder ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        trail = trail + PickerCrumb(subfolder.drivewsid, subfolder.name)
                                    }
                                    .padding(vertical = 10.dp, horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = subfolder.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = stringResource(R.string.drive_modal_move_enter),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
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
private fun MoveDialog(
    items: List<DriveItemEntity>,
    allContainers: List<DriveItemEntity>,
    currentFolderId: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val title = if (items.size == 1) {
        stringResource(R.string.drive_modal_move_title, items.first().displayName)
    } else {
        stringResource(R.string.drive_modal_move_multi_title, items.size)
    }
    HierarchicalFolderPickerDialog(
        title = title,
        confirmButtonText = stringResource(R.string.drive_modal_move_btn),
        allContainers = allContainers,
        initialFolderId = currentFolderId,
        excludedFolderIds = items.filter { it.isContainer }.map { it.drivewsid }.toSet(),
        currentParentFolderId = items.map { it.parentDrivewsid }.distinct().singleOrNull(),
        onDismiss = onDismiss,
        onConfirm = { folderId, _, _ ->
            onConfirm(folderId)
        }
    )
}

@Composable
private fun DeleteConfirmDialog(
    items: List<DriveItemEntity>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val summary = if (items.size == 1) {
        stringResource(R.string.drive_modal_trash_desc, items.first().displayName)
    } else {
        stringResource(R.string.drive_modal_trash_multi_desc, items.size)
    }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.drive_action_move_to_trash),
        summary = summary,
        confirmText = stringResource(R.string.drive_modal_trash_btn),
        isDestructive = true,
        useFilledConfirmInMaterial = true,
        onConfirm = onConfirm,
        dismissText = stringResource(R.string.action_cancel)
    )
}

@Composable
private fun DriveSearchResultsPane(
    query: String,
    results: List<app.acloudroid.qwq.feature.drive.data.DriveRepository.DriveSearchHit>,
    imageLoader: coil.ImageLoader,
    topPadding: androidx.compose.ui.unit.Dp,
    bottomPadding: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    onClickItem: (DriveItemEntity) -> Unit
) {
    when {
        query.isBlank() -> {
            Box(
                modifier = modifier.padding(top = topPadding, bottom = bottomPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.drive_search_prompt),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        results.isEmpty() -> {
            Box(
                modifier = modifier.padding(top = topPadding, bottom = bottomPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.drive_search_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        else -> {
            LazyColumn(
                modifier = modifier,
                contentPadding = PaddingValues(
                    top = topPadding + 4.dp,
                    bottom = bottomPadding + 24.dp
                )
            ) {
                items(results, key = { it.item.drivewsid }) { hit ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onClickItem(hit.item) }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DriveItemIcon(item = hit.item, imageLoader = imageLoader)
                        Spacer(Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = hit.item.displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = hit.folderPath,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 72.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                }
            }
        }
    }
}

@Composable
private fun DriveBatchActionBar(
    selectedItems: List<DriveItemEntity>,
    onDownload: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit
) {
    val hasDownloadable = selectedItems.any { it.isDownloadable }
    val uiStyle = LocalUiStyle.current
    val shape = when (uiStyle) {
        UiStyle.MATERIAL1 -> RoundedCornerShape(4.dp)
        UiStyle.MIUIX -> RoundedCornerShape(18.dp)
        UiStyle.ONE_UI -> RoundedCornerShape(26.dp)
        UiStyle.MATERIAL -> RoundedCornerShape(28.dp)
    }
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hasDownloadable) {
                AppSecondaryButton(
                    onClick = onDownload,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(AppIcons.download(), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.drive_action_dl_item), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            AppSecondaryButton(
                onClick = onMove,
                modifier = Modifier.weight(1f)
            ) {
                Icon(AppIcons.moveFile(), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.drive_action_move), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            AppSecondaryButton(
                onClick = onDelete,
                isDestructive = true,
                modifier = Modifier.weight(1f)
            ) {
                Icon(AppIcons.delete(), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.drive_modal_trash_btn), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ChinaUploadNoticeDialog(
    onDismiss: () -> Unit,
    onContinue: () -> Unit
) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.drive_modal_gcz_limit_title),
        summary = stringResource(R.string.drive_modal_gcz_limit_desc),
        confirmText = stringResource(R.string.drive_modal_gcz_limit_btn),
        onConfirm = onContinue,
        dismissText = stringResource(R.string.action_cancel)
    )
}
