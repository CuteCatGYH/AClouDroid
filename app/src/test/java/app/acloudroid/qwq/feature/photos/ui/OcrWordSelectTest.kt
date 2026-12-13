package app.acloudroid.qwq.feature.photos.ui

import app.acloudroid.qwq.feature.photos.ai.work.AiIndexingProgress
import org.junit.Assert.assertEquals
import org.junit.Test

class OcrWordSelectTest {

    @Test
    fun `tokenizeOcrText keeps ASCII words intact and splits CJK characters cleanly`() {
        val tokens = tokenizeOcrText("处理器\nQualcomm SM8850\nARMv9-A 架构")
        assertEquals(
            listOf("处", "理", "器", "Qualcomm", "SM8850", "ARMv9-A", "架", "构"),
            tokens.map { it.text }
        )
        assertEquals(listOf(0, 0, 0, 1, 1, 2, 2, 2), tokens.map { it.lineIndex })
    }

    @Test
    fun `joinSelectedOcrTokens preserves line breaks and smart spacing`() {
        val tokens = tokenizeOcrText("处理器\nQualcomm SM8850\nARMv9-A 架构")
        // Select "处理器" + "Qualcomm SM8850"
        val joined = joinSelectedOcrTokens(tokens, setOf(0, 1, 2, 3, 4))
        assertEquals("处理器\nQualcomm SM8850", joined)

        // Select only CJK substring "架构"
        val cjkOnly = joinSelectedOcrTokens(tokens, setOf(6, 7))
        assertEquals("架构", cjkOnly)
    }

    @Test
    fun `AiIndexingProgress cumulativeDone continues from alreadyIndexedAtStart instead of resetting to zero`() {
        val resumed = AiIndexingProgress(
            isRunning = true,
            processedInRun = 14,
            totalPendingAtStart = 16489,
            alreadyIndexedAtStart = 86,
            visibleTotal = 16575
        )
        assertEquals(100, resumed.cumulativeDone)
        assertEquals(16575, resumed.cumulativeTotal)
    }
}
