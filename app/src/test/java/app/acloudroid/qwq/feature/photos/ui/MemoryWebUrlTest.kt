package app.acloudroid.qwq.feature.photos.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryWebUrlTest {
    @Test
    fun buildsChinaAndGlobalDeepLinks() {
        assertEquals(
            "https://www.icloud.com.cn/photos/#/memories/6EC397E9-96F1-45EA-9BD9-18A02E91DDE8/",
            buildMemoryWebUrl(
                isChinaMainland = true,
                memoryId = "6EC397E9-96F1-45EA-9BD9-18A02E91DDE8"
            )
        )
        assertEquals(
            "https://www.icloud.com/photos/#/memories/ABC-123/",
            buildMemoryWebUrl(
                isChinaMainland = false,
                memoryId = "ABC-123"
            )
        )
    }

    @Test
    fun prefersCanonicalRemappedIdWhenPresent() {
        assertEquals(
            "https://www.icloud.com.cn/photos/#/memories/CANONICAL-UUID/",
            buildMemoryWebUrl(
                isChinaMainland = true,
                memoryId = "DUPLICATE-UUID",
                remappedId = "CANONICAL-UUID"
            )
        )
        assertEquals(
            "https://www.icloud.com.cn/photos/#/memories/PRIMARY-UUID/",
            buildMemoryWebUrl(
                isChinaMainland = true,
                memoryId = " /PRIMARY-UUID/ ",
                remappedId = "   "
            )
        )
    }

    @Test
    fun fallsBackToPhotosRootWhenIdsAreBlank() {
        assertEquals(
            "https://www.icloud.com.cn/photos/",
            buildMemoryWebUrl(isChinaMainland = true, memoryId = "", remappedId = null)
        )
        assertEquals(
            "https://www.icloud.com/photos/",
            buildMemoryWebUrl(isChinaMainland = false, memoryId = null, remappedId = "  ")
        )
    }
}
