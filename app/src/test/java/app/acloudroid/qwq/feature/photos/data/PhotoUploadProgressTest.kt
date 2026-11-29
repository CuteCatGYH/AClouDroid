package app.acloudroid.qwq.feature.photos.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoUploadProgressTest {

    @Test
    fun `parse hash and upload phases with speed calculation`() {
        val (hashState, sample1) = PhotoProgressCodec.parse(
            taskId = 7L,
            filename = "video.mp4",
            rawJson = """{"bytesUploaded":500,"totalBytes":1000,"progress":50,"phase":"HASH"}""",
            fallbackTotalBytes = 1000L,
            nowMs = 1000L,
            prevSample = null
        )
        assertNotNull(hashState)
        assertEquals("HASH", hashState!!.phase)
        assertEquals(50, hashState.percent)
        assertEquals(0.0, hashState.speedBytesPerSec, 0.01)
        assertNull(sample1)

        val (uploadStart, sample2) = PhotoProgressCodec.parse(
            taskId = 7L,
            filename = "video.mp4",
            rawJson = """{"bytesUploaded":0,"totalBytes":10485760,"progress":0,"phase":"UPLOAD"}""",
            fallbackTotalBytes = 10485760L,
            nowMs = 2000L,
            prevSample = sample1
        )
        assertEquals("UPLOAD", uploadStart!!.phase)
        assertEquals(0, uploadStart.percent)
        assertNotNull(sample2)

        val (uploadMid, _) = PhotoProgressCodec.parse(
            taskId = 7L,
            filename = "video.mp4",
            rawJson = """{"bytesUploaded":5242880,"totalBytes":10485760,"progress":50,"phase":"UPLOAD"}""",
            fallbackTotalBytes = 10485760L,
            nowMs = 3000L,
            prevSample = sample2
        )
        assertEquals(50, uploadMid!!.percent)
        assertEquals(5242880.0, uploadMid.speedBytesPerSec, 1.0)
        assertEquals("5.0 MB/s", PhotoProgressFormatter.formatSpeed(uploadMid.speedBytesPerSec))
    }

    @Test
    fun `commit phase always forces 100 percent`() {
        val (commitState, _) = PhotoProgressCodec.parse(
            taskId = 1L,
            filename = "video.mp4",
            rawJson = """{"bytesUploaded":1000,"totalBytes":1000,"progress":99,"phase":"COMMIT"}""",
            fallbackTotalBytes = 1000L,
            nowMs = 5000L,
            prevSample = null
        )
        assertEquals(PhotoProgressCodec.PHASE_COMMIT, commitState!!.phase)
        assertEquals(100, commitState.percent)
    }

    @Test
    fun `503 failure appends back-navigation login guidance`() {
        val hint = "请尝试返回上一页重新登录"
        val with503 = NativeUploadRepository.formatLoginFailureMessage(
            errorCode = "NATIVE_UNAVAILABLE",
            errorMessage = "init: GSA reply not a plist (HTTP 503)",
            retry503Hint = hint
        )
        assertTrue(with503.contains("HTTP 503"))
        assertTrue(with503.contains(hint))

        val otherErr = NativeUploadRepository.formatLoginFailureMessage(
            errorCode = "NATIVE_BAD_CREDENTIALS",
            errorMessage = "wrong password (-20101)",
            retry503Hint = hint
        )
        assertEquals("NATIVE_BAD_CREDENTIALS: wrong password (-20101)", otherErr)
        assertFalse(otherErr.contains(hint))
    }
}
