package app.acloudroid.qwq.ui.theme

import org.junit.Assert.assertEquals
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
    }

    @Test
    fun `fromStorageKey falls back to material for unknown or blank keys`() {
        assertEquals(UiStyle.MATERIAL, UiStyle.fromStorageKey(null))
        assertEquals(UiStyle.MATERIAL, UiStyle.fromStorageKey(""))
        assertEquals(UiStyle.MATERIAL, UiStyle.fromStorageKey("unknown_theme"))
    }

    @Test
    fun `selectableEntries exposes Material Miuix and One UI`() {
        val selectable = UiStyle.selectableEntries
        assertEquals(3, selectable.size)
        assertTrue(UiStyle.MATERIAL in selectable)
        assertTrue(UiStyle.MIUIX in selectable)
        assertTrue(UiStyle.ONE_UI in selectable)
        assertTrue(UiStyle.ONE_UI.isSelectable)
    }
}
