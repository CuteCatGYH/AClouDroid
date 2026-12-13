package app.acloudroid.qwq.feature.photos.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CancellationException
import kotlin.math.abs

/**
 * Pure snap/clamping math for the Photos quick-return sub-tab bar, isolated for JVM unit testing.
 */
internal object SubTabQuickReturnMath {

    private const val FLING_VELOCITY_THRESHOLD_PX = 150f
    private const val DRAG_INTENT_THRESHOLD_PX = 10f
    private const val GENTLE_REVEAL_MIN_VISIBLE_FRACTION = 0.18f
    private const val GENTLE_HIDE_MIN_HIDDEN_FRACTION = 0.18f

    fun clampOffset(offsetPx: Float, heightPx: Float): Float {
        if (heightPx <= 0f) return 0f
        return offsetPx.coerceIn(-heightPx, 0f)
    }

    fun hiddenFraction(offsetPx: Float, heightPx: Float): Float {
        if (heightPx <= 0f) return 0f
        return (-offsetPx / heightPx).coerceIn(0f, 1f)
    }

    /**
     * Decides whether a partially slid sub-tab bar should snap open (`0f`) or hidden (`-heightPx`)
     * when a gesture completes. Returns `null` when already settled near either endpoint.
     */
    fun computeSnapTarget(
        offsetPx: Float,
        heightPx: Float,
        velocityY: Float,
        accumulatedDeltaY: Float,
        lastDeltaY: Float
    ): Float? {
        if (heightPx <= 0f) return null
        val fraction = hiddenFraction(offsetPx, heightPx)
        if (fraction <= 0.01f || fraction >= 0.99f) return null

        return when {
            velocityY > FLING_VELOCITY_THRESHOLD_PX -> 0f
            velocityY < -FLING_VELOCITY_THRESHOLD_PX -> -heightPx
            // A gentle upward scroll (positive deltaY) reveals tabs without requiring 50% drag.
            accumulatedDeltaY > DRAG_INTENT_THRESHOLD_PX &&
                lastDeltaY > 0f &&
                (1f - fraction) >= GENTLE_REVEAL_MIN_VISIBLE_FRACTION -> 0f
            accumulatedDeltaY < -DRAG_INTENT_THRESHOLD_PX &&
                lastDeltaY < 0f &&
                fraction >= GENTLE_HIDE_MIN_HIDDEN_FRACTION -> -heightPx
            fraction >= 0.5f -> -heightPx
            else -> 0f
        }
    }
}

/**
 * Tracks scroll-out & quick-return vertical offset in pixels (`[-heightPx, 0f]`) for the Photos
 * sub-tab selector (`图库 / 相簿 / 人物 / 回忆`).
 *
 * Observes `onPostScroll` (`consumed.y`) rather than stealing pre-scroll deltas so that:
 * 1. Short / non-scrollable pages never drag the tab bar off-screen.
 * 2. Under One UI, the outer `OneUICollapsingHeaderState` collapses the large title first before
 *    the tab strip scrolls out 1:1 with the first visible content row.
 * 3. Any slight upward scroll mid-list (`consumed.y > 0`) immediately reveals the tabs from the top.
 */
@Stable
internal class SubTabQuickReturnState {
    private var _heightPx by mutableFloatStateOf(0f)
    var heightPx: Float
        get() = _heightPx
        set(value) {
            val sanitized = value.coerceAtLeast(0f)
            _heightPx = sanitized
            _offsetPx = SubTabQuickReturnMath.clampOffset(_offsetPx, sanitized)
        }

    private var _offsetPx by mutableFloatStateOf(0f)
    var offsetPx: Float
        get() = _offsetPx
        set(value) {
            _offsetPx = SubTabQuickReturnMath.clampOffset(value, _heightPx)
        }

    private var lastScrollDeltaY: Float = 0f
    private var accumulatedDirectionDeltaY: Float = 0f

    val hiddenFraction: Float
        get() = SubTabQuickReturnMath.hiddenFraction(_offsetPx, _heightPx)

    val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource
        ): Offset {
            val dy = consumed.y
            if (dy == 0f || _heightPx <= 0f) return Offset.Zero
            // Reset directional accumulator on reversal so quick direction flips stay responsive.
            accumulatedDirectionDeltaY = if (accumulatedDirectionDeltaY * dy >= 0f) {
                accumulatedDirectionDeltaY + dy
            } else {
                dy
            }
            lastScrollDeltaY = dy
            offsetPx = _offsetPx + dy
            return Offset.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            // In LazyColumn flings, consumed.y carries scroll direction velocity when stopping mid-list,
            // while available.y carries boundary velocity when hitting top/bottom overscroll.
            val effectiveVelocityY = if (abs(available.y) > 1f) available.y else consumed.y
            snapAfterGesture(velocityY = effectiveVelocityY)
            return Velocity.Zero
        }
    }

    suspend fun snapAfterGesture(velocityY: Float = 0f, forceShow: Boolean = false) {
        val h = _heightPx
        if (h <= 0f) {
            resetGestureTracking()
            return
        }
        val target = if (forceShow) {
            if (_offsetPx >= -0.5f) {
                resetGestureTracking()
                return
            }
            0f
        } else {
            SubTabQuickReturnMath.computeSnapTarget(
                offsetPx = _offsetPx,
                heightPx = h,
                velocityY = velocityY,
                accumulatedDeltaY = accumulatedDirectionDeltaY,
                lastDeltaY = lastScrollDeltaY
            )
        }
        resetGestureTracking()
        if (target != null && abs(_offsetPx - target) > 0.5f) {
            animateTo(target)
        }
    }

    suspend fun animateTo(targetOffsetPx: Float) {
        val clamped = SubTabQuickReturnMath.clampOffset(targetOffsetPx, _heightPx)
        if (abs(_offsetPx - clamped) <= 0.5f) {
            _offsetPx = clamped
            return
        }
        val anim = Animatable(_offsetPx)
        try {
            anim.animateTo(
                targetValue = clamped,
                animationSpec = spring(dampingRatio = 0.88f, stiffness = 460f)
            ) {
                _offsetPx = value
            }
        } catch (e: CancellationException) {
            throw e
        }
    }

    private fun resetGestureTracking() {
        lastScrollDeltaY = 0f
        accumulatedDirectionDeltaY = 0f
    }
}

@Composable
internal fun rememberSubTabQuickReturnState(): SubTabQuickReturnState =
    remember { SubTabQuickReturnState() }
