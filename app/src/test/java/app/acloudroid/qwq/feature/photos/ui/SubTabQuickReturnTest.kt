package app.acloudroid.qwq.feature.photos.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubTabQuickReturnTest {

    @Test
    fun downwardScrollHidesTabsOneToOneUpToMeasuredHeight() {
        val state = SubTabQuickReturnState().apply { heightPx = 150f }

        state.nestedScrollConnection.onPostScroll(
            consumed = Offset(0f, -60f),
            available = Offset.Zero,
            source = NestedScrollSource.UserInput
        )
        assertEquals(-60f, state.offsetPx, 0.01f)
        assertEquals(0.4f, state.hiddenFraction, 0.01f)

        state.nestedScrollConnection.onPostScroll(
            consumed = Offset(0f, -200f),
            available = Offset.Zero,
            source = NestedScrollSource.UserInput
        )
        assertEquals(-150f, state.offsetPx, 0.01f)
        assertEquals(1f, state.hiddenFraction, 0.01f)
    }

    @Test
    fun slightUpwardScrollQuickReturnsFromHiddenState() {
        val state = SubTabQuickReturnState().apply {
            heightPx = 150f
            offsetPx = -150f
        }

        state.nestedScrollConnection.onPostScroll(
            consumed = Offset(0f, 36f),
            available = Offset.Zero,
            source = NestedScrollSource.UserInput
        )
        assertEquals(-114f, state.offsetPx, 0.01f)

        val snap = SubTabQuickReturnMath.computeSnapTarget(
            offsetPx = state.offsetPx,
            heightPx = state.heightPx,
            velocityY = 0f,
            accumulatedDeltaY = 36f,
            lastDeltaY = 36f
        )
        assertEquals(0f, snap)
    }

    @Test
    fun velocityOverridesPartialPosition() {
        assertEquals(
            0f,
            SubTabQuickReturnMath.computeSnapTarget(
                offsetPx = -120f,
                heightPx = 150f,
                velocityY = 260f,
                accumulatedDeltaY = 10f,
                lastDeltaY = 10f
            )
        )
        assertEquals(
            -150f,
            SubTabQuickReturnMath.computeSnapTarget(
                offsetPx = -20f,
                heightPx = 150f,
                velocityY = -260f,
                accumulatedDeltaY = -10f,
                lastDeltaY = -10f
            )
        )
    }

    @Test
    fun shortNonScrollableListLeavesTabsPinnedOpen() {
        val state = SubTabQuickReturnState().apply { heightPx = 150f }

        state.nestedScrollConnection.onPostScroll(
            consumed = Offset.Zero,
            available = Offset(0f, -120f),
            source = NestedScrollSource.UserInput
        )
        assertEquals(0f, state.offsetPx, 0.01f)
        assertNull(
            SubTabQuickReturnMath.computeSnapTarget(
                offsetPx = state.offsetPx,
                heightPx = state.heightPx,
                velocityY = 0f,
                accumulatedDeltaY = 0f,
                lastDeltaY = 0f
            )
        )
    }
}
