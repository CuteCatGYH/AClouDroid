package app.acloudroid.qwq.feature.photos.ai.store

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.abs

class CompactVectorStoreTest {

    @Rule
    @JvmField
    val tmp = TemporaryFolder()

    @Test
    fun `quantize roundtrip and topK cosine scoring stay accurate`() = runBlocking {
        val file = tmp.newFile("siglip_test.vec")
        file.delete()
        val store = CompactVectorStore(file, dim = 768)

        val v0 = FloatArray(768) { if (it < 16) 1f else 0f }
        val v1 = FloatArray(768) { if (it in 8 until 24) 1f else 0f }
        val v2 = FloatArray(768) { if (it in 200 until 216) 1f else 0f }

        store.putVector(0, CompactVectorStore.l2Normalize(v0))
        store.putVector(1, CompactVectorStore.l2Normalize(v1))
        store.putVector(2, CompactVectorStore.l2Normalize(v2))
        store.releaseMemory()

        val hits = store.searchTopK(CompactVectorStore.l2Normalize(v0), minScore = 0.2f, topK = 5)
        assertEquals(2, hits.size)
        assertEquals(0, hits[0].slot)
        assertTrue("Expected near-1.0 self similarity, got ${hits[0].score}", abs(hits[0].score - 1.0f) < 0.02f)
        assertEquals(1, hits[1].slot)
        assertTrue("Expected ~0.5 overlap similarity, got ${hits[1].score}", abs(hits[1].score - 0.5f) < 0.03f)

        store.clear()
        assertEquals(0, store.searchTopK(CompactVectorStore.l2Normalize(v0), minScore = 0.1f, topK = 5).size)
    }

    @Test
    fun `adaptive semantic search suppresses hubness baseline shift while preserving true outliers`() {
        val dim = 64
        val q = CompactVectorStore.l2Normalize(FloatArray(dim) { if (it == 0) 1f else 0f })

        // Build 100 slots with target cosine similarities against q, spreading orthogonal energy across
        // dims 1..63 so INT8 quantization matches real 768-dim SigLIP 2 scale (~0.13 instead of 1.0).
        fun makeVectors(scores: List<Float>): Pair<FloatArray, ByteArray> {
            val scales = FloatArray(scores.size)
            val quant = ByteArray(scores.size * dim)
            val orthDim = dim - 1
            val invSqrtOrth = 1f / kotlin.math.sqrt(orthDim.toFloat())
            scores.forEachIndexed { idx, s ->
                val c = s.coerceIn(-0.99f, 0.99f)
                val sin = kotlin.math.sqrt(1f - c * c)
                val vec = FloatArray(dim)
                vec[0] = c
                for (d in 1 until dim) {
                    val sign = if (((idx + d) and 1) == 0) 1f else -1f
                    vec[d] = sign * sin * invSqrtOrth
                }
                val (qb, sc) = CompactVectorStore.quantizeNormalized(vec)
                scales[idx] = sc
                System.arraycopy(qb, 0, quant, idx * dim, dim)
            }
            return scales to quant
        }

        // Case 1: Hubness shift (like 'DevCheck': p50≈0.052, sigma≈0.027, top unrelated ~0.118)
        val hubScores = List(100) { i ->
            val u = (i - 50) / 50f // -1..+1
            0.052f + u * 0.066f
        }
        val (hubScales, hubQuant) = makeVectors(hubScores)
        val hubResp = CompactVectorStore.scoreAdaptiveTopK(
            queryNormalized = q,
            dim = dim,
            slotCount = hubScores.size,
            scales = hubScales,
            quantized = hubQuant
        )
        assertTrue(
            "Expected hubness query with high baseline variance to return 0 hits, got ${hubResp.hits.size} (p50=${hubResp.medianScore}, sigma=${hubResp.lowerSigma}, cutoff=${hubResp.effectiveMinScore})",
            hubResp.hits.isEmpty()
        )

        // Case 2: Concrete sparse query ('dog'/'狗': p50≈0.022, sigma≈0.012, 2 true dogs at 0.112 & 0.099)
        val dogScores = MutableList(98) { i ->
            val u = (i - 49) / 49f
            0.022f + u * 0.018f
        }.apply {
            add(0.112f)
            add(0.099f)
        }
        val (dogScales, dogQuant) = makeVectors(dogScores)
        val dogResp = CompactVectorStore.scoreAdaptiveTopK(
            queryNormalized = q,
            dim = dim,
            slotCount = dogScores.size,
            scales = dogScales,
            quantized = dogQuant
        )
        assertEquals(2, dogResp.hits.size)
        assertEquals(98, dogResp.hits[0].slot)
        assertEquals(99, dogResp.hits[1].slot)

        // Case 3: Multi-match query ('cat'/'猫': 85 background around 0.026 +- 0.018 and 15 cats at 0.105..0.133)
        val catScores = MutableList(85) { i ->
            val u = (i - 42) / 42f
            0.026f + u * 0.018f
        }.apply {
            for (k in 0 until 15) {
                add(0.105f + k * 0.002f)
            }
        }
        val (catScales, catQuant) = makeVectors(catScores)
        val catResp = CompactVectorStore.scoreAdaptiveTopK(
            queryNormalized = q,
            dim = dim,
            slotCount = catScores.size,
            scales = catScales,
            quantized = catQuant
        )
        assertEquals(
            "Expected all 15 true cat matches to survive lower-tail sigma estimation, got ${catResp.hits.size} (p50=${catResp.medianScore}, sigma=${catResp.lowerSigma}, cutoff=${catResp.effectiveMinScore})",
            15,
            catResp.hits.size
        )
    }
}
