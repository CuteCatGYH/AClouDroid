package app.acloudroid.qwq.ui.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import app.acloudroid.qwq.ui.design.OneUICollapsingHeaderState
import app.acloudroid.qwq.ui.design.computeOneUILargeTopBarDefaultHeightDp
import app.acloudroid.qwq.ui.design.usesCollapsingLargeTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiStyleTest {

    @Test
    fun `fromStorageKey parses all three selectable styles case insensitively`() {
        assertEquals(UiStyle.MATERIAL, UiStyle.fromStorageKey("material"))
        assertEquals(UiStyle.MATERIAL, UiStyle.fromStorageKey("MATERIAL"))
        assertEquals(UiStyle.MIUIX, UiStyle.fromStorageKey("miuix"))
        assertEquals(UiStyle.MIUIX, UiStyle.fromStorageKey("MIUIX"))
        assertEquals(UiStyle.ONE_UI, UiStyle.fromStorageKey("one_ui"))
        assertEquals(UiStyle.ONE_UI, UiStyle.fromStorageKey("ONE_UI"))
        assertEquals(UiStyle.MATERIAL1, UiStyle.fromStorageKey("material1"))
        assertEquals(UiStyle.MATERIAL1, UiStyle.fromStorageKey("MATERIAL1"))
    }

    @Test
    fun `fromStorageKey falls back to material for unknown or blank keys`() {
        assertEquals(UiStyle.MATERIAL, UiStyle.fromStorageKey(null))
        assertEquals(UiStyle.MATERIAL, UiStyle.fromStorageKey(""))
        assertEquals(UiStyle.MATERIAL, UiStyle.fromStorageKey("unknown_theme"))
    }

    @Test
    fun `selectableEntries exposes Material Miuix One UI and Material 1`() {
        val selectable = UiStyle.selectableEntries
        assertEquals(4, selectable.size)
        assertTrue(UiStyle.MATERIAL in selectable)
        assertTrue(UiStyle.MIUIX in selectable)
        assertTrue(UiStyle.ONE_UI in selectable)
        assertTrue(UiStyle.ONE_UI.isSelectable)
        assertTrue(UiStyle.MATERIAL1 in selectable)
        assertTrue(UiStyle.MATERIAL1.isSelectable)
    }

    @Test
    fun `One UI and Material 3 enable collapsing large title bars`() {
        assertTrue(usesCollapsingLargeTitle(UiStyle.ONE_UI))
        assertTrue(usesCollapsingLargeTitle(UiStyle.MATERIAL))
        assertFalse(usesCollapsingLargeTitle(UiStyle.MIUIX))
        assertFalse(usesCollapsingLargeTitle(UiStyle.MATERIAL1))
    }

    @Test
    fun `One UI expanded top bar height tightens on phones and stays tall on tablets`() {
        // Portrait phone: ~30% height clamped to [160, 300]
        assertEquals(240f, computeOneUILargeTopBarDefaultHeightDp(390, 800), 0.01f)
        assertEquals(160f, computeOneUILargeTopBarDefaultHeightDp(320, 480), 0.01f)
        assertEquals(288f, computeOneUILargeTopBarDefaultHeightDp(440, 960), 0.01f)

        // Landscape phone: ~24% height clamped to [132, 168]
        assertEquals(132f, computeOneUILargeTopBarDefaultHeightDp(800, 390), 0.01f)

        // Landscape tablet / ultra-large screen (height >= 600dp): ~28% height clamped to [180, 280]
        assertEquals(201.6f, computeOneUILargeTopBarDefaultHeightDp(1024, 720), 0.01f)
        assertEquals(252f, computeOneUILargeTopBarDefaultHeightDp(1366, 900), 0.01f)
    }

    @Test
    fun `Miuix scroll behavior attaches overscroll without dead nestedScroll`() {
        val miuixBehavior = app.acloudroid.qwq.ui.design.AppTopBarScrollBehavior(isMiuix = true)
        assertTrue(miuixBehavior.isMiuix)
        assertEquals(null, miuixBehavior.oneUi)

        val materialBehavior = app.acloudroid.qwq.ui.design.AppTopBarScrollBehavior()
        assertFalse(materialBehavior.isMiuix)
        assertEquals(androidx.compose.ui.Modifier, materialBehavior.attachScrollModifier(androidx.compose.ui.Modifier))
    }

    @Test
    fun `One UI collapsing header stops collapsed on fling to top and expands only on user drag`() {
        val state = OneUICollapsingHeaderState().apply {
            heightOffsetLimit = -400f
            heightOffset = -400f
        }

        // Fling (SideEffect) reaching top must not expand the collapsed header
        val flingConsumed = state.nestedScrollConnection.onPostScroll(
            consumed = Offset.Zero,
            available = Offset(0f, 120f),
            source = NestedScrollSource.SideEffect
        )
        assertEquals(Offset.Zero, flingConsumed)
        assertEquals(-400f, state.heightOffset, 0.01f)

        // Direct user drag (UserInput) at top expands the header
        val dragConsumed = state.nestedScrollConnection.onPostScroll(
            consumed = Offset.Zero,
            available = Offset(0f, 120f),
            source = NestedScrollSource.UserInput
        )
        assertEquals(Offset(0f, 120f), dragConsumed)
        assertEquals(-280f, state.heightOffset, 0.01f)

        // Upward scroll collapses the header again
        val upConsumed = state.nestedScrollConnection.onPreScroll(
            available = Offset(0f, -60f),
            source = NestedScrollSource.UserInput
        )
        assertEquals(Offset(0f, -60f), upConsumed)
        assertEquals(-340f, state.heightOffset, 0.01f)
    }
}
