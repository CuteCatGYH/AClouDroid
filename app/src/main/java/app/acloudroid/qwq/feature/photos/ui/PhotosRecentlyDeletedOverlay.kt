package app.acloudroid.qwq.feature.photos.ui

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.photos.data.PhotoRepository
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppIcons
import app.acloudroid.qwq.ui.design.AppLinearProgressIndicator
import app.acloudroid.qwq.ui.design.AppPullToRefreshBox
import app.acloudroid.qwq.ui.design.AppScaffold
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.design.AppSmallTopBar
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import coil.ImageLoader
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.ceil

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PhotosRecentlyDeletedOverlay(
    state: PhotosRecentlyDeletedUiState,
    isChildOverlayOpen: Boolean,
    imageLoader: ImageLoader,
    thumbnailBounds: ThumbnailBoundsTracker,
    rootCoords: LayoutCoordinates?,
    contentPadding: PaddingValues,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenPhoto: (PhotoAssetEntity, List<PhotoAssetEntity>) -> Unit,
    onToggleSelect: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onRecoverItems: (List<PhotoRepository.RecentlyDeletedPhotoItem>) -> Unit,
    onExpungeItems: (List<PhotoRepository.RecentlyDeletedPhotoItem>) -> Unit,
    onDismissError: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val uiStyle = LocalUiStyle.current

    var backProgress by remember { mutableFloatStateOf(0f) }
    var backEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var expungeConfirmTargets by remember {
        mutableStateOf<List<PhotoRepository.RecentlyDeletedPhotoItem>>(emptyList())
    }

    PredictiveBackHandler(enabled = !isChildOverlayOpen && expungeConfirmTargets.isEmpty()) { flow ->
        try {
            flow.collect { event ->
                backProgress = event.progress
                backEdge = event.swipeEdge
            }
            backProgress = 0f
            if (state.isSelectionMode) {
                onClearSelection()
            } else {
                onClose()
            }
        } catch (_: CancellationException) {
            backProgress = 0f
        }
    }

    val shiftPx = with(density) { 42.dp.toPx() }
    val backMod = if (backProgress > 0.001f) {
        val p = backProgress
        val sign = if (backEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
        Modifier.graphicsLayer {
            val s = 1f - 0.05f * p
            scaleX = s
            scaleY = s
            translationX = sign * p * shiftPx
            alpha = (1f - 0.18f * p).coerceIn(0f, 1f)
        }
    } else {
        Modifier
    }

    val allSelected = state.items.isNotEmpty() && state.selectedIds.size >= state.items.size
    val selectedItems = remember(state.items, state.selectedIds) {
        if (state.selectedIds.isEmpty()) emptyList()
        else state.items.filter { it.photo.id in state.selectedIds }
    }
    val allPhotos = remember(state.items) { state.items.map { it.photo } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .then(backMod)
    ) {
        AppScaffold(
            topBar = {
                if (state.isSelectionMode) {
                    AppSmallTopBar(
                        title = stringResource(R.string.photos_selected_count, state.selectedIds.size),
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
                } else {
                    AppSmallTopBar(
                        title = stringResource(R.string.photos_recently_deleted_title),
                        subtitle = if (state.items.isNotEmpty()) {
                            stringResource(R.string.photos_recently_deleted_count, state.items.size)
                        } else {
                            ""
                        },
                        navigationIcon = {
                            AppIconButton(
                                onClick = onClose,
                                tooltip = stringResource(R.string.photos_back_cd)
                            ) {
                                Icon(AppIcons.back(), contentDescription = stringResource(R.string.photos_back_cd))
                            }
                        },
                        actions = {
                            if (state.items.isNotEmpty()) {
                                AppTextActionButton(
                                    text = stringResource(R.string.photos_action_select),
                                    onClick = onSelectAll
                                )
                            }
                        }
                    )
                }
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            modifier = Modifier.fillMaxSize()
        ) { innerPadding ->
            val topPad = innerPadding.calculateTopPadding()
            val bottomPad = contentPadding.calculateBottomPadding()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topPad, bottom = bottomPad)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (state.isOperating) {
                        AppLinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    state.errorMessage?.let { err ->
                        AppGroupedCard(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                AppIconButton(
                                    onClick = onDismissError,
                                    tooltip = stringResource(R.string.action_close)
                                ) {
                                    Icon(
                                        AppIcons.close(),
                                        contentDescription = stringResource(R.string.action_close),
                                        tint = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }

                    AppPullToRefreshBox(
                        isRefreshing = state.isLoading && state.items.isNotEmpty(),
                        onRefresh = onRefresh,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                        when {
                            state.isLoading && state.items.isEmpty() -> {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    AppCircularProgressIndicator(size = 32.dp)
                                }
                            }

                            state.items.isEmpty() -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = Icons.Default.RestoreFromTrash,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                            modifier = Modifier.size(56.dp)
                                        )
                                        Spacer(Modifier.height(12.dp))
                                        Text(
                                            text = stringResource(R.string.photos_recently_deleted_empty),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = stringResource(R.string.photos_recently_deleted_hint),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }

                            else -> {
                                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                    val cols = (maxWidth.value / 112f).toInt().coerceIn(3, 6)
                                    val chunks = remember(state.items, cols) { state.items.chunked(cols) }
                                    val nowMs = remember(state.items) { System.currentTimeMillis() }

                                    LazyColumn(
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(
                                            top = 4.dp,
                                            bottom = if (state.isSelectionMode) 96.dp else 24.dp
                                        )
                                    ) {
                                        item(key = "trash_notice_banner") {
                                            Text(
                                                text = stringResource(R.string.photos_recently_deleted_hint),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                            )
                                        }

                                        items(
                                            items = chunks,
                                            key = { row -> row.joinToString("_") { it.photo.id } }
                                        ) { row ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 2.dp, vertical = 1.dp),
                                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                for (entry in row) {
                                                    val photo = entry.photo
                                                    val isSelected = photo.id in state.selectedIds
                                                    val daysLeft = computeRemainingDays(entry.dateExpunged, nowMs)
                                                    Box(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .aspectRatio(1f)
                                                    ) {
                                                        PhotoGridItem(
                                                            photo = photo,
                                                            imageLoader = imageLoader,
                                                            selectionMode = state.isSelectionMode,
                                                            isSelected = isSelected,
                                                            onClick = {
                                                                if (state.isSelectionMode) {
                                                                    onToggleSelect(photo.id)
                                                                } else {
                                                                    onOpenPhoto(photo, allPhotos)
                                                                }
                                                            },
                                                            onLongClick = {
                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                onToggleSelect(photo.id)
                                                            },
                                                            onBoundsChanged = { coords ->
                                                                thumbnailBounds.update(photo.id, coords)
                                                            }
                                                        )
                                                        if (daysLeft != null) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .align(Alignment.BottomStart)
                                                                    .padding(4.dp)
                                                                    .background(
                                                                        color = Color.Black.copy(alpha = 0.68f),
                                                                        shape = RoundedCornerShape(4.dp)
                                                                    )
                                                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                                                            ) {
                                                                Text(
                                                                    text = stringResource(
                                                                        R.string.photos_recently_deleted_days_left,
                                                                        daysLeft
                                                                    ),
                                                                    color = if (daysLeft <= 3) Color(0xFFFF8A80) else Color.White,
                                                                    fontSize = 10.sp,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    maxLines = 1
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                repeat(cols - row.size) {
                                                    Spacer(Modifier.weight(1f))
                                                }
                                            }
                                        }

                                        if (state.hasMore) {
                                            item(key = "trash_load_more_${state.items.size}") {
                                                LaunchedEffect(state.items.size, state.hasMore) {
                                                    if (state.hasMore && !state.isLoading) {
                                                        onLoadMore()
                                                    }
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(16.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    AppCircularProgressIndicator(size = 24.dp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = state.isSelectionMode && selectedItems.isNotEmpty(),
                    enter = fadeIn(tween(150)) + expandVertically(),
                    exit = fadeOut(tween(120)) + shrinkVertically(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    val barShape = when (uiStyle) {
                        UiStyle.MATERIAL1 -> RoundedCornerShape(4.dp)
                        UiStyle.MIUIX -> RoundedCornerShape(18.dp)
                        UiStyle.ONE_UI -> RoundedCornerShape(26.dp)
                        UiStyle.MATERIAL -> RoundedCornerShape(28.dp)
                    }
                    Surface(
                        shape = barShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 6.dp,
                        shadowElevation = 6.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AppSecondaryButton(
                                onClick = { onRecoverItems(selectedItems) },
                                enabled = !state.isOperating,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.RestoreFromTrash,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.photos_recently_deleted_recover),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            AppSecondaryButton(
                                onClick = { expungeConfirmTargets = selectedItems },
                                enabled = !state.isOperating,
                                isDestructive = true,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteForever,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.photos_recently_deleted_delete_forever),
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

    if (expungeConfirmTargets.isNotEmpty()) {
        val targets = expungeConfirmTargets
        AppAlertDialog(
            onDismissRequest = { expungeConfirmTargets = emptyList() },
            title = stringResource(R.string.photos_recently_deleted_expunge_title),
            summary = stringResource(R.string.photos_recently_deleted_expunge_msg, targets.size),
            confirmText = stringResource(R.string.photos_recently_deleted_delete_forever),
            dismissText = stringResource(R.string.action_cancel),
            isDestructive = true,
            useFilledConfirmInMaterial = true,
            onConfirm = {
                expungeConfirmTargets = emptyList()
                onExpungeItems(targets)
            }
        )
    }
}

private fun computeRemainingDays(dateExpungedMs: Long, nowMs: Long): Int? {
    if (dateExpungedMs <= 0L) return null
    val remainingMs = (dateExpungedMs - nowMs).coerceAtLeast(0L)
    return ceil(remainingMs.toDouble() / 86_400_000.0).toInt().coerceAtLeast(1)
}
