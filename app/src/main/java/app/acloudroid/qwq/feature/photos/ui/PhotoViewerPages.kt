package app.acloudroid.qwq.feature.photos.ui

import app.acloudroid.qwq.R
import app.acloudroid.qwq.ui.design.AppActionTooltip
import androidx.compose.ui.res.stringResource
import android.util.Log
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.SubcomposeAsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import app.acloudroid.qwq.di.rememberAppContainer
import app.acloudroid.qwq.feature.photos.data.PhotoRepository
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageLoaderFactory
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageModel
import app.acloudroid.qwq.feature.photos.data.image.ImageLoadFailure
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * One image page of the full-screen viewer, with a two-layer progressive reveal.
 *
 * ## Why two layers
 *
 * The old viewer showed a spinner until a full-size image arrived. That reads as "broken" on a
 * slow link, and the thumbnail the user just tapped was already decoded and sitting in Coil's
 * memory cache. So:
 *
 *  - **Base layer** asks for the *same* `THUMB` cache key the grid populated, with
 *    [ICloudImageModel.cacheOnly] set and both cache policies read-only. It hits memory almost
 *    always, costing no network at all, and paints immediately.
 *  - **Sharp layer** requests MEDIUM (or ORIGINAL after an explicit zoom) and is faded in once it
 *    resolves, over the base image. Nothing is ever shown as a spinner over an empty screen.
 *
 * ## What must NOT regress
 *
 * This page carries two behaviours that were expensive to get right:
 *
 *  1. **HDR degrade chain (ISS-023).** Apple's high-bit-depth originals (`16-bit PNG`, `10-bit
 *     HEVC`) fail to decode on Android entirely. On a decode failure — as opposed to a dead URL —
 *     the request drops to MEDIUM. The state flip is deferred by one frame (`withFrameNanos`),
 *     because mutating it inline from `onError` does not rebuild the AsyncImage: the callback runs
 *     while Coil is still finishing the failing request, and the new model would be swallowed.
 *     `isDegrading` covers that gap so the error panel is never painted in between.
 *
 *  2. **Dead-URL recovery (P2-004 / P2-011).** A 403/410 means the CDN signature aged out; that is
 *     worth exactly one re-mint. A decoder failure returns the same broken bytes however many new
 *     URLs are minted, so it must NOT burn a lookup (that was P2-011).
 */
@OptIn(UnstableApi::class)
@Composable
fun ImageViewerPage(
    photo: PhotoAssetEntity,
    repository: PhotoRepository,
    /** True for the primary rendition (current page), false for neighbours that only pre-warm. */
    isActive: Boolean,
    /**
     * Reports how much the page wants to own horizontal drags.
     *
     * 0 = none (the pager may page), 1 = fully (the image is zoomed and the user is inspecting
     * it). Without this, a horizontal swipe while zoomed would turn the page instead of panning
     * the picture — the single most jarring thing a gallery viewer can do.
     */
    onZoomChanged: (Float) -> Unit = {},
    /** Tap on the image: toggles the viewer chrome (immersive mode). */
    onToggleChrome: () -> Unit = {},
    /** Horizontal drag reported while the image still is not sure whether it is a vertical one. */
    onHorizontalDrag: (drag: Offset) -> Unit = {},

    /** Horizontal drag started: fires once, before any [onHorizontalDrag]. */
    onHorizontalDragStart: () -> Unit = {},
    /** 2D dismiss drag offset in stable window pixels (positive y = downward). */
    onDismissDrag: (offset: Offset) -> Unit = {},
    /** Vertical drag released at [offset] (window px) with vertical [velocityY] (px/s, positive = down). */
    onDismissDragEnd: (offset: Offset, velocityY: Float) -> Unit = { _, _ -> },
    /**
     * Horizontal drag released.
     *
     * @param totalDragX total horizontal travel of the gesture in px; negative = leftward.
     * @param velocityMagnitude peak horizontal speed of the gesture in px/s, non-negative.
     *   Direction is NOT encoded here — [totalDragX] decides it. Keeping velocity directionless
     *   removes the conflict between `calculatePan` and `VelocityTracker`, which report opposite
     *   signs.
     */
    onHorizontalDragEnd: (totalDragX: Float, velocityMagnitude: Float) -> Unit = { _, _ -> },
    /** Reports Live Photo state and provides a toggle action to the parent top bar. */
    onLiveStateReport: (isLivePlaying: Boolean, togglePlay: () -> Unit) -> Unit = { _, _ -> },
    /** Reports decoded image intrinsic dimensions as a fallback when entity width/height is missing. */
    onImageIntrinsicSize: (Size) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val container = rememberAppContainer()
    val imageLoader = remember { ICloudImageLoaderFactory.get(context, container) }

    var reloadToken by remember(photo.id) { mutableIntStateOf(0) }
    var retryCount by remember(photo.id) { mutableIntStateOf(0) }
    var loadFailed by remember(photo.id) { mutableStateOf(false) }
    var isUrlIssue by remember(photo.id) { mutableStateOf(false) }
    var degradedToMedium by remember(photo.id) { mutableStateOf(false) }
    var isDegrading by remember(photo.id) { mutableStateOf(false) }

    // Live Photo state and playback
    val isLivePhoto = photo.mediaType == "LIVE_PHOTO" || (photo.mediaType != "VIDEO" && !photo.videoComplUrl.isNullOrBlank())
    var liveVideoUrl by remember(photo.id) {
        val mem = repository.peekMemoryUrls(photo.masterId)
        val initial = if (mem != null && mem.fetchedAt >= photo.urlFetchedAt && !mem.urls.videoComplUrl.isNullOrBlank()) {
            mem.urls.videoComplUrl
        } else {
            photo.videoComplUrl
        }
        mutableStateOf(initial)
    }
    var liveUrlFetchedAt by remember(photo.id) {
        val mem = repository.peekMemoryUrls(photo.masterId)
        mutableStateOf(if (mem != null && mem.fetchedAt >= photo.urlFetchedAt) mem.fetchedAt else photo.urlFetchedAt)
    }
    var isLivePlaying by remember(photo.id) { mutableStateOf(false) }

    val toggleLivePlay: () -> Unit = remember(photo.id, photo.masterId, liveVideoUrl, liveUrlFetchedAt, isLivePhoto) {
        {
            if (isLivePhoto) {
                if (isLivePlaying) {
                    isLivePlaying = false
                } else {
                    val isLocalLive = liveVideoUrl?.startsWith("file://", ignoreCase = true) == true
                    val mem = repository.peekMemoryUrls(photo.masterId)
                    val memFresh = mem != null &&
                        !mem.urls.videoComplUrl.isNullOrBlank() &&
                        (System.currentTimeMillis() - mem.fetchedAt) <= 12 * 60 * 1000L
                    val currentStale = !isLocalLive && (liveVideoUrl.isNullOrBlank() ||
                        (System.currentTimeMillis() - liveUrlFetchedAt) > 12 * 60 * 1000L)

                    if (memFresh) {
                        liveVideoUrl = mem!!.urls.videoComplUrl
                        liveUrlFetchedAt = mem.fetchedAt
                        isLivePlaying = true
                    } else if (currentStale) {
                        scope.launch {
                            val refreshed = repository.refreshUrlsForMaster(photo.masterId, force = true).getOrNull()
                            if (!refreshed?.videoComplUrl.isNullOrBlank()) {
                                liveVideoUrl = refreshed.videoComplUrl
                                liveUrlFetchedAt = System.currentTimeMillis()
                                isLivePlaying = true
                            } else if (!liveVideoUrl.isNullOrBlank()) {
                                // Best-effort fallback to existing URL if refresh failed
                                isLivePlaying = true
                            }
                        }
                    } else {
                        isLivePlaying = true
                    }
                }
            }
        }
    }

    LaunchedEffect(isActive, isLivePlaying, toggleLivePlay) {
        if (isActive) {
            onLiveStateReport(isLivePlaying, toggleLivePlay)
        }
    }

    var liveFirstFrameRendered by remember(photo.id) { mutableStateOf(false) }

    val livePlayer = remember(liveVideoUrl, isLivePlaying, isActive) {
        val url = liveVideoUrl
        if (!isLivePhoto || !isLivePlaying || !isActive || url.isNullOrBlank()) null
        else {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(url))
                prepare()
                playWhenReady = true
                repeatMode = Player.REPEAT_MODE_OFF
                addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() {
                        liveFirstFrameRendered = true
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED) {
                            isLivePlaying = false
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        Log.w(TAG, "Live Photo playback error: ${error.message}")
                        val code = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                        if (code == 403 || code == 410) {
                            scope.launch {
                                val refreshed = repository.refreshUrlsForMaster(photo.masterId, force = true).getOrNull()
                                if (refreshed != null && !refreshed.videoComplUrl.isNullOrBlank()) {
                                    liveVideoUrl = refreshed.videoComplUrl
                                    liveUrlFetchedAt = System.currentTimeMillis()
                                } else {
                                    isLivePlaying = false
                                }
                            }
                        } else {
                            isLivePlaying = false
                        }
                    }
                })
            }
        }
    }

    // Reset first-frame flag whenever a new ExoPlayer instance is created (or stopped) so the
    // still photo stays seamlessly visible underneath until the new player actually paints frame 0.
    LaunchedEffect(livePlayer) {
        liveFirstFrameRendered = false
        val p = livePlayer ?: return@LaunchedEffect
        while (!liveFirstFrameRendered) {
            if (p.playbackState == Player.STATE_READY &&
                p.isPlaying &&
                p.videoSize.width > 0 &&
                p.currentPosition > 0L
            ) {
                liveFirstFrameRendered = true
                break
            }
            kotlinx.coroutines.delay(50)
        }
    }

    DisposableEffect(livePlayer) {
        onDispose { livePlayer?.release() }
    }

    // Synchronously grab the already-decoded grid thumbnail (or cached original) from Coil's RAM
    // cache so Frame 0 of the open transition paints instantaneously with zero async/crossfade gap.
    val instantBitmap = remember(photo.id) {
        ICloudImageLoaderFactory.peekCachedBitmap(photo.id)?.asImageBitmap()
    }
    LaunchedEffect(photo.id, instantBitmap) {
        if (instantBitmap != null && instantBitmap.width > 0 && instantBitmap.height > 0) {
            onImageIntrinsicSize(Size(instantBitmap.width.toFloat(), instantBitmap.height.toFloat()))
        }
    }

    // Base layer is ready once it has painted something. Until then the screen stays black rather
    // than flashing a spinner or a white frame during the hero transition.
    var baseReady by remember(photo.id) { mutableStateOf(instantBitmap != null) }

    val quality = if (degradedToMedium) {
        ICloudImageModel.Quality.MEDIUM
    } else {
        ICloudImageModel.Quality.ORIGINAL
    }

    val baseModel = remember(photo.id) { ICloudImageModel.cacheOnlyThumb(photo) }
    val sharpModel = remember(photo.id, reloadToken, quality) {
        ICloudImageModel.fromEntity(photo, quality)
    }

    // Fade the sharp layer in over the base. 220ms is long enough to read as a blend, short enough
    // that it never feels like waiting.
    var sharpVisible by remember(photo.id, reloadToken) { mutableStateOf(false) }
    val sharpAlpha by animateFloatAsState(
        targetValue = if (sharpVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "sharpFade"
    )

    // Pinch/drag state. Reset per photo so swiping to the next image never inherits a zoom.
    val zoom = remember(photo.id) { ZoomState() }

    // Publish the current zoom to the pager ancestor: while the image is zoomed, a horizontal drag
    // belongs to the image (panning to its edge), not to page navigation.
    LaunchedEffect(photo.id, zoom) {
        snapshotFlow { zoom.isZoomedIn }.collect { onZoomChanged(if (it) 1f else 0f) }
    }


    // Stable layout coordinates so dismiss drag tracks window-space finger coordinates and
    // stays 100% immune to feedback oscillation while the parent layer scales and translates.
    var pageCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { pageCoords = it }
            .pointerInput(photo.id) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()

                    fun toWindowPos(local: Offset): Offset {
                        val coords = pageCoords
                        return if (coords != null && coords.isAttached) {
                            coords.localToWindow(local)
                        } else {
                            local
                        }
                    }

                    val downWindowPos = toWindowPos(down.position)
                    val horizontalVelocityTracker = VelocityTracker()
                    horizontalVelocityTracker.addPosition(down.uptimeMillis, down.position)
                    val verticalVelocityTracker = VelocityTracker()
                    verticalVelocityTracker.addPosition(down.uptimeMillis, downWindowPos)

                    var totalLocalPan = Offset.Zero
                    var totalWindowPan = Offset.Zero
                    var pinchDetected = false
                    var verticalDecided = false
                    var dismissDragActive = false
                    var horizontalMoved = false
                    val startedAtRest = !zoom.isZoomedIn
                    var peakHorizontalSpeed = 0f

                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size >= 2) pinchDetected = true

                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        event.changes.firstOrNull()?.let { change ->
                            horizontalVelocityTracker.addPosition(change.uptimeMillis, change.position)
                            val winPos = toWindowPos(change.position)
                            verticalVelocityTracker.addPosition(change.uptimeMillis, winPos)
                            totalWindowPan = winPos - downWindowPos
                        }

                        if (horizontalMoved) {
                            val speed = abs(horizontalVelocityTracker.calculateVelocity().x)
                            if (speed > peakHorizontalSpeed) peakHorizontalSpeed = speed
                        }

                        // --- Pinch: always a zoom, never navigation. ---
                        if (pinchDetected) {
                            if (zoomChange != 1f) {
                                zoom.applyGesture(
                                    centroid = event.calculateCentroid(useCurrent = false),
                                    pan = panChange,
                                    zoomFactor = zoomChange
                                )
                            }
                            event.changes.forEach { it.consume() }
                            continue
                        }

                        // Once zoomed, a one-finger drag pans the picture.
                        if (!startedAtRest) {
                            if (panChange != Offset.Zero) {
                                zoom.applyGesture(
                                    centroid = event.calculateCentroid(useCurrent = false),
                                    pan = panChange,
                                    zoomFactor = 1f
                                )
                            }
                            event.changes.forEach { it.consume() }
                            continue
                        }

                        totalLocalPan += panChange

                        // Decide the axis once, then commit.
                        if (!verticalDecided && !horizontalMoved &&
                            abs(totalWindowPan.y) > abs(totalWindowPan.x) * VERTICAL_DOMINANCE &&
                            abs(totalWindowPan.y) > TOUCH_SLOP
                        ) {
                            verticalDecided = true
                        } else if (!verticalDecided && !horizontalMoved &&
                            abs(totalWindowPan.x) > abs(totalWindowPan.y) * VERTICAL_DOMINANCE &&
                            abs(totalWindowPan.x) > TOUCH_SLOP
                        ) {
                            horizontalMoved = true
                            onHorizontalDragStart()
                        }

                        when {
                            verticalDecided -> {
                                event.changes.forEach { it.consume() }
                                // Only enter free 2D dismiss drag once downward travel starts;
                                // pure upward drags stay clean for opening the EXIF details sheet.
                                if (totalWindowPan.y > 0f || dismissDragActive) {
                                    dismissDragActive = true
                                    onDismissDrag(totalWindowPan)
                                }
                            }
                            horizontalMoved -> {
                                event.changes.forEach { it.consume() }
                                onHorizontalDrag(panChange)
                            }
                            else -> Unit
                        }
                    } while (event.changes.any { it.pressed })

                    when {
                        verticalDecided -> {
                            val velocityY = verticalVelocityTracker.calculateVelocity().y
                            onDismissDragEnd(totalWindowPan, velocityY)
                        }
                        horizontalMoved -> {
                            onHorizontalDragEnd(totalLocalPan.x, peakHorizontalSpeed)
                        }
                        else -> Unit
                    }
                }
            }
            .pointerInput(photo.id, isLivePhoto, liveVideoUrl) {
                // Double-tap zooms about the tapped point. `detectTapGestures` is a separate
                // pointerInput so it does not compete with the transform detector above.
                detectTapGestures(
                    onDoubleTap = { point ->
                        // Animated rather than applied instantly: a snap to 1.8x reads as a jump
                        // cut, while a short spring makes the gesture feel like it "did" something.
                        scope.launch { zoom.animateToggle(point) }
                    },
                    onTap = { onToggleChrome() },
                    onLongPress = {
                        toggleLivePlay()
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        // ## Where the zoom transform must live
        //
        // The transform is applied to the OUTER box, not to the images. Applying it to each image
        // scaled the bitmap inside its own layout bounds — but those bounds never grow, so the
        // enlarged image was simply clipped back to the original rectangle. On screen that reads
        // as "the picture zooms behind its own frame": the visible area stayed the same size and
        // only the content inside it changed.
        //
        // Putting the transform on the container lets the scaled content draw outside the original
        // bounds and be clipped by the viewer (which fills the screen) instead.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoom.scale
                    scaleY = zoom.scale
                    translationX = zoom.offsetX
                    translationY = zoom.offsetY
                }
                .onSizeChanged { size ->
                    // The image is drawn with `ContentScale.Fit`, so the drawn content is the
                    // container scaled down to the image's aspect ratio. That is what the pan clamp
                    // needs.
                    val containerSize = androidx.compose.ui.geometry.Size(
                        size.width.toFloat(),
                        size.height.toFloat()
                    )
                    zoom.onContainerSized(containerSize, fittedSize(containerSize, photo))
                }
        ) {
        // ---- Base layer: synchronous RAM bitmap (Frame 0 instant) or cache-only fallback ----
        if (instantBitmap != null) {
            Image(
                bitmap = instantBitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(context)
                    .data(baseModel)
                    .size(coil.size.Size.ORIGINAL)
                    .crossfade(false)
                    .memoryCachePolicy(CachePolicy.READ_ONLY)
                    .diskCachePolicy(CachePolicy.READ_ONLY)
                    .networkCachePolicy(CachePolicy.DISABLED)
                    .build(),
                imageLoader = imageLoader,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onSuccess = { state ->
                    baseReady = true
                    val s = state.painter.intrinsicSize
                    if (s.width.isFinite() && s.height.isFinite() && s.width > 0f && s.height > 0f) {
                        onImageIntrinsicSize(s)
                    }
                },
                // No loading/error slots for the base layer: it is decoration. A miss is silent and
                // the sharp layer covers for it.
                modifier = Modifier.fillMaxSize()
            )
        }

        // ---- Sharp layer: the real image ----
        // Kept out of the tree until the sharp request is worth showing, and always drawn *above*
        // the base so the fade uncovers detail rather than hiding it.
        SubcomposeAsyncImage(
            model = ImageRequest.Builder(context)
                .data(sharpModel)
                // Bound the decode to a sane resolution; 12288x8192 drone shots would otherwise
                // need ~400MB for a single bitmap.
                .size(2048)
                .crossfade(false)
                .build(),
            imageLoader = imageLoader,
            contentDescription = photo.filename,
            contentScale = ContentScale.Fit,
            onSuccess = { state ->
                sharpVisible = true
                val s = state.painter.intrinsicSize
                if (s.width.isFinite() && s.height.isFinite() && s.width > 0f && s.height > 0f) {
                    onImageIntrinsicSize(s)
                }
            },
            onError = { state ->
                val throwable = state.result.throwable
                val httpCode = ImageLoadFailure.httpCodeOf(throwable)
                isUrlIssue = ImageLoadFailure.isExpiredUrl(throwable)

                when {
                    isUrlIssue && retryCount < MAX_IMAGE_RETRY -> {
                        retryCount++
                        Log.i(
                            TAG,
                            "image url expired (HTTP $httpCode), re-minting master=${photo.masterId}, " +
                                "retry=$retryCount"
                        )
                        scope.launch {
                            // force = true: a deliberate single-asset action must not be vetoed by
                            // the grid-thumbnail dedup window (P2-011).
                            val refreshed = repository.refreshUrlsForMaster(photo.masterId, force = true)
                            if (refreshed.isSuccess) {
                                reloadToken++
                            } else {
                                loadFailed = true
                            }
                        }
                    }

                    // Not a URL problem -> almost certainly the high-bit-depth decode failure.
                    // Drop to the medium rendition and try once more (ISS-023).
                    !isUrlIssue && quality == ICloudImageModel.Quality.ORIGINAL -> {
                        Log.w(
                            TAG,
                            "original decode failed master=${photo.masterId} " +
                                "error=${throwable.message}, degrading to MEDIUM"
                        )
                        isDegrading = true
                        scope.launch {
                            // Deferred by one frame on purpose: see this function's header.
                            withFrameNanos { }
                            degradedToMedium = true
                        }
                    }

                    else -> {
                        Log.w(
                            TAG,
                            "image decode failed master=${photo.masterId} " +
                                "quality=$quality error=${throwable.message}"
                        )
                        isDegrading = false
                        loadFailed = true
                    }
                }
            },
            // No spinner slot. The base layer is the loading state.
            loading = {},
            error = {
                // Only surface a failure when there is nothing behind it either — otherwise the
                // (possibly blurry) base image is a better answer than an error card.
                if (!baseReady && !isDegrading) {
                    ViewerErrorPanel(
                        message = when {
                            isUrlIssue -> stringResource(R.string.viewer_err_link_invalid)
                            degradedToMedium -> stringResource(R.string.viewer_err_hdr_degraded)
                            else -> stringResource(R.string.viewer_err_decode_failed)
                        }
                    )
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = sharpAlpha }
        )

        if (isLivePlaying && livePlayer != null) {
            AndroidView(
                factory = { ctx ->
                    (android.view.LayoutInflater.from(ctx).inflate(
                        app.acloudroid.qwq.R.layout.view_texture_player, null, false
                    ) as PlayerView).apply {
                        player = livePlayer
                        useController = false
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { view ->
                    // Critical: when liveVideoUrl refreshes after a 403/410, `livePlayer` becomes
                    // a new ExoPlayer while AndroidView stays mounted. Rebind it here so its
                    // TextureView receives decoded frames instead of staying stuck on the dead player.
                    if (view.player !== livePlayer) {
                        view.player = livePlayer
                    }
                },
                onRelease = { view ->
                    view.player = null
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (liveFirstFrameRendered) 1f else 0f }
            )
        }

        if (!baseReady && !sharpVisible && !loadFailed) {
            // Nothing at all to show yet: stay black instead of a spinner. This is the frame or
            // two after the hero transition starts, before the cached bitmap is painted.
            Box(modifier = Modifier.fillMaxSize().background(Color.Black))
        }
        } // end transform container
    }
}

/**
 * Video page.
 *
 * The player is created only while [isActive] and released the moment the page scrolls out of the
 * window. Holding several `ExoPlayer`s alive exhausts hardware decoders quickly (3–4 instances is
 * enough to break `MediaCodec` on an emulator), so this is not an optimisation — it is required.
 *
 * URL re-minting (P2-002) and the human-readable failure states (P2-007) are preserved as-is.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoViewerPage(
    photo: PhotoAssetEntity,
    repository: PhotoRepository,
    isActive: Boolean,
    chromeVisible: Boolean = true,
    chromeAlpha: () -> Float = { 1f },
    onToggleChrome: () -> Unit = {},
    onVideoSize: (Size) -> Unit = {},
    onDismissDrag: (offset: Offset) -> Unit = {},
    onDismissDragEnd: (offset: Offset, velocityY: Float) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pageCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    val initialUrl = remember(photo.id) {
        photo.originalUrl ?: photo.medUrl ?: photo.thumbUrl
    }

    var currentUrl by remember(photo.id) { mutableStateOf(initialUrl) }
    var retryCount by remember(photo.id) { mutableIntStateOf(0) }
    var playerError by remember(photo.id) { mutableStateOf<String?>(null) }
    var lastPosition by remember(photo.id) { mutableLongStateOf(0L) }
    // Reset first-frame flag whenever currentUrl refreshes (e.g. after 403/410 re-mint) so the
    // cover stays cleanly visible until the NEW ExoPlayer actually renders a frame to TextureView.
    var firstFrameRendered by remember(photo.id, currentUrl) { mutableStateOf(false) }
    var isPlaying by remember(photo.id) { mutableStateOf(false) }
    var isBuffering by remember(photo.id) { mutableStateOf(true) }
    var isEnded by remember(photo.id) { mutableStateOf(false) }
    var isMuted by remember(photo.id) { mutableStateOf(false) }
    var playbackPositionMs by remember(photo.id) { mutableLongStateOf(0L) }
    var durationMs by remember(photo.id) { mutableLongStateOf(photo.duration.coerceAtLeast(0L)) }
    var isScrubbing by remember(photo.id) { mutableStateOf(false) }
    var scrubPositionMs by remember(photo.id) { mutableLongStateOf(0L) }

    val instantBitmap = remember(photo.id) {
        ICloudImageLoaderFactory.peekCachedBitmap(photo.id)?.asImageBitmap()
    }

    if (currentUrl.isNullOrBlank()) {
        ViewerErrorPanel(message = stringResource(R.string.viewer_err_no_video_link))
        return
    }

    if (!isActive) {
        // Not the focused page: keep a static thumbnail instead of a decoder.
        if (instantBitmap != null) {
            Image(
                bitmap = instantBitmap,
                contentDescription = photo.filename,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(context)
                    .data(ICloudImageModel.cacheOnlyThumb(photo))
                    .size(coil.size.Size.ORIGINAL)
                    .crossfade(false)
                    .memoryCachePolicy(CachePolicy.READ_ONLY)
                    .diskCachePolicy(CachePolicy.READ_ONLY)
                    .networkCachePolicy(CachePolicy.DISABLED)
                    .build(),
                imageLoader = ICloudImageLoaderFactory.get(context, rememberAppContainer()),
                contentDescription = photo.filename,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
        return
    }

    fun handleExpiredUrl(code: Int) {
        if (currentUrl?.startsWith("file://", ignoreCase = true) == true) return
        if (retryCount >= MAX_VIDEO_RETRY) {
            playerError = context.getString(R.string.viewer_err_video_expired, code)
            return
        }
        retryCount++
        Log.i(
            TAG,
            "video url expired (HTTP $code), refreshing master=${photo.masterId}, retry=$retryCount"
        )
        scope.launch {
            val refreshed = repository.refreshUrlsForMaster(photo.masterId, force = true).getOrNull()
            val newUrl = refreshed?.originalUrl ?: refreshed?.medUrl ?: refreshed?.thumbUrl
            if (!newUrl.isNullOrBlank() && newUrl != currentUrl) {
                currentUrl = newUrl
                playerError = null
            } else {
                playerError = context.getString(R.string.viewer_err_video_refresh_failed_code, code)
            }
        }
    }

    val exoPlayer = remember(currentUrl, isActive) {
        val url = currentUrl ?: return@remember null
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(url))
            prepare()
            if (lastPosition > 0) seekTo(lastPosition)
            volume = if (isMuted) 0f else 1f
            playWhenReady = true

            addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    firstFrameRendered = true
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        onVideoSize(Size(videoSize.width.toFloat(), videoSize.height.toFloat()))
                    }
                }

                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }

                override fun onPlaybackStateChanged(state: Int) {
                    isBuffering = state == Player.STATE_BUFFERING
                    isEnded = state == Player.STATE_ENDED
                    if (duration > 0L) durationMs = duration
                }

                override fun onPlayerError(error: PlaybackException) {
                    lastPosition = currentPosition
                    val code =
                        (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode

                    when {
                        code == 410 || code == 403 -> handleExpiredUrl(code)
                        code == 404 -> playerError = context.getString(R.string.viewer_err_video_deleted)
                        code != null -> playerError = context.getString(R.string.viewer_err_network_code, code)
                        else -> playerError = context.getString(R.string.viewer_err_play_failed, error.errorCodeName)
                    }
                }
            })
        }
    }

    LaunchedEffect(exoPlayer, isMuted) {
        exoPlayer?.volume = if (isMuted) 0f else 1f
    }

    // Poll playback position for the Compose seekbar and act as a safety net so the cover image
    // can never stay stuck if a device codec renders before the first-frame callback registers.
    LaunchedEffect(exoPlayer) {
        val p = exoPlayer ?: return@LaunchedEffect
        while (true) {
            if (!isScrubbing) {
                playbackPositionMs = p.currentPosition.coerceAtLeast(0L)
            }
            if (p.duration > 0L) {
                durationMs = p.duration
            }
            if (!firstFrameRendered &&
                p.playbackState == Player.STATE_READY &&
                p.videoSize.width > 0 &&
                p.currentPosition > 150L
            ) {
                firstFrameRendered = true
            }
            delay(200L)
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer?.release() }
    }

    if (playerError != null) {
        ViewerErrorPanel(
            title = stringResource(R.string.viewer_title_play_failed),
            message = playerError ?: "",
            actionLabel = stringResource(R.string.viewer_action_retry)
        ) {
            retryCount = 0
            playerError = null
            scope.launch {
                val refreshed = repository.refreshUrlsForMaster(photo.masterId, force = true).getOrNull()
                val newUrl = refreshed?.originalUrl ?: refreshed?.medUrl ?: refreshed?.thumbUrl
                if (!newUrl.isNullOrBlank()) {
                    currentUrl = newUrl
                } else {
                    playerError = context.getString(R.string.viewer_err_video_refresh_failed)
                }
            }
        }
    } else {
        Box(modifier = Modifier.fillMaxSize()) {
            // ---- Layer 1: Video surface + tap-to-toggle-immersive + vertical dismiss gesture ----
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { pageCoords = it }
                    .pointerInput(photo.id) {
                        // Handle downward dismiss / upward details without stealing horizontal
                        // HorizontalPager swipes or taps.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)

                            fun toWindowPos(local: Offset): Offset {
                                val coords = pageCoords
                                return if (coords != null && coords.isAttached) {
                                    coords.localToWindow(local)
                                } else {
                                    local
                                }
                            }

                            val downWindowPos = toWindowPos(down.position)
                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(down.uptimeMillis, downWindowPos)

                            var totalWindowPan = Offset.Zero
                            var verticalDecided = false
                            var dismissDragActive = false
                            var abandoned = false

                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.count { it.pressed } >= 2) {
                                    abandoned = true
                                    break
                                }
                                val change = event.changes.firstOrNull() ?: break
                                val winPos = toWindowPos(change.position)
                                velocityTracker.addPosition(change.uptimeMillis, winPos)
                                totalWindowPan = winPos - downWindowPos

                                if (!verticalDecided && !abandoned) {
                                    if (abs(totalWindowPan.y) > abs(totalWindowPan.x) * VERTICAL_DOMINANCE &&
                                        abs(totalWindowPan.y) > TOUCH_SLOP
                                    ) {
                                        verticalDecided = true
                                    } else if (abs(totalWindowPan.x) > TOUCH_SLOP) {
                                        abandoned = true
                                    }
                                }

                                if (verticalDecided) {
                                    event.changes.forEach { it.consume() }
                                    if (totalWindowPan.y > 0f || dismissDragActive) {
                                        dismissDragActive = true
                                        onDismissDrag(totalWindowPan)
                                    }
                                }
                            } while (event.changes.any { it.pressed })

                            if (verticalDecided) {
                                val velocityY = velocityTracker.calculateVelocity().y
                                onDismissDragEnd(totalWindowPan, velocityY)
                            }
                        }
                    }
                    .pointerInput(photo.id) {
                        detectTapGestures(
                            onTap = { onToggleChrome() }
                        )
                    }
            ) {
                AndroidView(
                    factory = { ctx ->
                        (android.view.LayoutInflater.from(ctx).inflate(
                            app.acloudroid.qwq.R.layout.view_texture_player, null, false
                        ) as PlayerView).apply {
                            player = exoPlayer
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            // Compose renders our non-overlapping playback bar above bottom actions.
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                        }
                    },
                    update = { view ->
                        // Critical: when an expired URL refreshes and `exoPlayer` is recreated,
                        // rebind the new ExoPlayer to this PlayerView so its TextureView receives
                        // video frames instead of playing audio-only on a detached player.
                        if (view.player !== exoPlayer) {
                            view.player = exoPlayer
                        }
                        view.keepScreenOn = isPlaying
                    },
                    onRelease = { view ->
                        view.keepScreenOn = false
                        view.player = null
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Instant cover bitmap keeps the open transition crisp until frame 1 hits TextureView.
                if (!firstFrameRendered && instantBitmap != null) {
                    Image(
                        bitmap = instantBitmap,
                        contentDescription = photo.filename,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // ---- Layer 2: Center buffering indicator or Play/Pause button ----
            if (isBuffering && !isEnded) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    app.acloudroid.qwq.ui.design.AppCircularProgressIndicator(
                        color = Color.White,
                        size = 28.dp
                    )
                }
            } else {
                AnimatedVisibility(
                    visible = chromeVisible,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(150)),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .graphicsLayer { alpha = chromeAlpha() }
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.52f))
                            .clickable {
                                val p = exoPlayer ?: return@clickable
                                when {
                                    isEnded -> {
                                        p.seekTo(0L)
                                        p.playWhenReady = true
                                    }
                                    p.isPlaying -> p.pause()
                                    else -> p.play()
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                isEnded -> Icons.Default.Replay
                                isPlaying -> Icons.Default.Pause
                                else -> Icons.Default.PlayArrow
                            },
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }

            // ---- Layer 3: Bottom playback scrubber bar positioned cleanly ABOVE Share/Info/Download ----
            AnimatedVisibility(
                visible = chromeVisible,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(150)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 84.dp)
                    .graphicsLayer { alpha = chromeAlpha() }
            ) {
                val displayPosMs = if (isScrubbing) scrubPositionMs else playbackPositionMs
                val safeDurationMs = durationMs.coerceAtLeast(1L)
                val sliderFraction = (displayPosMs.toFloat() / safeDurationMs.toFloat()).coerceIn(0f, 1f)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color.Black.copy(alpha = 0.62f))
                        // Absorb taps on the bar background so they don't fall through to the
                        // video surface and accidentally toggle immersive mode.
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val playPauseLabel = stringResource(
                        when {
                            isEnded -> R.string.viewer_video_replay
                            isPlaying -> R.string.viewer_video_pause
                            else -> R.string.viewer_video_play
                        }
                    )
                    AppActionTooltip(label = playPauseLabel, preferAbove = true) {
                        IconButton(
                            onClick = {
                                val p = exoPlayer ?: return@IconButton
                                when {
                                    isEnded -> {
                                        p.seekTo(0L)
                                        p.playWhenReady = true
                                    }
                                    p.isPlaying -> p.pause()
                                    else -> p.play()
                                }
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = when {
                                    isEnded -> Icons.Default.Replay
                                    isPlaying -> Icons.Default.Pause
                                    else -> Icons.Default.PlayArrow
                                },
                                contentDescription = playPauseLabel,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Text(
                        text = formatVideoTime(displayPosMs),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )

                    Slider(
                        value = sliderFraction,
                        onValueChange = { frac ->
                            isScrubbing = true
                            scrubPositionMs = (frac * safeDurationMs).toLong()
                        },
                        onValueChangeFinished = {
                            exoPlayer?.seekTo(scrubPositionMs)
                            playbackPositionMs = scrubPositionMs
                            isScrubbing = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.32f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp)
                    )

                    Text(
                        text = formatVideoTime(durationMs),
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )

                    val muteLabel = stringResource(
                        if (isMuted) R.string.viewer_video_unmute else R.string.viewer_video_mute
                    )
                    AppActionTooltip(label = muteLabel, preferAbove = true) {
                        IconButton(
                            onClick = { isMuted = !isMuted },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = if (isMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                contentDescription = muteLabel,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    val fullscreenLabel = stringResource(R.string.viewer_video_fullscreen)
                    AppActionTooltip(label = fullscreenLabel, preferAbove = true) {
                        IconButton(
                            onClick = onToggleChrome,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Fullscreen,
                                contentDescription = fullscreenLabel,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatVideoTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return if (hours > 0L) {
        String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(java.util.Locale.US, "%d:%02d", minutes, seconds)
    }
}

/** Shared error surface for both page types, so failures look the same everywhere. */
@Composable
fun ViewerErrorPanel(
    message: String,
    title: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.Warning,
            contentDescription = null,
            tint = Color(0xFFFF5252),
            modifier = Modifier.size(48.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.LightGray,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(20.dp))
            OutlinedButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

private const val TAG = "PhotoViewerPages"
private const val MAX_IMAGE_RETRY = 2
private const val MAX_VIDEO_RETRY = 2

/** Travel (px) before a one-finger drag is classified as vertical rather than a tap. */
private const val TOUCH_SLOP = 24f

/**
 * How much more vertical than horizontal a drag must be before it counts as a vertical drag.
 *
 * A small bias rather than a strict `>` test: a finger almost never moves on exactly one axis, and
 * requiring pure vertical input would make the gesture feel unresponsive.
 */
private const val VERTICAL_DOMINANCE = 1.2f

/**
 * Size the image actually occupies inside [container] under `ContentScale.Fit`.
 *
 * This is what the pan clamp needs: the movement limit of a zoomed image depends on the *drawn*
 * size, not on the viewport. Aspect ratio comes from the entity's recorded dimensions; when those
 * are missing (Go reports 0 for some orphans) we assume the container shape, which degrades
 * gracefully to "no extra pan range" rather than producing a wrong one.
 */
internal fun fittedSize(
    container: androidx.compose.ui.geometry.Size,
    photo: PhotoAssetEntity
): androidx.compose.ui.geometry.Size {
    if (container.width <= 0f || container.height <= 0f) return container
    if (photo.width <= 0 || photo.height <= 0) return container

    val imageAspect = photo.width.toFloat() / photo.height.toFloat()
    val containerAspect = container.width / container.height
    return if (imageAspect >= containerAspect) {
        // Image is relatively wider: it fills the width.
        androidx.compose.ui.geometry.Size(container.width, container.width / imageAspect)
    } else {
        androidx.compose.ui.geometry.Size(container.height * imageAspect, container.height)
    }
}
