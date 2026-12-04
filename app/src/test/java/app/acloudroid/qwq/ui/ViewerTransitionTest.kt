package app.acloudroid.qwq.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import app.acloudroid.qwq.feature.photos.ui.ViewerTransitionPhase
import app.acloudroid.qwq.feature.photos.ui.ViewerTransitionState
import app.acloudroid.qwq.feature.photos.ui.computeCropStartScale
import app.acloudroid.qwq.feature.photos.ui.computeFittedRect
import app.acloudroid.qwq.feature.photos.ui.computeSharedBoundsFrame
import app.acloudroid.qwq.feature.photos.ui.dismissBackgroundAlpha
import app.acloudroid.qwq.feature.photos.ui.dismissScale
import app.acloudroid.qwq.feature.photos.ui.shouldDismiss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Pure geometry and state-machine tests for the Google Photos-style viewer transition.
 *
 * Verifies uniform scaling (zero aspect-ratio distortion across Crop <-> Fit), draw-time clip
 * alignment, 2D drag-to-dismiss transforms, seamless release-to-close handoff, predictive back,
 * and off-screen anchor fallback.
 */
class ViewerTransitionTest {

    private val viewport = Size(1080f, 2400f)
    private val squareCell = Rect(left = 100f, top = 500f, right = 400f, bottom = 800f)
    private val thumbCornerPx = 24f
    private val dragMaxCornerPx = 48f

    @Test
    fun `computeFittedRect matches ContentScale Fit for landscape, portrait, tall, and missing sizes`() {
        val landscape = computeFittedRect(viewport, 4000f, 3000f)
        assertEquals(0f, landscape.left, 0.01f)
        assertEquals(1080f, landscape.width, 0.01f)
        assertEquals(810f, landscape.height, 0.01f)
        assertEquals((2400f - 810f) / 2f, landscape.top, 0.01f)

        val portrait = computeFittedRect(viewport, 3000f, 4000f)
        assertEquals(1080f, portrait.width, 0.01f)
        assertEquals(1440f, portrait.height, 0.01f)
        assertEquals((2400f - 1440f) / 2f, portrait.top, 0.01f)

        val ultraTall = computeFittedRect(viewport, 900f, 2100f)
        assertEquals(2400f, ultraTall.height, 0.01f)
        assertEquals(2400f * (900f / 2100f), ultraTall.width, 0.01f)
        assertEquals(0f, ultraTall.top, 0.01f)

        val unknown = computeFittedRect(viewport, 0f, 0f)
        assertEquals(Rect(0f, 0f, viewport.width, viewport.height), unknown)
    }

    @Test
    fun `computeCropStartScale covers square anchor uniformly across all aspect ratios`() {
        val aspectSamples = listOf(
            4000f to 3000f, // 4:3 landscape
            3000f to 4000f, // 3:4 portrait
            900f to 2100f,  // 9:21 tall screenshot
            1000f to 1000f  // 1:1 square
        )

        for ((w, h) in aspectSamples) {
            val fitted = computeFittedRect(viewport, w, h)
            val scale = computeCropStartScale(squareCell, fitted)
            val scaledW = fitted.width * scale
            val scaledH = fitted.height * scale

            assertTrue("scaledW ($scaledW) must cover anchor width", scaledW >= squareCell.width - 0.01f)
            assertTrue("scaledH ($scaledH) must cover anchor height", scaledH >= squareCell.height - 0.01f)
            val exactEdgeMatch = abs(scaledW - squareCell.width) < 0.05f ||
                abs(scaledH - squareCell.height) < 0.05f
            assertTrue("ContentScale.Crop requires tight cover on short axis ($w x $h)", exactEdgeMatch)
        }
    }

    @Test
    fun `prepareOpen starts synchronously at the anchor with zero full-screen flash`() {
        val state = ViewerTransitionState()
        val fitted = computeFittedRect(viewport, 4000f, 3000f)

        state.prepareOpen("photo-42", squareCell)

        assertEquals(ViewerTransitionPhase.Opening, state.phase)
        assertEquals("photo-42", state.activePhotoId)
        assertFalse("chrome must stay hidden on open frame 0", state.isChromeReady)

        val frame = state.computeFrame(viewport, fitted, thumbCornerPx, dragMaxCornerPx)
        assertEquals(squareCell.left, frame.clipRect.left, 0.01f)
        assertEquals(squareCell.top, frame.clipRect.top, 0.01f)
        assertEquals(squareCell.right, frame.clipRect.right, 0.01f)
        assertEquals(squareCell.bottom, frame.clipRect.bottom, 0.01f)
        assertEquals(computeCropStartScale(squareCell, fitted), frame.imageScale, 0.001f)
        assertEquals(thumbCornerPx, frame.cornerRadiusPx, 0.01f)
        assertEquals(0f, frame.scrimAlpha, 0.01f)
        assertEquals(1f, frame.photoAlpha, 0.01f)
        assertTrue(frame.clipEnabled)
    }

    @Test
    fun `prepareOpen without an anchor falls back to centered fade without jumping`() {
        val state = ViewerTransitionState()
        val fitted = computeFittedRect(viewport, 4000f, 3000f)

        state.prepareOpen("offscreen-photo", anchorRect = null)

        val frame = state.computeFrame(viewport, fitted, thumbCornerPx, dragMaxCornerPx)
        assertEquals(fitted, frame.clipRect)
        assertEquals(0f, frame.translationX, 0.01f)
        assertEquals(0f, frame.translationY, 0.01f)
        assertEquals(0f, frame.photoAlpha, 0.01f)
        assertEquals(0f, frame.scrimAlpha, 0.01f)
        assertFalse(frame.clipEnabled)
    }

    @Test
    fun `computeSharedBoundsFrame interpolates cleanly from thumbnail to fitted full-screen`() {
        val fitted = computeFittedRect(viewport, 4000f, 3000f)
        val cropScale = computeCropStartScale(squareCell, fitted)
        val viewportCenter = Offset(viewport.width / 2f, viewport.height / 2f)

        val start = computeSharedBoundsFrame(
            viewport = viewport,
            fittedRect = fitted,
            startRect = squareCell,
            startScale = cropScale,
            startCornerPx = thumbCornerPx,
            startScrimAlpha = 0f,
            endRect = fitted,
            endScale = 1f,
            endCornerPx = 0f,
            endScrimAlpha = 1f,
            t = 0f
        )
        assertEquals(squareCell, start.clipRect)
        assertEquals(cropScale, start.imageScale, 0.001f)
        assertEquals(0f, start.scrimAlpha, 0.01f)
        assertEquals(thumbCornerPx, start.cornerRadiusPx, 0.01f)

        val mid = computeSharedBoundsFrame(
            viewport = viewport,
            fittedRect = fitted,
            startRect = squareCell,
            startScale = cropScale,
            startCornerPx = thumbCornerPx,
            startScrimAlpha = 0f,
            endRect = fitted,
            endScale = 1f,
            endCornerPx = 0f,
            endScrimAlpha = 1f,
            t = 0.5f
        )
        assertTrue("clipRect must not invert", mid.clipRect.left < mid.clipRect.right)
        assertTrue("clipRect must not invert", mid.clipRect.top < mid.clipRect.bottom)
        assertTrue("scaled image must cover clip width", fitted.width * mid.imageScale >= mid.clipRect.width - 0.05f)
        assertTrue("scaled image must cover clip height", fitted.height * mid.imageScale >= mid.clipRect.height - 0.05f)
        assertEquals(viewportCenter.x + mid.translationX, mid.clipRect.center.x, 0.05f)
        assertEquals(viewportCenter.y + mid.translationY, mid.clipRect.center.y, 0.05f)
        assertEquals(0.5f, mid.scrimAlpha, 0.01f)

        val end = computeSharedBoundsFrame(
            viewport = viewport,
            fittedRect = fitted,
            startRect = squareCell,
            startScale = cropScale,
            startCornerPx = thumbCornerPx,
            startScrimAlpha = 0f,
            endRect = fitted,
            endScale = 1f,
            endCornerPx = 0f,
            endScrimAlpha = 1f,
            t = 1f,
            clipEnabled = false
        )
        assertEquals(fitted.left, end.clipRect.left, 0.01f)
        assertEquals(fitted.top, end.clipRect.top, 0.01f)
        assertEquals(fitted.right, end.clipRect.right, 0.01f)
        assertEquals(fitted.bottom, end.clipRect.bottom, 0.01f)
        assertEquals(1f, end.imageScale, 0.001f)
        assertEquals(0f, end.translationX, 0.01f)
        assertEquals(0f, end.translationY, 0.01f)
        assertEquals(1f, end.scrimAlpha, 0.01f)
        assertEquals(0f, end.cornerRadiusPx, 0.01f)
        assertFalse(end.clipEnabled)
    }

    @Test
    fun `drag-to-dismiss tracks 2D finger offset, scales uniformly around center, and fades scrim`() {
        val state = ViewerTransitionState()
        val fitted = computeFittedRect(viewport, 3000f, 4000f)
        val dismissRange = 840f

        state.updateDrag(Offset(x = 90f, y = 420f), dismissRangePx = dismissRange)

        assertEquals(ViewerTransitionPhase.Dragging, state.phase)
        assertEquals(0.5f, state.dragProgress, 0.01f)
        assertFalse(state.isChromeReady)

        val frame = state.computeFrame(viewport, fitted, thumbCornerPx, dragMaxCornerPx)
        assertEquals(90f, frame.translationX, 0.01f)
        assertEquals(420f, frame.translationY, 0.01f)
        assertEquals(dismissScale(0.5f), frame.imageScale, 0.001f)
        assertEquals(dismissBackgroundAlpha(0.5f), frame.scrimAlpha, 0.001f)
        assertEquals(0f, frame.chromeAlpha, 0.01f)
        assertEquals(1f, frame.photoAlpha, 0.01f)
        assertEquals(fitted.width * frame.imageScale, frame.clipRect.width, 0.05f)
        assertEquals(fitted.height * frame.imageScale, frame.clipRect.height, 0.05f)
        assertEquals(viewport.width / 2f + 90f, frame.clipRect.center.x, 0.05f)
        assertEquals(viewport.height / 2f + 420f, frame.clipRect.center.y, 0.05f)
    }

    @Test
    fun `close transition hands off seamlessly from drag release frame to target thumbnail`() {
        val state = ViewerTransitionState()
        val fitted = computeFittedRect(viewport, 4000f, 3000f)
        val targetAnchor = Rect(left = 720f, top = 1600f, right = 1020f, bottom = 1900f)

        state.updateDrag(Offset(x = 80f, y = 420f), dismissRangePx = 840f)
        val releaseFrame = state.computeFrame(viewport, fitted, thumbCornerPx, dragMaxCornerPx)
        val cropEndScale = computeCropStartScale(targetAnchor, fitted)

        val closeStart = computeSharedBoundsFrame(
            viewport = viewport,
            fittedRect = fitted,
            startRect = releaseFrame.clipRect,
            startScale = releaseFrame.imageScale,
            startCornerPx = releaseFrame.cornerRadiusPx,
            startScrimAlpha = releaseFrame.scrimAlpha,
            endRect = targetAnchor,
            endScale = cropEndScale,
            endCornerPx = thumbCornerPx,
            endScrimAlpha = 0f,
            t = 0f
        )
        assertEquals(releaseFrame.clipRect.left, closeStart.clipRect.left, 0.5f)
        assertEquals(releaseFrame.clipRect.top, closeStart.clipRect.top, 0.5f)
        assertEquals(releaseFrame.clipRect.right, closeStart.clipRect.right, 0.5f)
        assertEquals(releaseFrame.clipRect.bottom, closeStart.clipRect.bottom, 0.5f)
        assertEquals(releaseFrame.imageScale, closeStart.imageScale, 0.005f)
        assertEquals(releaseFrame.translationX, closeStart.translationX, 0.5f)
        assertEquals(releaseFrame.translationY, closeStart.translationY, 0.5f)
        assertEquals(releaseFrame.scrimAlpha, closeStart.scrimAlpha, 0.01f)

        val closeEnd = computeSharedBoundsFrame(
            viewport = viewport,
            fittedRect = fitted,
            startRect = releaseFrame.clipRect,
            startScale = releaseFrame.imageScale,
            startCornerPx = releaseFrame.cornerRadiusPx,
            startScrimAlpha = releaseFrame.scrimAlpha,
            endRect = targetAnchor,
            endScale = cropEndScale,
            endCornerPx = thumbCornerPx,
            endScrimAlpha = 0f,
            t = 1f
        )
        assertEquals(targetAnchor.left, closeEnd.clipRect.left, 0.01f)
        assertEquals(targetAnchor.top, closeEnd.clipRect.top, 0.01f)
        assertEquals(targetAnchor.right, closeEnd.clipRect.right, 0.01f)
        assertEquals(targetAnchor.bottom, closeEnd.clipRect.bottom, 0.01f)
        assertEquals(cropEndScale, closeEnd.imageScale, 0.001f)
        assertEquals(thumbCornerPx, closeEnd.cornerRadiusPx, 0.01f)
        assertEquals(0f, closeEnd.scrimAlpha, 0.01f)
        assertEquals(1f, closeEnd.photoAlpha, 0.01f)
    }

    @Test
    fun `predictive back moves smoothly toward corner anchor without inverting and resets cleanly`() {
        val state = ViewerTransitionState()
        val fitted = computeFittedRect(viewport, 4000f, 3000f)
        val bottomRightCell = Rect(900f, 2000f, 1050f, 2150f)
        state.setAnchor(bottomRightCell)

        state.updatePredictiveBack(0.5f)
        assertEquals(ViewerTransitionPhase.PredictiveBack, state.phase)

        val frame = state.computeFrame(viewport, fitted, thumbCornerPx, dragMaxCornerPx)
        assertTrue("left must precede right", frame.clipRect.left < frame.clipRect.right)
        assertTrue("top must precede bottom", frame.clipRect.top < frame.clipRect.bottom)
        assertTrue("scrim fades during back gesture", frame.scrimAlpha < 1f && frame.scrimAlpha > 0f)
        assertEquals(0f, frame.chromeAlpha, 0.01f)

        state.reset()
        assertEquals(ViewerTransitionPhase.Idle, state.phase)
        assertNull(state.activePhotoId)
        assertNull(state.anchor)
        assertEquals(0f, state.predictiveBackFraction, 0.001f)
    }

    @Test
    fun `shouldDismiss honors both distance threshold and downward fling velocity`() {
        val threshold = 360f
        assertTrue(shouldDismiss(dragY = 400f, velocityY = 0f, thresholdPx = threshold))
        assertTrue(shouldDismiss(dragY = 120f, velocityY = 1500f, thresholdPx = threshold))
        assertFalse(shouldDismiss(dragY = 120f, velocityY = 300f, thresholdPx = threshold))
        assertFalse(shouldDismiss(dragY = -200f, velocityY = 2000f, thresholdPx = threshold))
    }
}
