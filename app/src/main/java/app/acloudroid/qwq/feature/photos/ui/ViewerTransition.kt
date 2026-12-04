package app.acloudroid.qwq.feature.photos.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.max

/**
 * Remembers where each visible thumbnail sits in the layout tree, so the viewer can open from
 * that exact rectangle and close back into it — even in wide/split-screen layouts with a side
 * navigation rail where the viewer's origin is offset from the window origin.
 */
@Stable
class ThumbnailBoundsTracker {
    private val bounds = HashMap<String, LayoutCoordinates>()

    fun update(assetId: String, coords: LayoutCoordinates) {
        bounds[assetId] = coords
    }

    fun remove(assetId: String) {
        bounds.remove(assetId)
    }

    /**
     * Resolves [assetId]'s bounds relative to [rootCoords] (the viewer overlay's coordinate space),
     * falling back to window coordinates when [rootCoords] is unavailable.
     */
    fun boundsIn(assetId: String, rootCoords: LayoutCoordinates?): Rect? {
        val coords = bounds[assetId] ?: return null
        if (!coords.isAttached) return null
        val rect = if (rootCoords != null && rootCoords.isAttached) {
            try {
                rootCoords.localBoundingBoxOf(coords, clipBounds = false)
            } catch (_: IllegalArgumentException) {
                coords.boundsInWindow()
            }
        } else {
            coords.boundsInWindow()
        }
        return if (rect.isEmpty) null else rect
    }

    fun boundsOf(assetId: String): Rect? = boundsIn(assetId, rootCoords = null)
}

@Composable
fun rememberThumbnailBoundsTracker(): ThumbnailBoundsTracker =
    remember { ThumbnailBoundsTracker() }

/**
 * Draw-time clip shape that masks the pager to an arbitrary screen-space rounded rectangle
 * without triggering measure or layout passes.
 */
internal class AnimatedClipRectShape(
    private val rect: Rect,
    private val cornerRadiusPx: Float
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val maxRadius = (minOf(rect.width, rect.height) / 2f).coerceAtLeast(0f)
        val clampedRadius = cornerRadiusPx.coerceIn(0f, maxRadius)
        return Outline.Rounded(
            RoundRect(
                rect = rect,
                cornerRadius = CornerRadius(clampedRadius, clampedRadius)
            )
        )
    }
}

/**
 * Lifecycle phase of the viewer's open / drag-to-dismiss / predictive-back / close motion.
 */
enum class ViewerTransitionPhase {
    Idle,
    Opening,
    Settled,
    Dragging,
    PredictiveBack,
    Closing
}

/**
 * Snapshot captured at the exact frame a close animation begins (from Settled, Dragging, or
 * PredictiveBack), so the closing spring continues seamlessly from the finger's release position
 * with zero jump-back discontinuity.
 */
internal data class CloseSnapshot(
    val startRect: Rect,
    val startScale: Float,
    val startCornerPx: Float,
    val startScrimAlpha: Float,
    val targetAnchor: Rect?
)

/**
 * Complete per-frame draw-time transform for the viewer overlay.
 *
 * - Outer wrapper applies hardware clip using [clipEnabled], [clipRect], and [cornerRadiusPx].
 * - Inner pager applies strictly uniform scaling (`scaleX == scaleY == imageScale`) and
 *   [translationX]/[translationY] around [androidx.compose.ui.graphics.TransformOrigin.Center].
 */
data class ViewerTransformFrame(
    val clipRect: Rect,
    val imageScale: Float,
    val translationX: Float,
    val translationY: Float,
    val cornerRadiusPx: Float,
    val photoAlpha: Float,
    val scrimAlpha: Float,
    val chromeAlpha: Float,
    val clipEnabled: Boolean
)

/**
 * Computes the rectangle occupied by an image of aspect ([imageWidth] x [imageHeight]) inside
 * [viewport] under `ContentScale.Fit`.
 */
fun computeFittedRect(
    viewport: Size,
    imageWidth: Float,
    imageHeight: Float
): Rect {
    if (viewport.width <= 0f || viewport.height <= 0f) return Rect.Zero
    if (imageWidth <= 0f || imageHeight <= 0f) {
        return Rect(0f, 0f, viewport.width, viewport.height)
    }
    val imageAspect = imageWidth / imageHeight
    val viewportAspect = viewport.width / viewport.height
    val (w, h) = if (imageAspect >= viewportAspect) {
        viewport.width to (viewport.width / imageAspect)
    } else {
        (viewport.height * imageAspect) to viewport.height
    }
    val left = (viewport.width - w) / 2f
    val top = (viewport.height - h) / 2f
    return Rect(left, top, left + w, top + h)
}

/**
 * Uniform scale factor applied to a `ContentScale.Fit` image of size [fittedRect] so it covers
 * [anchor] identically to `ContentScale.Crop` (zero aspect-ratio distortion, pixel-aligned to the
 * grid thumbnail).
 */
fun computeCropStartScale(anchor: Rect, fittedRect: Rect): Float {
    if (fittedRect.width <= 0f || fittedRect.height <= 0f) return 1f
    if (anchor.width <= 0f || anchor.height <= 0f) return 1f
    return max(anchor.width / fittedRect.width, anchor.height / fittedRect.height)
}

/**
 * Pure interpolation between two visual states (e.g. thumbnail <-> full-screen or drag-release ->
 * thumbnail) guaranteeing:
 *  - strictly uniform scaling (`scaleX == scaleY`),
 *  - scaled image always covers the clip rectangle (no black corner gaps mid-flight),
 *  - continuous center alignment between the clip rectangle and the scaled image.
 */
fun computeSharedBoundsFrame(
    viewport: Size,
    fittedRect: Rect,
    startRect: Rect,
    startScale: Float,
    startCornerPx: Float,
    startScrimAlpha: Float,
    endRect: Rect,
    endScale: Float,
    endCornerPx: Float,
    endScrimAlpha: Float,
    t: Float,
    photoAlpha: Float = 1f,
    chromeAlpha: Float = 0f,
    clipEnabled: Boolean = true
): ViewerTransformFrame {
    val clampedT = t.coerceIn(0f, 1f)
    val clipRect = Rect(
        left = lerp(startRect.left, endRect.left, clampedT),
        top = lerp(startRect.top, endRect.top, clampedT),
        right = lerp(startRect.right, endRect.right, clampedT),
        bottom = lerp(startRect.bottom, endRect.bottom, clampedT)
    )
    val rawScale = lerp(startScale, endScale, clampedT)
    val minCoverScale = if (fittedRect.width > 0f && fittedRect.height > 0f) {
        max(clipRect.width / fittedRect.width, clipRect.height / fittedRect.height)
    } else {
        rawScale
    }
    val imageScale = max(rawScale, minCoverScale)
    val viewportCenter = Offset(viewport.width / 2f, viewport.height / 2f)
    val translation = clipRect.center - viewportCenter

    return ViewerTransformFrame(
        clipRect = clipRect,
        imageScale = imageScale,
        translationX = translation.x,
        translationY = translation.y,
        cornerRadiusPx = lerp(startCornerPx, endCornerPx, clampedT),
        photoAlpha = photoAlpha.coerceIn(0f, 1f),
        scrimAlpha = lerp(startScrimAlpha, endScrimAlpha, clampedT).coerceIn(0f, 1f),
        chromeAlpha = chromeAlpha.coerceIn(0f, 1f),
        clipEnabled = clipEnabled
    )
}

/**
 * Drives the Google Photos-style open, 2D drag-to-dismiss, predictive-back, and seamless
 * snap-back / return-to-grid transitions.
 */
@Stable
class ViewerTransitionState {
    /** 0 = collapsed into thumbnail, 1 = fully expanded full-screen. */
    val openProgress = Animatable(0f)

    /** 0 = start of close snapshot, 1 = landed in target thumbnail (or faded out). */
    val closeProgress = Animatable(0f)

    var phase by mutableStateOf(ViewerTransitionPhase.Idle)
        private set

    /** The asset currently owned by the viewer, hidden in the underlying grid to prevent ghosting. */
    var activePhotoId by mutableStateOf<String?>(null)

    /** Opening/closing thumbnail anchor in viewer-local coordinates. Null triggers fade fallback. */
    private var _anchor by mutableStateOf<Rect?>(null)
    val anchor: Rect? get() = _anchor

    /** Live 2D drag offset during [ViewerTransitionPhase.Dragging], in screen/viewer px. */
    var dragOffsetX by mutableFloatStateOf(0f)
        private set
    var dragOffsetY by mutableFloatStateOf(0f)
        private set
    var dragProgress by mutableFloatStateOf(0f)
        private set

    /** Live predictive-back collapse fraction (0 = open, 1 = dragged all the way back). */
    var predictiveBackFraction by mutableFloatStateOf(0f)
        private set

    internal var closeSnapshot by mutableStateOf<CloseSnapshot?>(null)
        private set

    // Guards against stale Animatable values from a previous open/close session before snapTo(0f) runs.
    private var openAnimStarted by mutableStateOf(false)
    private var closeAnimStarted by mutableStateOf(false)

    private var job: Job? = null

    /**
     * True once the photo has visually landed (or nearly settled, > 0.94) so top/bottom chrome
     * becomes interactive promptly without waiting for a spring's sub-pixel tail.
     */
    val isChromeReady: Boolean
        get() = when (phase) {
            ViewerTransitionPhase.Settled -> true
            ViewerTransitionPhase.Opening -> openAnimStarted && openProgress.value >= 0.94f
            else -> false
        }

    val isInteractingOrClosing: Boolean
        get() = phase == ViewerTransitionPhase.Dragging ||
            phase == ViewerTransitionPhase.PredictiveBack ||
            phase == ViewerTransitionPhase.Closing

    fun setAnchor(rect: Rect?) {
        _anchor = rect
    }

    /**
     * Synchronously prepares the initial collapsed frame BEFORE [PhotoViewerScreen] enters
     * composition, eliminating any 1-frame full-screen flash on open.
     */
    fun prepareOpen(photoId: String, anchorRect: Rect?) {
        job?.cancel()
        job = null
        activePhotoId = photoId
        _anchor = anchorRect
        closeSnapshot = null
        dragOffsetX = 0f
        dragOffsetY = 0f
        dragProgress = 0f
        predictiveBackFraction = 0f
        openAnimStarted = false
        closeAnimStarted = false
        phase = ViewerTransitionPhase.Opening
    }

    suspend fun animateOpen(onFinished: () -> Unit = {}) {
        job?.cancel()
        closeSnapshot = null
        dragOffsetX = 0f
        dragOffsetY = 0f
        dragProgress = 0f
        predictiveBackFraction = 0f
        openAnimStarted = false
        closeAnimStarted = false
        phase = ViewerTransitionPhase.Opening
        coroutineScope {
            val j = launch {
                openProgress.snapTo(0f)
                openAnimStarted = true
                openProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = OPEN_SPRING
                )
                phase = ViewerTransitionPhase.Settled
                onFinished()
            }
            job = j
            j.join()
        }
    }

    /**
     * Updates live 2D drag state from the page gesture detector (in stable window coordinates).
     */
    fun updateDrag(totalOffset: Offset, dismissRangePx: Float) {
        if (phase == ViewerTransitionPhase.Closing) return
        job?.cancel()
        job = null
        phase = ViewerTransitionPhase.Dragging
        dragOffsetX = totalOffset.x
        // Downward drags track 1:1; pulling back above the origin gets gentle rubber-band damping.
        dragOffsetY = if (totalOffset.y >= 0f) totalOffset.y else totalOffset.y * 0.25f
        dragProgress = dismissProgress(dragOffsetY, dismissRangePx)
    }

    /**
     * Springs the photo smoothly back to center when a downward drag is released below threshold.
     */
    suspend fun animateCancelDrag() {
        if (phase != ViewerTransitionPhase.Dragging) return
        job?.cancel()
        val startX = dragOffsetX
        val startY = dragOffsetY
        val startP = dragProgress
        coroutineScope {
            val j = launch {
                val anim = Animatable(1f)
                anim.animateTo(0f, animationSpec = CANCEL_SPRING) {
                    val v = value
                    dragOffsetX = startX * v
                    dragOffsetY = startY * v
                    dragProgress = startP * v
                }
                dragOffsetX = 0f
                dragOffsetY = 0f
                dragProgress = 0f
                phase = ViewerTransitionPhase.Settled
            }
            job = j
            j.join()
        }
    }

    /**
     * Updates live predictive-back progress (0 = open, 1 = fully dragged back).
     */
    fun updatePredictiveBack(backProgress: Float) {
        if (phase == ViewerTransitionPhase.Closing) return
        job?.cancel()
        job = null
        phase = ViewerTransitionPhase.PredictiveBack
        predictiveBackFraction = backProgress.coerceIn(0f, 1f)
    }

    suspend fun animateCancelPredictiveBack() {
        if (phase != ViewerTransitionPhase.PredictiveBack) return
        job?.cancel()
        val startFraction = predictiveBackFraction
        coroutineScope {
            val j = launch {
                val anim = Animatable(startFraction)
                anim.animateTo(0f, animationSpec = CANCEL_SPRING) {
                    predictiveBackFraction = value
                }
                predictiveBackFraction = 0f
                phase = ViewerTransitionPhase.Settled
            }
            job = j
            j.join()
        }
    }

    /**
     * Captures the exact visual frame at the moment of dismissal (whether from Settled, Dragging,
     * or PredictiveBack) and springs directly into [targetAnchor] (or fades out gently if offscreen).
     */
    suspend fun animateCloseFromCurrent(
        targetAnchor: Rect?,
        viewport: Size,
        fittedRect: Rect,
        thumbCornerPx: Float,
        dragMaxCornerPx: Float,
        onDone: () -> Unit
    ) {
        if (phase == ViewerTransitionPhase.Closing) return
        job?.cancel()
        _anchor = targetAnchor

        val currentFrame = computeFrame(
            viewport = viewport,
            fittedRect = fittedRect,
            thumbCornerPx = thumbCornerPx,
            dragMaxCornerPx = dragMaxCornerPx
        )
        closeSnapshot = CloseSnapshot(
            startRect = currentFrame.clipRect,
            startScale = currentFrame.imageScale,
            startCornerPx = currentFrame.cornerRadiusPx,
            startScrimAlpha = currentFrame.scrimAlpha,
            targetAnchor = targetAnchor
        )
        closeAnimStarted = false
        phase = ViewerTransitionPhase.Closing
        dragOffsetX = 0f
        dragOffsetY = 0f
        dragProgress = 0f
        predictiveBackFraction = 0f

        coroutineScope {
            val j = launch {
                closeProgress.snapTo(0f)
                closeAnimStarted = true
                closeProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = CLOSE_SPRING
                )
                reset()
                onDone()
            }
            job = j
            j.join()
        }
    }

    fun reset() {
        job?.cancel()
        job = null
        phase = ViewerTransitionPhase.Idle
        activePhotoId = null
        _anchor = null
        closeSnapshot = null
        dragOffsetX = 0f
        dragOffsetY = 0f
        dragProgress = 0f
        predictiveBackFraction = 0f
        openAnimStarted = false
        closeAnimStarted = false
    }

    /**
     * Resolves the current frame's draw-time transform. Pure with respect to current state fields;
     * intended to be read inside draw/graphicsLayer scopes so animations never trigger recomposition.
     */
    fun computeFrame(
        viewport: Size,
        fittedRect: Rect,
        thumbCornerPx: Float,
        dragMaxCornerPx: Float
    ): ViewerTransformFrame {
        if (viewport.width <= 0f || viewport.height <= 0f) {
            return ViewerTransformFrame(
                clipRect = Rect.Zero,
                imageScale = 1f,
                translationX = 0f,
                translationY = 0f,
                cornerRadiusPx = 0f,
                photoAlpha = 1f,
                scrimAlpha = 1f,
                chromeAlpha = 1f,
                clipEnabled = false
            )
        }
        val effectiveFitted = if (fittedRect.isEmpty) {
            Rect(0f, 0f, viewport.width, viewport.height)
        } else {
            fittedRect
        }

        return when (phase) {
            ViewerTransitionPhase.Idle,
            ViewerTransitionPhase.Settled -> ViewerTransformFrame(
                clipRect = effectiveFitted,
                imageScale = 1f,
                translationX = 0f,
                translationY = 0f,
                cornerRadiusPx = 0f,
                photoAlpha = 1f,
                scrimAlpha = 1f,
                chromeAlpha = 1f,
                clipEnabled = false
            )

            ViewerTransitionPhase.Opening -> {
                val p = if (openAnimStarted) openProgress.value.coerceIn(0f, 1f) else 0f
                val from = anchor
                if (from == null) {
                    val s = lerp(0.92f, 1f, p)
                    ViewerTransformFrame(
                        clipRect = effectiveFitted,
                        imageScale = s,
                        translationX = 0f,
                        translationY = 0f,
                        cornerRadiusPx = 0f,
                        photoAlpha = p,
                        scrimAlpha = p,
                        chromeAlpha = ((p - 0.7f) / 0.3f).coerceIn(0f, 1f),
                        clipEnabled = false
                    )
                } else {
                    val cropStartScale = computeCropStartScale(from, effectiveFitted)
                    computeSharedBoundsFrame(
                        viewport = viewport,
                        fittedRect = effectiveFitted,
                        startRect = from,
                        startScale = cropStartScale,
                        startCornerPx = thumbCornerPx,
                        startScrimAlpha = 0f,
                        endRect = effectiveFitted,
                        endScale = 1f,
                        endCornerPx = 0f,
                        endScrimAlpha = 1f,
                        t = p,
                        photoAlpha = 1f,
                        chromeAlpha = ((p - 0.75f) / 0.25f).coerceIn(0f, 1f),
                        clipEnabled = p < 0.998f
                    )
                }
            }

            ViewerTransitionPhase.Dragging -> {
                val d = dragProgress.coerceIn(0f, 1f)
                val scale = dismissScale(d)
                val scaledW = effectiveFitted.width * scale
                val scaledH = effectiveFitted.height * scale
                val centerX = viewport.width / 2f + dragOffsetX
                val centerY = viewport.height / 2f + dragOffsetY
                val currentRect = Rect(
                    left = centerX - scaledW / 2f,
                    top = centerY - scaledH / 2f,
                    right = centerX + scaledW / 2f,
                    bottom = centerY + scaledH / 2f
                )
                ViewerTransformFrame(
                    clipRect = currentRect,
                    imageScale = scale,
                    translationX = dragOffsetX,
                    translationY = dragOffsetY,
                    cornerRadiusPx = dragMaxCornerPx * d,
                    photoAlpha = 1f,
                    scrimAlpha = dismissBackgroundAlpha(d),
                    chromeAlpha = (1f - d * 5f).coerceIn(0f, 1f),
                    clipEnabled = d > 0.005f
                )
            }

            ViewerTransitionPhase.PredictiveBack -> {
                val f = predictiveBackFraction.coerceIn(0f, 1f)
                // Predictive back shrinks gently toward 0.78x (or toward anchor up to 45% travel)
                // so the gesture feels responsive without colliding with the grid before commit.
                val target = anchor
                if (target != null) {
                    val cropScale = computeCropStartScale(target, effectiveFitted)
                    computeSharedBoundsFrame(
                        viewport = viewport,
                        fittedRect = effectiveFitted,
                        startRect = effectiveFitted,
                        startScale = 1f,
                        startCornerPx = 0f,
                        startScrimAlpha = 1f,
                        endRect = target,
                        endScale = cropScale,
                        endCornerPx = thumbCornerPx,
                        endScrimAlpha = 0f,
                        t = f * 0.45f,
                        photoAlpha = 1f,
                        chromeAlpha = (1f - f * 4f).coerceIn(0f, 1f),
                        clipEnabled = f > 0.005f
                    )
                } else {
                    val s = lerp(1f, 0.84f, f)
                    val scaledW = effectiveFitted.width * s
                    val scaledH = effectiveFitted.height * s
                    val cx = viewport.width / 2f
                    val cy = viewport.height / 2f
                    ViewerTransformFrame(
                        clipRect = Rect(cx - scaledW / 2f, cy - scaledH / 2f, cx + scaledW / 2f, cy + scaledH / 2f),
                        imageScale = s,
                        translationX = 0f,
                        translationY = 0f,
                        cornerRadiusPx = dragMaxCornerPx * f,
                        photoAlpha = 1f,
                        scrimAlpha = (1f - f * 0.5f).coerceIn(0f, 1f),
                        chromeAlpha = (1f - f * 4f).coerceIn(0f, 1f),
                        clipEnabled = f > 0.005f
                    )
                }
            }

            ViewerTransitionPhase.Closing -> {
                val snap = closeSnapshot
                val t = if (closeAnimStarted) closeProgress.value.coerceIn(0f, 1f) else 0f
                if (snap == null) {
                    ViewerTransformFrame(
                        clipRect = effectiveFitted,
                        imageScale = 1f,
                        translationX = 0f,
                        translationY = 0f,
                        cornerRadiusPx = 0f,
                        photoAlpha = 1f - t,
                        scrimAlpha = 1f - t,
                        chromeAlpha = 0f,
                        clipEnabled = false
                    )
                } else if (snap.targetAnchor != null) {
                    val target = snap.targetAnchor
                    val cropEndScale = computeCropStartScale(target, effectiveFitted)
                    computeSharedBoundsFrame(
                        viewport = viewport,
                        fittedRect = effectiveFitted,
                        startRect = snap.startRect,
                        startScale = snap.startScale,
                        startCornerPx = snap.startCornerPx,
                        startScrimAlpha = snap.startScrimAlpha,
                        endRect = target,
                        endScale = cropEndScale,
                        endCornerPx = thumbCornerPx,
                        endScrimAlpha = 0f,
                        t = t,
                        photoAlpha = 1f,
                        chromeAlpha = 0f,
                        clipEnabled = true
                    )
                } else {
                    // Target thumbnail is off-screen: gently drift down, shrink slightly, and fade out.
                    val driftY = viewport.height * 0.08f
                    val endScale = snap.startScale * 0.80f
                    val endW = effectiveFitted.width * endScale
                    val endH = effectiveFitted.height * endScale
                    val endCenter = Offset(snap.startRect.center.x, snap.startRect.center.y + driftY)
                    val endRect = Rect(
                        left = endCenter.x - endW / 2f,
                        top = endCenter.y - endH / 2f,
                        right = endCenter.x + endW / 2f,
                        bottom = endCenter.y + endH / 2f
                    )
                    computeSharedBoundsFrame(
                        viewport = viewport,
                        fittedRect = effectiveFitted,
                        startRect = snap.startRect,
                        startScale = snap.startScale,
                        startCornerPx = snap.startCornerPx,
                        startScrimAlpha = snap.startScrimAlpha,
                        endRect = endRect,
                        endScale = endScale,
                        endCornerPx = max(snap.startCornerPx, dragMaxCornerPx),
                        endScrimAlpha = 0f,
                        t = t,
                        photoAlpha = (1f - t).coerceIn(0f, 1f),
                        chromeAlpha = 0f,
                        clipEnabled = true
                    )
                }
            }
        }
    }

    companion object {
        // Critically-damped high-response springs matching Google Photos' tactile feel:
        // crisp arrival without distracting overshoot.
        private val OPEN_SPRING = spring<Float>(
            dampingRatio = 0.92f,
            stiffness = 460f
        )
        private val CLOSE_SPRING = spring<Float>(
            dampingRatio = 0.92f,
            stiffness = 500f
        )
        private val CANCEL_SPRING = spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 440f
        )
    }
}

@Composable
fun rememberViewerTransitionState(): ViewerTransitionState =
    remember { ViewerTransitionState() }
