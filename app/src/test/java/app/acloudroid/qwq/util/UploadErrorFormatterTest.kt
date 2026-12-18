package app.acloudroid.qwq.util

import app.acloudroid.qwq.feature.local.ui.QueueSubtitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadErrorFormatterTest {

    @Test
    fun `issue3 multiline 413 quota json collapses to clear quota message`() {
        val raw = """
            ASSETS_UPLOAD_FAILED: Status 413: {
              "uuid" : "5854d533-89cf-4264-a274-8508cee960ef",
              "retryAfter" : 301,
              "serverErrorCode" : "QUOTA_EXCEEDED",
              "reason" : "Quota exceeded",
              "errorClass" : "QUOTA_EXCEEDED",
              "error" : "QUOTA_EXCEEDED"
            }
        """.trimIndent()

        assertTrue(UploadErrorFormatter.isQuotaExceeded(raw))
        assertEquals(UploadErrorFormatter.QUOTA_FULL_MESSAGE, UploadErrorFormatter.formatQueueErrorBrief(raw))
        assertEquals(
            "341 KB · ${UploadErrorFormatter.QUOTA_FULL_MESSAGE}",
            QueueSubtitle.build("341 KB", QueueSubtitle.STATUS_FAILED, raw)
        )
    }

    @Test
    fun `non-quota multiline CloudKit json extracts serverErrorCode and reason without newlines`() {
        val raw = """
            MODIFY_FAILED: Status 409: {
              "uuid" : "1111-2222",
              "serverErrorCode" : "CONFLICT",
              "reason" : "recordChangeTag mismatch"
            }
        """.trimIndent()

        assertFalse(UploadErrorFormatter.isQuotaExceeded(raw))
        val formatted = UploadErrorFormatter.formatQueueErrorBrief(raw)
        assertFalse(formatted.contains('\n'))
        assertFalse(formatted.contains("1111-2222"))
        assertEquals("MODIFY_FAILED: Status 409: CONFLICT: recordChangeTag mismatch", formatted)
    }

    @Test
    fun `QueueSubtitle still hides stale error when row is PENDING`() {
        assertEquals("6.2 MB", QueueSubtitle.build("6.2 MB", "PENDING", "QUOTA_EXCEEDED"))
    }
}
