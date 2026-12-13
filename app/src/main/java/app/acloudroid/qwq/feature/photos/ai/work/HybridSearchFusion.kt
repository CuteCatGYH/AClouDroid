package app.acloudroid.qwq.feature.photos.ai.work

import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity

enum class SearchMatchOrigin {
    METADATA_EXACT,
    OCR_TEXT,
    SEMANTIC_AI
}

data class HybridSearchFusedResult(
    val photos: List<PhotoAssetEntity>,
    val originByAssetId: Map<String, SearchMatchOrigin>
)

/**
 * Pure-Kotlin Reciprocal Rank Fusion & priority-preserving merge across:
 *  1. Exact Room metadata SQL matches (filename / album / memory / person)
 *  2. Offline OCR text hits
 *  3. SigLIP 2 semantic vector top-K hits
 */
internal object HybridSearchFusion {

    fun fuse(
        sqlRows: List<PhotoAssetEntity>,
        ocrOrderedIds: List<String>,
        semanticOrderedIds: List<String>,
        extraEntitiesById: Map<String, PhotoAssetEntity>,
        allowedTypeFilter: (PhotoAssetEntity) -> Boolean
    ): HybridSearchFusedResult {
        val merged = ArrayList<PhotoAssetEntity>(sqlRows.size + ocrOrderedIds.size + semanticOrderedIds.size)
        val seen = HashSet<String>(merged.size + 16)
        val origins = HashMap<String, SearchMatchOrigin>(merged.size + 16)

        for (p in sqlRows) {
            if (!allowedTypeFilter(p)) continue
            if (seen.add(p.id)) {
                merged.add(p)
                origins[p.id] = SearchMatchOrigin.METADATA_EXACT
            }
        }

        for (id in ocrOrderedIds) {
            if (seen.contains(id)) continue
            val entity = extraEntitiesById[id] ?: continue
            if (!allowedTypeFilter(entity) || entity.isHidden) continue
            if (seen.add(id)) {
                merged.add(entity)
                origins[id] = SearchMatchOrigin.OCR_TEXT
            }
        }

        for (id in semanticOrderedIds) {
            if (seen.contains(id)) continue
            val entity = extraEntitiesById[id] ?: continue
            if (!allowedTypeFilter(entity) || entity.isHidden) continue
            if (seen.add(id)) {
                merged.add(entity)
                origins[id] = SearchMatchOrigin.SEMANTIC_AI
            }
        }

        return HybridSearchFusedResult(photos = merged, originByAssetId = origins)
    }
}
