package app.acloudroid.qwq.feature.photos.ai.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaddleOcrPostProcessTest {

    @Test
    fun `extractTextBoxes separates connected regions and applies DBNet unclip`() {
        val w = 64
        val h = 64
        val map = FloatArray(w * h)
        for (y in 10..15) {
            for (x in 12..32) {
                map[y * w + x] = 0.85f
            }
        }
        for (y in 40..45) {
            for (x in 20..40) {
                map[y * w + x] = 0.90f
            }
        }
        // Single low-score speck should be ignored
        map[5 * w + 5] = 0.9f

        val boxes = PaddleOcrEngine.extractTextBoxes(map, w, h)
        assertEquals(2, boxes.size)
        assertTrue(boxes[0].x1 < 12 && boxes[0].x2 > 32)
        assertTrue(boxes[0].y1 < boxes[1].y1)
    }

    @Test
    fun `decodeCtcGreedy collapses repeated characters and skips blank index 0`() {
        val dict = listOf("顺", "丰", "速", "运")
        // CTC classCount = dict.size + 2 (0=blank, 1..4=dict, 5=space)
        val c = 6
        val steps = 8
        val probs = FloatArray(steps * c) { 0.01f }
        val path = intArrayOf(1, 1, 0, 2, 5, 3, 4, 4) // "顺 丰速运" -> "顺丰 速运"
        for (t in 0 until steps) {
            probs[t * c + path[t]] = 0.95f
        }
        val decoded = PaddleOcrEngine.decodeCtcGreedy(probs, c, dict)
        assertEquals("顺丰 速运", decoded)
    }

    @Test
    fun `estimateSimilarityTransform aligns translated and scaled 5 keypoints accurately`() {
        val dst = floatArrayOf(38f, 51f, 73f, 51f, 56f, 71f, 41f, 92f, 70f, 92f)
        // Simulate source scaled 2x + shifted by (+100, +50)
        val src = FloatArray(10) { idx ->
            if (idx % 2 == 0) dst[idx] * 2f + 100f else dst[idx] * 2f + 50f
        }
        val params = BitmapAiUtils.estimateSimilarityTransform(src, dst)
        val a = params[0]
        val b = params[1]
        val tx = params[2]
        val ty = params[3]
        for (p in 0 until 5) {
            val mx = a * src[p * 2] - b * src[p * 2 + 1] + tx
            val my = b * src[p * 2] + a * src[p * 2 + 1] + ty
            assertTrue(kotlin.math.abs(mx - dst[p * 2]) < 0.05f)
            assertTrue(kotlin.math.abs(my - dst[p * 2 + 1]) < 0.05f)
        }
    }
}
