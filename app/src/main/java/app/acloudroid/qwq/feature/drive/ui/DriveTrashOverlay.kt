package app.acloudroid.qwq.feature.drive.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.drive.data.DriveItemMapper
import app.acloudroid.qwq.feature.drive.data.DriveTrashItem
import app.acloudroid.qwq.feature.drive.data.db.DriveItemEntity
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppIcons
import app.acloudroid.qwq.ui.design.AppLinearProgressIndicator
import app.acloudroid.qwq.ui.design.AppPopupMenu
import app.acloudroid.qwq.ui.design.AppPopupMenuItem
import app.acloudroid.qwq.ui.design.AppScaffold
import app.acloudroid.qwq.ui.design.AppSmallTopBar
import app.acloudroid.qwq.ui.design.LocalPageBackdrop
import app.acloudroid.qwq.ui.design.appBackdropSource
import app.acloudroid.qwq.ui.design.rememberAppBackdrop
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.OneUITokens
import app.acloudroid.qwq.ui.theme.UiStyle
import coil.ImageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Full-screen native iCloud Drive Recently Deleted (`TRASH_ROOT`) overlay.
 *
 * Supports browsing `TRASH_ROOT` and trashed subfolders, single or multi-select recovery via
 * `putBackItemsFromTrash`, permanent deletion via `deleteItems`, Recover All / Empty Trash
 * batch operations, and Android 14+ predictive back gesture animation.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DriveTrashOverlay(
    state: DriveTrashUiState,
    imageLoader: ImageLoader,
    contentPadding: PaddingValues,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    onEnterFolder: (DriveTrashItem) -> Unit,
    onGoUp: () -> Unit,
    onCrumbClick: (Int) -> Unit,
    onToggleSelect: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onRecoverItems: (List<DriveTrashItem>) -> Unit,
    onPermanentlyDeleteItems: (List<DriveTrashItem>) -> Unit,
    onDismissError: () -> Unit,
    onDismissNotice: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val style = LocalUiStyle.current
    val isMiuix = style == UiStyle.MIUIX
    val isOneUi = style == UiStyle.ONE_UI

    // Confirm dialog targets
    var permanentDeleteTargets by remember { mutableStateOf<List<DriveTrashItem>?>(null) }
    var isEmptyTrashConfirm by remember { mutableStateOf(false) }
    var showRecoverAllConfirm by remember { mutableStateOf(false) }

    // Predictive back & enter/exit animation state
    val enterProgress = remember { Animatable(0f) }
    val exitProgress = remember { Animatable(0f) }
    var isClosing by remember { mutableStateOf(false) }
    var closeGestureProgress by remember { mutableStateOf<Float?>(null) }
    var closeGestureEdge by remember { mutableIntStateOf(0) }
    var backAnimJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(Unit) {
        enterProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
        )
    }

    fun closeWithAnimation(fromGesture: Float = 0f) {
        if (isClosing) return
        isClosing = true
        backAnimJob?.cancel()
        backAnimJob = scope.launch {
            val start = fromGesture.coerceIn(0f, 1f)
            closeGestureProgress = null
            exitProgress.snapTo(start)
            exitProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = ((1f - start) * 200f).toInt().coerceIn(80, 200),
                    easing = FastOutLinearInEasing
                )
            )
            onClose()
        }
    }

    val hasDialogOpen = permanentDeleteTargets != null || isEmptyTrashConfirm || showRecoverAllConfirm

    PredictiveBackHandler(enabled = !isClosing && !hasDialogOpen) { flow ->
        val closingOverlay = !state.isSelectionMode && !state.canGoUp
        var lastProgress = 0f
        try {
            flow.collect { backEvent ->
                lastProgress = backEvent.progress.coerceIn(0f, 1f)
                if (closingOverlay) {
                    closeGestureEdge = backEvent.swipeEdge
                    closeGestureProgress = lastProgress
                }
            }
            when {
                state.isSelectionMode -> onClearSelection()
                state.canGoUp -> onGoUp()
                else -> closeWithAnimation(lastProgress)
            }
        } catch (e: CancellationException) {
            if (closingOverlay) {
                val from = closeGestureProgress ?: lastProgress
                backAnimJob?.cancel()
                backAnimJob = scope.launch {
                    val restore = Animatable(from)
                    restore.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = 480f
                        )
                    ) { closeGestureProgress = value }
                    closeGestureProgress = null
                }
            }
            throw e
        }
    }

    val enterSlidePx = with(density) { 24.dp.toPx() }
    val exitSlidePx = with(density) { 64.dp.toPx() }
    val gestureShiftPx = with(density) { 28.dp.toPx() }
    val maxCornerPx = with(density) { 28.dp.toPx() }
    val enterCornerPx = with(density) { 18.dp.toPx() }
    val maxShadowPx = with(density) { 18.dp.toPx() }

    val openT = enterProgress.value.coerceIn(0f, 1f)
    val gestureP = closeGestureProgress?.coerceIn(0f, 1f)
    val exitT = exitProgress.value.coerceIn(0f, 1f)
    val scale = when {
        gestureP != null -> 1f - 0.08f * gestureP
        isClosing -> 1f - 0.08f * exitT
        else -> 0.96f + 0.04f * openT
    }
    val translationX = when {
        gestureP != null -> (if (closeGestureEdge == 0) 1f else -1f) * gestureShiftPx * gestureP
        isClosing -> (if (closeGestureEdge == 0) 1f else -1f) * exitSlidePx * exitT
        else -> 0f
    }
    val translationY = when {
        gestureP != null || isClosing -> 0f
        else -> (1f - openT) * enterSlidePx
    }
    val cornerRadiusPx = when {
        gestureP != null -> maxCornerPx * gestureP
        isClosing -> maxCornerPx * exitT
        else -> enterCornerPx * (1f - openT)
    }
    val alpha = when {
        gestureP != null -> 1f - 0.12f * gestureP
        isClosing -> (1f - exitT).coerceIn(0f, 1f)
        else -> openT
    }

    val scrimAlpha = when {
        gestureP != null -> (1f - gestureP) * 0.35f
        isClosing -> (1f - exitT) * 0.35f
        else -> openT * 0.35f
    }

    val overlayBackdrop = rememberAppBackdrop(active = !isClosing)
    val blurScrollUnder = overlayBackdrop.isActive
    var bannerHeightPx by remember { mutableIntStateOf(0) }
    val bannerHeightDp = with(density) { bannerHeightPx.toDp() }
    var moreMenuExpanded by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = scrimAlpha))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.translationX = translationX
                    this.translationY = translationY
                    this.alpha = alpha
                    if (cornerRadiusPx > 0.5f) {
                        shape = RoundedCornerShape(cornerRadiusPx)
                        clip = true
                        shadowElevation = maxShadowPx * (gestureP ?: exitT)
                    }
                }
                .background(MaterialTheme.colorScheme.background)
        ) {
            CompositionLocalProvider(LocalPageBackdrop provides overlayBackdrop) {
                AppScaffold(
                    topBar = {
                        val allSelected = state.items.isNotEmpty() &&
                            state.selectedIds.size == state.items.size

                        val moreItems = buildList {
                            if (state.items.isNotEmpty()) {
                                add(
                                    AppPopupMenuItem(
                                        label = stringResource(R.string.drive_trash_action_select),
                                        icon = Icons.Default.SelectAll,
                                        enabled = !state.isOperating,
                                        onClick = { onSelectAll() }
                                    )
                                )
                            }
                            if (state.isAtTrashRoot && state.items.isNotEmpty()) {
                                add(
                                    AppPopupMenuItem(
                                        label = stringResource(R.string.drive_trash_action_recover_all),
                                        icon = Icons.Default.RestoreFromTrash,
                                        enabled = !state.isOperating,
                                        dividerBefore = true,
                                        onClick = { showRecoverAllConfirm = true }
                                    )
                                )
                                add(
                                    AppPopupMenuItem(
                                        label = stringResource(R.string.drive_trash_action_empty),
                                        icon = Icons.Default.DeleteForever,
                                        enabled = !state.isOperating,
                                        onClick = { isEmptyTrashConfirm = true }
                                    )
                                )
                            }
                        }

                        val breadcrumbs: @Composable () -> Unit = {
                            if (state.trail.size > 1) {
                                LazyRow(
                                    modifier = Modifier.padding(
                                        horizontal = if (isOneUi) 20.dp else 16.dp,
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

                        AppSmallTopBar(
                            title = if (state.isSelectionMode) {
                                stringResource(R.string.drive_trash_selected_count, state.selectedIds.size)
                            } else {
                                state.currentName.ifBlank { stringResource(R.string.drive_action_trash) }
                            },
                            navigationIcon = {
                                if (state.isSelectionMode) {
                                    AppIconButton(onClick = onClearSelection) {
                                        Icon(
                                            imageVector = AppIcons.close(),
                                            contentDescription = stringResource(R.string.action_cancel)
                                        )
                                    }
                                } else {
                                    AppIconButton(
                                        onClick = {
                                            if (state.canGoUp) onGoUp() else closeWithAnimation()
                                        }
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.back(),
                                            contentDescription = stringResource(R.string.action_back)
                                        )
                                    }
                                }
                            },
                            actions = {
                                if (state.isSelectionMode) {
                                    AppIconButton(
                                        onClick = {
                                            if (allSelected) onClearSelection() else onSelectAll()
                                        },
                                        tooltip = stringResource(
                                            if (allSelected) {
                                                R.string.drive_trash_action_deselect_all
                                            } else {
                                                R.string.drive_trash_action_select_all
                                            }
                                        )
                                    ) {
                                        Icon(
                                            imageVector = if (allSelected) {
                                                Icons.Default.CheckBox
                                            } else {
                                                Icons.Default.CheckBoxOutlineBlank
                                            },
                                            contentDescription = stringResource(
                                                if (allSelected) {
                                                    R.string.drive_trash_action_deselect_all
                                                } else {
                                                    R.string.drive_trash_action_select_all
                                                }
                                            )
                                        )
                                    }
                                } else {
                                    AppIconButton(
                                        onClick = onRefresh,
                                        enabled = !state.isLoading && !state.isOperating,
                                        tooltip = stringResource(R.string.drive_action_refresh_all)
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.refresh(),
                                            contentDescription = stringResource(R.string.drive_action_refresh_all)
                                        )
                                    }
                                    if (moreItems.isNotEmpty()) {
                                        Box {
                                            AppIconButton(
                                                onClick = { moreMenuExpanded = true },
                                                tooltip = stringResource(R.string.drive_action_more)
                                            ) {
                                                Icon(
                                                    imageVector = AppIcons.more(),
                                                    contentDescription = stringResource(R.string.drive_action_more)
                                                )
                                            }
                                            AppPopupMenu(
                                                expanded = moreMenuExpanded,
                                                onDismissRequest = { moreMenuExpanded = false },
                                                items = moreItems
                                            )
                                        }
                                    }
                                }
                            },
                            bottomContent = breadcrumbs
                        )
                    },
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    modifier = Modifier.fillMaxSize()
                ) { innerPadding ->
                    val topInset = innerPadding.calculateTopPadding()
                    val bottomInset = contentPadding.calculateBottomPadding()
                    val contentTopOffset = (if (blurScrollUnder) topInset else 0.dp) + bannerHeightDp
                    val contentBottomOffset = if (blurScrollUnder) bottomInset else 0.dp
                    val selectionBarPadding = if (state.isSelectionMode) 80.dp else 0.dp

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
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .appBackdropSource(overlayBackdrop)
                        ) {
                            when {
                                state.isLoading && state.items.isEmpty() -> {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        AppCircularProgressIndicator()
                                    }
                                }

                                state.items.isEmpty() -> {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier.padding(horizontal = 32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.RestoreFromTrash,
                                                contentDescription = null,
                                                modifier = Modifier.size(48.dp),
                                                tint = MaterialTheme.colorScheme.outline
                                            )
                                            Spacer(Modifier.height(12.dp))
                                            Text(
                                                text = stringResource(R.string.drive_trash_empty),
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = stringResource(R.string.drive_trash_retention_hint),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.outline
                                            )
                                        }
                                    }
                                }

                                else -> {
                                    LazyColumn(
                                        contentPadding = PaddingValues(
                                            top = contentTopOffset + if (isMiuix || isOneUi) 8.dp else 4.dp,
                                            bottom = contentBottomOffset + selectionBarPadding + 24.dp
                                        ),
                                        verticalArrangement = if (isMiuix) Arrangement.spacedBy(8.dp) else Arrangement.Top,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .then(
                                                if (isMiuix) {
                                                    Modifier.scrollEndHaptic().overScrollVertical()
                                                } else {
                                                    Modifier
                                                }
                                            )
                                    ) {
                                        if (state.isAtTrashRoot) {
                                            item(key = "trash_retention_banner") {
                                                TrashRetentionNoticeRow(
                                                    itemCount = state.items.size,
                                                    horizontalPadding = if (isOneUi) 20.dp else 16.dp
                                                )
                                                Spacer(Modifier.height(if (isMiuix) 2.dp else 8.dp))
                                            }
                                        }

                                        items(
                                            count = state.items.size,
                                            key = { state.items[it].drivewsid }
                                        ) { index ->
                                            val item = state.items[index]
                                            val isSelected = item.drivewsid in state.selectedIds

                                            val rowContent: @Composable () -> Unit = {
                                                DriveTrashItemRow(
                                                    item = item,
                                                    imageLoader = imageLoader,
                                                    isSelectionMode = state.isSelectionMode,
                                                    isSelected = isSelected,
                                                    isOperating = state.isOperating,
                                                    onClick = {
                                                        when {
                                                            state.isSelectionMode -> onToggleSelect(item.drivewsid)
                                                            item.isContainer -> onEnterFolder(item)
                                                        }
                                                    },
                                                    onLongClick = {
                                                        onToggleSelect(item.drivewsid)
                                                    },
                                                    onOpenFolder = if (item.isContainer) {
                                                        { onEnterFolder(item) }
                                                    } else null,
                                                    onRecover = { onRecoverItems(listOf(item)) },
                                                    onDeletePermanently = {
                                                        permanentDeleteTargets = listOf(item)
                                                    }
                                                )
                                            }

                                            when {
                                                isMiuix -> {
                                                    AppGroupedCard(
                                                        modifier = Modifier.padding(horizontal = 12.dp)
                                                    ) {
                                                        rowContent()
                                                    }
                                                }

                                                isOneUi -> {
                                                    val radius = OneUITokens.CardCornerRadius
                                                    val isFirst = index == 0
                                                    val isLast = index == state.items.lastIndex
                                                    val rowShape = when {
                                                        isFirst && isLast -> RoundedCornerShape(radius)
                                                        isFirst -> RoundedCornerShape(topStart = radius, topEnd = radius)
                                                        isLast -> RoundedCornerShape(bottomStart = radius, bottomEnd = radius)
                                                        else -> RectangleShape
                                                    }
                                                    Surface(
                                                        shape = rowShape,
                                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(horizontal = 20.dp)
                                                    ) {
                                                        Column {
                                                            rowContent()
                                                            if (!isLast) {
                                                                HorizontalDivider(
                                                                    modifier = Modifier.padding(
                                                                        horizontal = OneUITokens.DividerInset
                                                                    ),
                                                                    thickness = OneUITokens.DividerThickness,
                                                                    color = MaterialTheme.colorScheme.outlineVariant
                                                                )
                                                            }
                                                        }
                                                    }
                                                }

                                                else -> {
                                                    rowContent()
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

                        // Floating progress / error / notice banners
                        Column(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .then(if (blurScrollUnder) Modifier.padding(top = topInset) else Modifier)
                                .onSizeChanged { bannerHeightPx = it.height }
                        ) {
                            if (state.isOperating || (state.isLoading && state.items.isNotEmpty())) {
                                AppLinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(2.dp)
                                )
                            }
                            state.errorMessage?.let { msg ->
                                DriveErrorBanner(message = msg, onDismiss = onDismissError)
                            }
                            state.noticeMessage?.let { msg ->
                                DriveNoticeBanner(message = msg, onDismiss = onDismissNotice)
                            }
                        }

                        // Multi-select bottom action bar
                        AnimatedVisibility(
                            visible = state.isSelectionMode,
                            enter = slideInVertically { it } + fadeIn(),
                            exit = slideOutVertically { it } + fadeOut(),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(bottom = contentBottomOffset)
                        ) {
                            val selectedItems = remember(state.items, state.selectedIds) {
                                state.items.filter { it.drivewsid in state.selectedIds }
                            }
                            Surface(
                                tonalElevation = 6.dp,
                                shadowElevation = 8.dp,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = { onRecoverItems(selectedItems) },
                                        enabled = selectedItems.isNotEmpty() && !state.isOperating,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.RestoreFromTrash,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(
                                                R.string.drive_trash_action_recover_count,
                                                selectedItems.size
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Button(
                                        onClick = { permanentDeleteTargets = selectedItems },
                                        enabled = selectedItems.isNotEmpty() && !state.isOperating,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.error,
                                            contentColor = MaterialTheme.colorScheme.onError
                                        ),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteForever,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(
                                                R.string.drive_trash_action_delete_count,
                                                selectedItems.size
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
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

    // Confirmation dialogs
    permanentDeleteTargets?.let { targets ->
        val summary = if (targets.size == 1) {
            stringResource(R.string.drive_trash_confirm_delete_single, targets.first().displayName)
        } else {
            stringResource(R.string.drive_trash_confirm_delete_multi, targets.size)
        }
        AppAlertDialog(
            onDismissRequest = { permanentDeleteTargets = null },
            title = stringResource(R.string.drive_trash_action_delete_forever),
            summary = summary,
            confirmText = stringResource(R.string.drive_trash_action_delete_forever),
            isDestructive = true,
            onConfirm = {
                permanentDeleteTargets = null
                onPermanentlyDeleteItems(targets)
            },
            dismissText = stringResource(R.string.action_cancel)
        )
    }

    if (isEmptyTrashConfirm) {
        val allItems = state.items
        AppAlertDialog(
            onDismissRequest = { isEmptyTrashConfirm = false },
            title = stringResource(R.string.drive_trash_action_empty),
            summary = stringResource(R.string.drive_trash_confirm_empty, allItems.size),
            confirmText = stringResource(R.string.drive_trash_action_delete_forever),
            isDestructive = true,
            onConfirm = {
                isEmptyTrashConfirm = false
                onPermanentlyDeleteItems(allItems)
            },
            dismissText = stringResource(R.string.action_cancel)
        )
    }

    if (showRecoverAllConfirm) {
        val allItems = state.items
        AppAlertDialog(
            onDismissRequest = { showRecoverAllConfirm = false },
            title = stringResource(R.string.drive_trash_action_recover_all),
            summary = stringResource(R.string.drive_trash_confirm_recover_all, allItems.size),
            confirmText = stringResource(R.string.drive_trash_action_recover),
            onConfirm = {
                showRecoverAllConfirm = false
                onRecoverItems(allItems)
            },
            dismissText = stringResource(R.string.action_cancel)
        )
    }
}

@Composable
private fun TrashRetentionNoticeRow(
    itemCount: Int,
    horizontalPadding: androidx.compose.ui.unit.Dp
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.drive_trash_retention_banner, itemCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DriveTrashItemRow(
    item: DriveTrashItem,
    imageLoader: ImageLoader,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    isOperating: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onOpenFolder: (() -> Unit)?,
    onRecover: () -> Unit,
    onDeletePermanently: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {
                    if (isSelectionMode || item.isContainer) {
                        onClick()
                    } else {
                        menuExpanded = true
                    }
                },
                onLongClick = onLongClick
            )
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSelectionMode) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onClick() },
                modifier = Modifier.padding(end = 8.dp)
            )
        }

        DriveItemIcon(item = item.entity, imageLoader = imageLoader)
        Spacer(Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.displayName,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            val primarySub = trashSubtitleFor(item)
            if (primarySub.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = primarySub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val originFolder = remember(item.restorePath) {
                DriveItemMapper.restoreParentFolderPath(item.restorePath)
            }
            if (originFolder != null) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = stringResource(R.string.drive_trash_original_path, originFolder),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (!isSelectionMode) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(
                    onClick = onRecover,
                    enabled = !isOperating,
                    tooltip = stringResource(R.string.drive_trash_action_recover)
                ) {
                    Icon(
                        imageVector = Icons.Default.RestoreFromTrash,
                        contentDescription = stringResource(R.string.drive_trash_action_recover),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                Box {
                    AppIconButton(
                        onClick = { menuExpanded = true },
                        enabled = !isOperating,
                        tooltip = stringResource(R.string.drive_action_more)
                    ) {
                        Icon(
                            imageVector = AppIcons.more(),
                            contentDescription = stringResource(R.string.drive_action_more),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (menuExpanded) {
                        val menuItems = buildList {
                            if (onOpenFolder != null) {
                                add(
                                    AppPopupMenuItem(
                                        label = stringResource(R.string.drive_trash_action_open_folder),
                                        icon = Icons.Default.FolderOpen,
                                        onClick = onOpenFolder
                                    )
                                )
                            }
                            add(
                                AppPopupMenuItem(
                                    label = stringResource(R.string.drive_trash_action_recover),
                                    icon = Icons.Default.RestoreFromTrash,
                                    dividerBefore = onOpenFolder != null,
                                    onClick = onRecover
                                )
                            )
                            add(
                                AppPopupMenuItem(
                                    label = stringResource(R.string.drive_trash_action_delete_forever),
                                    icon = Icons.Default.DeleteForever,
                                    onClick = onDeletePermanently
                                )
                            )
                        }
                        AppPopupMenu(
                            expanded = true,
                            onDismissRequest = { menuExpanded = false },
                            items = menuItems
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun trashSubtitleFor(item: DriveTrashItem): String {
    val parts = mutableListOf<String>()
    val entity = item.entity
    when (entity.type) {
        DriveItemEntity.TYPE_FOLDER -> {
            if (entity.directChildrenCount > 0) {
                parts += stringResource(R.string.drive_item_count_suffix, entity.directChildrenCount)
            }
        }
        DriveItemEntity.TYPE_FILE -> {
            if (entity.size > 0L) {
                parts += formatSize(entity.size)
            }
        }
    }
    val days = remember(item.dateExpiration) {
        DriveItemMapper.remainingDaysUntilExpiration(item.dateExpiration)
    }
    if (days != null) {
        parts += if (days <= 0) {
            stringResource(R.string.drive_trash_expires_today)
        } else {
            stringResource(R.string.drive_trash_days_remaining, days)
        }
    }
    return parts.joinToString(" · ")
}
