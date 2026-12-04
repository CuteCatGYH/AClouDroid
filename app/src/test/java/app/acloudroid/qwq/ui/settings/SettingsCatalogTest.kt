package app.acloudroid.qwq.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCatalogTest {

    @Test
    fun `all settings items are accounted for exactly once across submenus and direct items`() {
        val submenuItems = SettingsSubmenu.entries.flatMap { submenu ->
            submenu.groups.flatMap { it.items }
        }
        val directItems = SettingsCatalog.directItems
        val combined = submenuItems + directItems

        assertEquals(
            "Duplicate items found across settings catalog",
            combined.size,
            combined.toSet().size
        )
        assertEquals(
            "Every SettingsItem must belong to either a submenu or direct top-level entry",
            SettingsItem.entries.toSet(),
            combined.toSet()
        )
        assertEquals(
            setOf(
                SettingsItem.CLOUD_MEDIA_PROVIDER,
                SettingsItem.ICLOUD_WEB,
                SettingsItem.REPLAY_OOBE
            ),
            directItems.toSet()
        )
    }

    @Test
    fun `every submenu is referenced in top-level sections and has non-empty groups`() {
        val listedSubmenus = SettingsCatalog.sections
            .flatMap { it.entries }
            .filterIsInstance<SettingsTopEntry.Submenu>()
            .map { it.submenu }

        assertEquals(SettingsSubmenu.entries.toSet(), listedSubmenus.toSet())
        assertEquals(SettingsSubmenu.entries.size, listedSubmenus.size)

        SettingsSubmenu.entries.forEach { submenu ->
            assertTrue("Submenu $submenu must have at least one group", submenu.groups.isNotEmpty())
            assertTrue(
                "Submenu $submenu groups must not be empty",
                submenu.groups.all { it.items.isNotEmpty() }
            )
            assertEquals(submenu, SettingsSubmenu.fromName(submenu.name))
        }
        assertNull(SettingsSubmenu.fromName(null))
        assertNull(SettingsSubmenu.fromName("NON_EXISTENT"))
    }

    @Test
    fun `search filter matches title subtitle category and aliases case-insensitively`() {
        val candidates = listOf(
            SettingsSearchCandidate(
                item = SettingsItem.COLOR_PALETTE,
                title = "主题调色板",
                subtitle = "20 套内置配色与自定义 HEX / RGB 色号",
                categoryLabel = "外观与个性化",
                targetSubmenu = SettingsSubmenu.APPEARANCE,
                aliases = SettingsCatalog.aliasesFor(SettingsItem.COLOR_PALETTE)
            ),
            SettingsSearchCandidate(
                item = SettingsItem.CLOUD_MEDIA_PROVIDER,
                title = "系统照片选择器",
                subtitle = "通过 Shizuku 激活",
                categoryLabel = "系统整合",
                targetSubmenu = null,
                aliases = SettingsCatalog.aliasesFor(SettingsItem.CLOUD_MEDIA_PROVIDER)
            ),
            SettingsSearchCandidate(
                item = SettingsItem.NATIVE_LARGE_UPLOAD,
                title = "大文件原生上传",
                subtitle = "云上贵州大文件分片通道",
                categoryLabel = "高级功能",
                targetSubmenu = SettingsSubmenu.ADVANCED,
                aliases = SettingsCatalog.aliasesFor(SettingsItem.NATIVE_LARGE_UPLOAD)
            )
        )

        assertTrue(SettingsCatalog.filterSearchCandidates("   ", candidates).isEmpty())

        val hexHits = SettingsCatalog.filterSearchCandidates("hex", candidates)
        assertEquals(listOf(SettingsItem.COLOR_PALETTE), hexHits.map { it.item })

        val shizukuHits = SettingsCatalog.filterSearchCandidates("SHIZUKU", candidates)
        assertEquals(listOf(SettingsItem.CLOUD_MEDIA_PROVIDER), shizukuHits.map { it.item })

        val multiTokenHits = SettingsCatalog.filterSearchCandidates("高级 大文件", candidates)
        assertEquals(listOf(SettingsItem.NATIVE_LARGE_UPLOAD), multiTokenHits.map { it.item })

        assertTrue(SettingsCatalog.filterSearchCandidates("不存在的关键字", candidates).isEmpty())
    }
}
