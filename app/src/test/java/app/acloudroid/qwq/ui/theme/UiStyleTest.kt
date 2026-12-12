package app.acloudroid.qwq.ui.theme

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
    fun `only One UI enables collapsing large title bars`() {
        assertTrue(usesCollapsingLargeTitle(UiStyle.ONE_UI))
        assertFalse(usesCollapsingLargeTitle(UiStyle.MIUIX))
        assertFalse(usesCollapsingLargeTitle(UiStyle.MATERIAL))
        assertFalse(usesCollapsingLargeTitle(UiStyle.MATERIAL1))
    }

    @Test
    fun `One UI expanded top bar height tightens cleanly in landscape vs portrait`() {
        // Portrait phone: ~28% height clamped to [148, 240]
        assertEquals(224f, computeOneUILargeTopBarDefaultHeightDp(390, 800), 0.01f)
        assertEquals(148f, computeOneUILargeTopBarDefaultHeightDp(320, 480), 0.01f)
        assertEquals(240f, computeOneUILargeTopBarDefaultHeightDp(440, 960), 0.01f)

        // Landscape / unfolded short height: ~24% height clamped to [132, 168]
        assertEquals(132f, computeOneUILargeTopBarDefaultHeightDp(800, 390), 0.01f)
        assertEquals(168f, computeOneUILargeTopBarDefaultHeightDp(1024, 720), 0.01f)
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
}
