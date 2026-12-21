package app.acloudroid.qwq.feature.photos.ui

import app.acloudroid.qwq.R
import androidx.compose.ui.res.stringResource

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onSizeChanged

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.acloudroid.qwq.BuildConfig
import app.acloudroid.qwq.feature.photos.data.PhotoRepository
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageLoaderFactory
import app.acloudroid.qwq.ui.HideSystemBars
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full-screen photo/video viewer.
 *
 * ## Layout
 *
 * Mirrors a native gallery rather than a toolbar-heavy Material screen: black background, back
 * arrow top-left, date/time top-right, the image filling the middle, one row of icon actions at the
 * bottom. Chrome fades so the photo is what the user looks at.
 *
 * ## Full screen and immersive mode
 *
 * The viewer hides the status and navigation bars via [HideSystemBars]. On top of that, tapping the
 * photo toggles "immersive": no back arrow, no date, no action row — just the picture. Tapping again
 * brings the chrome back. This is the two-level model every gallery uses: first tap = clean image,
 * second tap = controls.
 *
 * ## Gestures
 *
 *  - **Pinch** to zoom (about the gesture centroid, clamped so no gap appears).
 *  - **Double-tap** to toggle between fit and ~2.5x, zooming about the tapped point.
 *  - **Drag down** from fit to dismiss: the surface follows the finger, fades the backdrop and
 *    shrinks slightly; release past a distance/velocity threshold closes the viewer.
 *  - **Drag while zoomed** pans the image instead, so the dismiss gesture never fights paging.
 *
 * Paging is disabled while the image is zoomed (`userScrollEnabled`), otherwise a horizontal swipe
 * meant for panning would turn the page.
 */
@Composable
fun PhotoViewerScreen(
    photos: List<PhotoAssetEntity>,
    initialIndex: Int,
    repository: PhotoRepository,
    downloadState: DownloadState,
    onDismiss: () -> Unit,
    onDownload: (PhotoAssetEntity) -> Unit,
    onShare: (PhotoAssetEntity) -> Unit = {},
    isSharing: Boolean = false,
    onToggleFavorite: (PhotoAssetEntity) -> Unit = {},
    isFavoriteMutating: Boolean = false,
    onAddToAlbum: (PhotoAssetEntity) -> Unit = {},
    onDelete: ((PhotoAssetEntity) -> Unit)? = null,
    isRecentlyDeletedMode: Boolean = false,
    onRecoverFromTrash: ((PhotoAssetEntity) -> Unit)? = null,
    onExpungeFromTrash: ((PhotoAssetEntity) -> Unit)? = null,
    allPeople: List<app.acloudroid.qwq.feature.photos.data.db.PersonWithStats> = emptyList(),
    onOpenPersonFromInfo: ((String) -> Unit)? = null,
    onRejectPersonFromInfo: ((String, String, String) -> Unit)? = null,
    onReassignPersonFromInfo: ((String, String?, String) -> Unit)? = null,
    onOpenLocationFromInfo: ((Double, Double) -> Unit)? = null,
    isOverlayAbove: Boolean = false,
    onIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * Bounds of the thumbnail this viewer was opened from, in window coordinates.
     *
     * Drives the "from where it came" transition. Null when the thumbnail is no longer laid out
     * (e.g. the grid scrolled away) — the viewer then simply fades, rather than animating to a
     * stale rectangle and looking like a glitch.
     */
    anchorBounds: Rect? = null,
    boundsTracker: ThumbnailBoundsTracker? = null,
    rootCoordinates: LayoutCoordinates? = null,
    initialViewportSize: Size = Size.Zero,
    /**
     * The open/close animation state, owned by the caller so the underlying grid can hide the
     * active cell during flight without recomposing the entire gallery.
     */
    transition: ViewerTransitionState = rememberViewerTransitionState(),
    onTransitionSettled: (visible: Boolean) -> Unit = {},
    onClosingStart: () -> Unit = {}
) {
    if (photos.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, photos.lastIndex),
        pageCount = { photos.size }
    )

    var showInfo by remember { mutableStateOf(false) }
    var chromeVisible by remember { mutableStateOf(true) }
    var immersive by remember { mutableStateOf(false) }
    var deleteConfirmPhoto by remember { mutableStateOf<PhotoAssetEntity?>(null) }
    var expungeConfirmPhoto by remember { mutableStateOf<PhotoAssetEntity?>(null) }

    var dragStartPage by remember { mutableIntStateOf(0) }
    val pagerScope = rememberCoroutineScope()
    val transitionScope = rememberCoroutineScope()
    var previewJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun previewScrollBy(delta: Float) {
        previewJob?.cancel()
        previewJob = pagerScope.launch { pagerState.scrollBy(delta) }
    }

    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val dismissThresholdPx = remember(configuration.screenHeightDp, density) {
        with(density) { (configuration.screenHeightDp * 0.16f).dp.toPx() }
    }
    val dismissRangePx = remember(configuration.screenHeightDp, density) {
        with(density) { (configuration.screenHeightDp * 0.35f).dp.toPx() }
    }
    val screenWidthPx = remember(configuration.screenWidthDp, density) {
        with(density) { configuration.screenWidthDp.dp.toPx() }
    }
    val detailsThresholdPx = remember(configuration.screenHeightDp, density) {
        with(density) { (configuration.screenHeightDp * 0.10f).dp.toPx() }
    }
    val thumbCornerPx = remember(density) { with(density) { THUMB_CORNER_DP.toPx() } }
    val dragMaxCornerPx = remember(density) { with(density) { DRAG_MAX_CORNER_DP.toPx() } }

    var pageZoom by remember { mutableFloatStateOf(0f) }

    val fallbackWidth = with(density) { configuration.screenWidthDp.dp.toPx() }
    val fallbackHeight = with(density) { configuration.screenHeightDp.dp.toPx() }
    var windowSize by remember {
        mutableStateOf(
            if (initialViewportSize.width > 0f && initialViewportSize.height > 0f) {
                initialViewportSize
            } else {
                Size(fallbackWidth, fallbackHeight)
            }
        )
    }

    // Track decoded intrinsic sizes per asset id so fittedRect stays exact even when DB width/height is 0.
    val intrinsicSizes = remember { androidx.compose.runtime.mutableStateMapOf<String, Size>() }

    val currentPage = pagerState.settledPage.coerceIn(0, photos.lastIndex)
    val current = photos[currentPage]
    val currentPhotoId = current.id
    var isCurrentLivePlaying by remember(currentPhotoId) { mutableStateOf(false) }
    var currentLiveToggle by remember(currentPhotoId) { mutableStateOf<(() -> Unit)?>(null) }

    fun resolveAnchorFor(photoId: String): Rect? {
        return boundsTracker?.boundsIn(photoId, rootCoordinates)
            ?: if (photoId == photos.getOrNull(initialIndex)?.id) anchorBounds else null
    }

    fun resolveFittedRectFor(photo: PhotoAssetEntity): Rect {
        val intrinsic = intrinsicSizes[photo.id]
            ?: ICloudImageLoaderFactory.peekCachedBitmap(photo.id)
                ?.takeIf { it.width > 0 && it.height > 0 }
                ?.let { Size(it.width.toFloat(), it.height.toFloat()) }
        val imgW = when {
            intrinsic != null && intrinsic.width > 0f -> intrinsic.width
            photo.width > 0 -> photo.width.toFloat()
            else -> 0f
        }
        val imgH = when {
            intrinsic != null && intrinsic.height > 0f -> intrinsic.height
            photo.height > 0 -> photo.height.toFloat()
            else -> 0f
        }
        return computeFittedRect(windowSize, imgW, imgH)
    }

    val currentAnchor = remember(currentPhotoId, anchorBounds, boundsTracker, rootCoordinates) {
        resolveAnchorFor(currentPhotoId)
    }

    LaunchedEffect(currentPhotoId, currentAnchor) {
        transition.activePhotoId = currentPhotoId
        transition.setAnchor(currentAnchor)
    }

    LaunchedEffect(Unit) {
        onTransitionSettled(true)
        transition.animateOpen()
    }

    DisposableEffect(Unit) {
        onDispose {
            transition.reset()
            onTransitionSettled(false)
        }
    }

    val dismissWithAnimation: () -> Unit = {
        if (transition.phase != ViewerTransitionPhase.Closing) {
            val latestAnchor = resolveAnchorFor(currentPhotoId)
            val latestFitted = resolveFittedRectFor(current)
            onClosingStart()
            transitionScope.launch {
                transition.animateCloseFromCurrent(
                    targetAnchor = latestAnchor,
                    viewport = windowSize,
                    fittedRect = latestFitted,
                    thumbCornerPx = thumbCornerPx,
                    dragMaxCornerPx = dragMaxCornerPx
                ) {
                    onTransitionSettled(false)
                    onDismiss()
                }
            }
        }
    }

    val handleDismissDrag: (Offset) -> Unit = { offset ->
        if (transition.phase != ViewerTransitionPhase.Closing) {
            transition.updateDrag(offset, dismissRangePx)
        }
    }

    val handleDismissDragEnd: (Offset, Float) -> Unit = { offset, velocityY ->
        when {
            shouldDismiss(dragY = offset.y, velocityY = velocityY, thresholdPx = dismissThresholdPx) -> {
                dismissWithAnimation()
            }
            offset.y < -detailsThresholdPx && transition.phase != ViewerTransitionPhase.Dragging -> {
                showInfo = true
            }
            transition.phase == ViewerTransitionPhase.Dragging -> {
                transitionScope.launch { transition.animateCancelDrag() }
            }
            else -> Unit
        }
    }

    HideSystemBars(immersive = !chromeVisible)

    LaunchedEffect(pagerState, photos.size) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                if (page in photos.indices) {
                    onIndexChange(page)
                    showInfo = false
                    pageZoom = 0f
                }
            }
    }

    val predictiveBackEnabled = !isOverlayAbove && !showInfo && chromeVisible

    ViewerPredictiveBack(
        isEnabled = predictiveBackEnabled,
        onProgress = { p ->
            transition.updatePredictiveBack(p)
        },
        onCancel = {
            transitionScope.launch {
                transition.animateCancelPredictiveBack()
            }
        },
        onCommit = {
            dismissWithAnimation()
        }
    )

    BackHandler(enabled = !isOverlayAbove && !predictiveBackEnabled) {
        when {
            showInfo -> showInfo = false
            !chromeVisible -> {
                chromeVisible = true
                immersive = false
            }
            else -> dismissWithAnimation()
        }
    }

    val currentFittedRect = resolveFittedRectFor(current)

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { windowSize = Size(it.width.toFloat(), it.height.toFloat()) }
            // Absorb taps so touches never leak to the gallery underneath.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {}
    ) {
        // ---- Layer 1: Full-screen solid black backdrop (stays pinned; fades smoothly 0..1) ----
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val frame = transition.computeFrame(
                        viewport = windowSize,
                        fittedRect = currentFittedRect,
                        thumbCornerPx = thumbCornerPx,
                        dragMaxCornerPx = dragMaxCornerPx
                    )
                    alpha = frame.scrimAlpha
                }
                .background(Color.Black)
        )

        // ---- Layer 2: Hardware-clipped shared-bounds photo layer (uniform scale, zero distortion) ----
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val frame = transition.computeFrame(
                        viewport = windowSize,
                        fittedRect = currentFittedRect,
                        thumbCornerPx = thumbCornerPx,
                        dragMaxCornerPx = dragMaxCornerPx
                    )
                    clip = frame.clipEnabled
                    if (frame.clipEnabled) {
                        shape = AnimatedClipRectShape(frame.clipRect, frame.cornerRadiusPx)
                    }
                }
        ) {
            HorizontalPager(
                state = pagerState,
                key = { index -> photos[index].id },
                userScrollEnabled = pageZoom == 0f && !transition.isInteractingOrClosing,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val frame = transition.computeFrame(
                            viewport = windowSize,
                            fittedRect = currentFittedRect,
                            thumbCornerPx = thumbCornerPx,
                            dragMaxCornerPx = dragMaxCornerPx
                        )
                        transformOrigin = TransformOrigin.Center
                        scaleX = frame.imageScale
                        scaleY = frame.imageScale
                        translationX = frame.translationX
                        translationY = frame.translationY
                        alpha = frame.photoAlpha
                    }
            ) { page ->
                val photo = photos[page]
                val isActive = page == pagerState.settledPage

                if (isVideo(photo)) {
                    VideoViewerPage(
                        photo = photo,
                        repository = repository,
                        isActive = isActive,
                        chromeVisible = chromeVisible && transition.isChromeReady,
                        chromeAlpha = {
                            transition.computeFrame(
                                viewport = windowSize,
                                fittedRect = currentFittedRect,
                                thumbCornerPx = thumbCornerPx,
                                dragMaxCornerPx = dragMaxCornerPx
                            ).chromeAlpha
                        },
                        onToggleChrome = {
                            if (page == pagerState.settledPage) {
                                chromeVisible = !chromeVisible
                                immersive = !chromeVisible
                                if (!chromeVisible) showInfo = false
                            }
                        },
                        onVideoSize = { size ->
                            if (intrinsicSizes[photo.id] != size) {
                                intrinsicSizes[photo.id] = size
                            }
                        },
                        onDismissDrag = { offset ->
                            if (page == pagerState.settledPage) handleDismissDrag(offset)
                        },
                        onDismissDragEnd = { offset, velY ->
                            if (page == pagerState.settledPage) handleDismissDragEnd(offset, velY)
                        }
                    )
                } else {
                    ImageViewerPage(
                        photo = photo,
                        repository = repository,
                        isActive = isActive,
                        onZoomChanged = { z -> if (page == pagerState.settledPage) pageZoom = z },
                        onToggleChrome = {
                            if (page == pagerState.settledPage) {
                                chromeVisible = !chromeVisible
                                immersive = !chromeVisible
                                if (!chromeVisible) showInfo = false
                            }
                        },
                        onLiveStateReport = { playing, toggle ->
                            if (page == pagerState.settledPage) {
                                isCurrentLivePlaying = playing
                                currentLiveToggle = toggle
                            }
                        },
                        onImageIntrinsicSize = { size ->
                            if (intrinsicSizes[photo.id] != size) {
                                intrinsicSizes[photo.id] = size
                            }
                        },
                        onDismissDrag = { offset ->
                            if (page == pagerState.settledPage) handleDismissDrag(offset)
                        },
                        onDismissDragEnd = { offset, velY ->
                            if (page == pagerState.settledPage) handleDismissDragEnd(offset, velY)
                        },
                        onHorizontalDrag = { drag ->
                            if (page != pagerState.settledPage) return@ImageViewerPage
                            previewScrollBy(-drag.x)
                        },
                        onHorizontalDragStart = {
                            if (page != pagerState.settledPage) return@ImageViewerPage
                            dragStartPage = pagerState.currentPage
                        },
                        onHorizontalDragEnd = { totalDragX, velocityMagnitude ->
                            if (page != pagerState.settledPage) return@ImageViewerPage
                            val pages = pagesFromSwipe(
                                totalDragX = totalDragX,
                                velocityMagnitude = velocityMagnitude,
                                screenWidthPx = screenWidthPx
                            )
                            val target = (dragStartPage + pages).coerceIn(0, photos.lastIndex)
                            if (BuildConfig.DEBUG) {
                                Log.d(
                                    TAG_VIEWER,
                                    "swipe start=$dragStartPage pages=$pages target=$target " +
                                        "dragX=$totalDragX v=$velocityMagnitude"
                                )
                            }
                            previewJob?.cancel()
                            previewJob = null
                            pagerScope.launch {
                                pagerState.animateScrollToPage(target)
                            }
                        }
                    )
                }
            }
        }

        // ---- Top chrome ----
        AnimatedVisibility(
            visible = chromeVisible && transition.isChromeReady,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .graphicsLayer {
                    alpha = transition.computeFrame(
                        viewport = windowSize,
                        fittedRect = currentFittedRect,
                        thumbCornerPx = thumbCornerPx,
                        dragMaxCornerPx = dragMaxCornerPx
                    ).chromeAlpha
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = dismissWithAnimation) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        tint = Color.White
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier.padding(end = 16.dp)
                ) {
                    Text(
                        text = viewerDate(current.assetDate),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                    Text(
                        text = viewerTime(current.assetDate),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                    val isLivePhoto = current.mediaType == "LIVE_PHOTO" || (current.mediaType != "VIDEO" && !current.videoComplUrl.isNullOrBlank())
                    if (isLivePhoto) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.Black.copy(alpha = 0.65f))
                                .clickable {
                                    currentLiveToggle?.invoke()
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = "Live Photo",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (isCurrentLivePlaying) stringResource(R.string.viewer_live_playing) else stringResource(R.string.viewer_live_hint),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        // ---- Bottom chrome ----
        AnimatedVisibility(
            visible = chromeVisible && transition.isChromeReady,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .graphicsLayer {
                    alpha = transition.computeFrame(
                        viewport = windowSize,
                        fittedRect = currentFittedRect,
                        thumbCornerPx = thumbCornerPx,
                        dragMaxCornerPx = dragMaxCornerPx
                    ).chromeAlpha
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isRecentlyDeletedMode) {
                    if (onRecoverFromTrash != null) {
                        ViewerAction(
                            label = stringResource(R.string.photos_recently_deleted_recover),
                            icon = {
                                Icon(
                                    imageVector = androidx.compose.material.icons.Icons.Default.RestoreFromTrash,
                                    contentDescription = null,
                                    tint = Color.White
                                )
                            },
                            enabled = !isFavoriteMutating,
                            onClick = { onRecoverFromTrash(current) }
                        )
                    }
                    ViewerAction(
                        label = stringResource(R.string.viewer_action_info),
                        icon = { Icon(Icons.Default.Info, contentDescription = null, tint = Color.White) },
                        onClick = { showInfo = !showInfo }
                    )
                    if (onExpungeFromTrash != null) {
                        ViewerAction(
                            label = stringResource(R.string.photos_recently_deleted_delete_forever),
                            icon = {
                                Icon(
                                    imageVector = androidx.compose.material.icons.Icons.Default.DeleteForever,
                                    contentDescription = null,
                                    tint = Color(0xFFFF8A80)
                                )
                            },
                            enabled = !isFavoriteMutating,
                            onClick = { expungeConfirmPhoto = current }
                        )
                    }
                } else {
                ViewerAction(
                    label = stringResource(
                        if (current.isFavorite) R.string.viewer_action_unfavorite else R.string.viewer_action_favorite
                    ),
                    icon = {
                        Icon(
                            imageVector = if (current.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = null,
                            tint = if (current.isFavorite) Color(0xFFFF4D6A) else Color.White
                        )
                    },
                    enabled = !isFavoriteMutating,
                    onClick = { onToggleFavorite(current) }
                )
                ViewerAction(
                    label = stringResource(R.string.viewer_action_add_to_album),
                    icon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                            contentDescription = null,
                            tint = Color.White
                        )
                    },
                    onClick = { onAddToAlbum(current) }
                )
                ViewerAction(
                    label = if (isSharing) stringResource(R.string.viewer_action_share_prep) else stringResource(R.string.viewer_action_share),
                    icon = {
                        if (isSharing) {
                            app.acloudroid.qwq.ui.design.AppCircularProgressIndicator(
                                size = 20.dp,
                                color = Color.White
                            )
                        } else {
                            Icon(
                                Icons.Default.Share,
                                contentDescription = stringResource(R.string.viewer_action_share),
                                tint = Color.White
                            )
                        }
                    },
                    enabled = !isSharing,
                    onClick = { onShare(current) }
                )
                ViewerAction(
                    label = stringResource(R.string.viewer_action_info),
                    icon = { Icon(Icons.Default.Info, contentDescription = null, tint = Color.White) },
                    onClick = { showInfo = !showInfo }
                )
                ViewerAction(
                    label = downloadLabel(downloadState),
                    icon = {
                        when (downloadState) {
                            is DownloadState.Downloading -> app.acloudroid.qwq.ui.design.AppCircularProgressIndicator(
                                size = 20.dp,
                                color = Color.White
                            )
                            is DownloadState.Success -> Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = Color(0xFF4CAF50)
                            )
                            else -> Icon(
                                Icons.Default.ArrowDownward,
                                contentDescription = null,
                                tint = Color.White
                            )
                        }
                    },
                    enabled = downloadState !is DownloadState.Downloading &&
                        downloadState !is DownloadState.Success,
                    onClick = { onDownload(current) }
                )
                if (onDelete != null) {
                    ViewerAction(
                        label = stringResource(R.string.photos_action_delete),
                        icon = {
                            Icon(
                                imageVector = androidx.compose.material.icons.Icons.Default.Delete,
                                contentDescription = null,
                                tint = Color(0xFFFF8A80)
                            )
                        },
                        enabled = !isFavoriteMutating,
                        onClick = { deleteConfirmPhoto = current }
                    )
                }
                }
            }
        }

        // ---- Details page ----
        //
        // Reached two ways, both of which should feel like the same destination: the "i" action
        // and a swipe up from the photo. It slides in from the bottom (matching the upward gesture)
        // and leaves the same way.
        AnimatedVisibility(
            visible = showInfo,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            PhotoInfoCard(
                photo = current,
                repository = repository,
                onDismiss = { showInfo = false },
                allPeople = allPeople,
                onOpenPerson = onOpenPersonFromInfo,
                onRejectPerson = onRejectPersonFromInfo,
                onReassignPerson = onReassignPersonFromInfo,
                onOpenLocation = onOpenLocationFromInfo,
                // Deliberately NOT fillMaxSize: the card sizes itself to its content and only
                // caps at a fraction of the screen. A full-screen sheet buried the photo under a
                // large empty block.
                //
                // NOTE: no alpha/translation parallax here. An earlier version faded the card in
                // proportionally to `upwardDrag`, but that value is reset to 0 the moment the
                // finger lifts — so the card settled at alpha 0.5 and looked permanently
                // see-through. `AnimatedVisibility` already handles the entrance.
                modifier = Modifier.fillMaxWidth()
            )
        }

        deleteConfirmPhoto?.let { target ->
            app.acloudroid.qwq.ui.design.AppAlertDialog(
                onDismissRequest = { deleteConfirmPhoto = null },
                title = stringResource(R.string.photos_trash_confirm_title),
                summary = stringResource(R.string.photos_trash_confirm_single_msg),
                confirmText = stringResource(R.string.photos_action_delete),
                dismissText = stringResource(R.string.action_cancel),
                isDestructive = true,
                useFilledConfirmInMaterial = true,
                onConfirm = {
                    deleteConfirmPhoto = null
                    onDelete?.invoke(target)
                }
            )
        }

        expungeConfirmPhoto?.let { target ->
            app.acloudroid.qwq.ui.design.AppAlertDialog(
                onDismissRequest = { expungeConfirmPhoto = null },
                title = stringResource(R.string.photos_recently_deleted_expunge_title),
                summary = stringResource(R.string.photos_recently_deleted_expunge_msg, 1),
                confirmText = stringResource(R.string.photos_recently_deleted_delete_forever),
                dismissText = stringResource(R.string.action_cancel),
                isDestructive = true,
                useFilledConfirmInMaterial = true,
                onConfirm = {
                    expungeConfirmPhoto = null
                    onExpungeFromTrash?.invoke(target)
                }
            )
        }
    }
}

@Composable
private fun ViewerAction(
    label: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick, enabled = enabled) { icon() }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) Color.White else Color.White.copy(alpha = 0.5f),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** True for anything that should play rather than display. Mirrors the grid's badge rule. */
private fun isVideo(photo: PhotoAssetEntity): Boolean =
    photo.mediaType == "VIDEO" ||
        photo.filename.endsWith(".mp4", ignoreCase = true) ||
        photo.filename.endsWith(".mov", ignoreCase = true)

@Composable
private fun downloadLabel(state: DownloadState): String = when (state) {
    is DownloadState.Downloading -> stringResource(R.string.viewer_action_dl_active)
    is DownloadState.Success -> stringResource(R.string.viewer_action_dl_done)
    else -> stringResource(R.string.viewer_action_dl_idle)
}

/**
 * Decides how many pages a finished horizontal swipe should advance, in -1 / 0 / +1.
 *
 * Pure so the rule can be unit tested.
 *
 * ## Sign convention (measured, not assumed)
 *
 * A leftward swipe — finger moving towards smaller x — produces a NEGATIVE `totalDragX`. This was
 * verified on a device by logging `calculatePan().x` per frame during a left swipe: every frame
 * reported about -11.5. Both parameters now describe the finger's direction of travel:
 *
 *   negative = swiped left  = next photo
 *   positive = swiped right = previous photo
 *
 * An earlier version assumed the opposite (that `calculatePan` reported *content* movement, whose
 * sign is flipped) and every swipe went backwards as a result.
 *
 * ## Why direction comes from distance
 *
 * The velocity at release is unreliable in both magnitude and sign: a finger that has flicked and
 * then settles can decelerate to nothing, or briefly rebound the other way. So the gesture's own
 * direction of travel is authoritative; velocity only decides whether the swipe was decisive
 * enough to skip the distance requirement.
 */
internal fun pagesFromSwipe(
    totalDragX: Float,
    velocityMagnitude: Float,
    screenWidthPx: Float
): Int {
    val width = screenWidthPx.coerceAtLeast(1f)
    val speed = abs(velocityMagnitude)

    // Distance decides the DIRECTION; velocity only decides HOW decisive the gesture was.
    //
    // `totalDragX < 0` means the finger moved left (measured on device), which is the
    // "next photo" gesture.
    val direction = when {
        totalDragX < 0f -> 1
        totalDragX > 0f -> -1
        else -> 0
    }
    if (direction == 0) return 0

    return when {
        // A decisive flick commits regardless of distance.
        speed > FLING_MIN_VELOCITY_PX_PER_SEC -> direction
        abs(totalDragX) >= width * PAGE_COMMIT_FRACTION -> direction
        else -> 0
    }
}

@Composable
private fun viewerDate(timestamp: Long): String {
    if (timestamp <= 0) return stringResource(R.string.photo_info_unknown_date)
    return SimpleDateFormat(stringResource(R.string.photo_info_date_format_zh), Locale.getDefault()).format(Date(timestamp))
}

private fun viewerTime(timestamp: Long): String {
    if (timestamp <= 0) return ""
    return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestamp))
}

/**
 * Fraction of the screen width a horizontal drag must cover to change page.
 *
 * A quarter, not a half. Half means the user has to drag most of the way across before anything
 * happens, which reads as "the swipe did not work" and makes them swipe again. A quarter matches
 * the feel of a system gallery: a deliberate flick moves one photo.
 */
private const val PAGE_COMMIT_FRACTION = 0.25f

/**
 * Speed (px/s) above which a horizontal swipe counts as a page change.
 *
 * 600 rather than a higher value: on a real device a comfortable flick was regularly measuring
 * under 800, so the threshold was rejecting swipes the user considered deliberate. Combined with
 * the bounce rejection in [pagesFromSwipe], a lower bar does not make the gesture twitchy — stray
 * or reversing motion is discarded by direction, not by magnitude.
 */
private const val FLING_MIN_VELOCITY_PX_PER_SEC = 600f

/** Grid thumbnail corner radius (matches MonthRow's `RoundedCornerShape(8.dp)`). */
private val THUMB_CORNER_DP = 8.dp

/** Subtle floating-card corner radius reached during downward drag-to-dismiss. */
private val DRAG_MAX_CORNER_DP = 16.dp

/** Logcat tag for the viewer's own diagnostics (debug builds only). */
private const val TAG_VIEWER = "PhotoViewer"


