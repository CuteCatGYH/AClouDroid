package app.acloudroid.qwq.feature.photos.ai.work

import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class HybridSearchFusionTest {

    private fun asset(id: String, mediaType: String = "IMAGE", isHidden: Boolean = false) =
        PhotoAssetEntity(
            id = id,
            masterId = "m_$id",
            filename = "$id.JPG",
            assetDate = 1000L,
            addedDate = 1000L,
            isFavorite = false,
            isHidden = isHidden,
            mediaType = mediaType
        )

    @Test
    fun `fuse prioritizes exact SQL then OCR then semantic while deduplicating and filtering hidden`() {
        val sql = listOf(asset("exact1"))
        val extra = mapOf(
            "exact1" to asset("exact1"),
            "ocr1" to asset("ocr1"),
            "sem1" to asset("sem1"),
            "hidden1" to asset("hidden1", isHidden = true),
            "vid1" to asset("vid1", mediaType = "VIDEO")
        )

        val fused = HybridSearchFusion.fuse(
            sqlRows = sql,
            ocrOrderedIds = listOf("exact1", "ocr1", "hidden1"),
            semanticOrderedIds = listOf("ocr1", "sem1", "vid1"),
            extraEntitiesById = extra,
            allowedTypeFilter = { it.mediaType != "VIDEO" }
        )

        assertEquals(listOf("exact1", "ocr1", "sem1"), fused.photos.map { it.id })
        assertEquals(SearchMatchOrigin.METADATA_EXACT, fused.originByAssetId["exact1"])
        assertEquals(SearchMatchOrigin.OCR_TEXT, fused.originByAssetId["ocr1"])
        assertEquals(SearchMatchOrigin.SEMANTIC_AI, fused.originByAssetId["sem1"])
    }
}
