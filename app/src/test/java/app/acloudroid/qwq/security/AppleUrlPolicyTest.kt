package app.acloudroid.qwq.security

import app.acloudroid.qwq.feature.photos.data.image.ICloudPhotoInterceptor
import app.acloudroid.qwq.util.AppleUrlPolicy
import app.acloudroid.qwq.util.BoundedBitmapDecoder
import app.acloudroid.qwq.util.SafeFileName
import app.acloudroid.qwq.util.WebNavDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket

class AppleUrlPolicyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `ICloudPhotoInterceptor isICloudApiUrl rejects substring spoofing and cleartext http`() {
        assertTrue(ICloudPhotoInterceptor.isICloudApiUrl("https://p68-drivews.icloud.com/getIcons?id=1"))
        assertTrue(ICloudPhotoInterceptor.isICloudApiUrl("https://p203-drivews.icloud.com.cn/getIcons?id=1"))

        assertFalse(ICloudPhotoInterceptor.isICloudApiUrl("https://evil-icloud.com/getIcons?id=1"))
        assertFalse(ICloudPhotoInterceptor.isICloudApiUrl("https://icloud.com.attacker.test/getIcons?id=1"))
        assertFalse(ICloudPhotoInterceptor.isICloudApiUrl("https://p68-drivews.icloud.com.evil.org/getIcons"))
        assertFalse(ICloudPhotoInterceptor.isICloudApiUrl("http://p68-drivews.icloud.com/getIcons?id=1"))
        assertFalse(ICloudPhotoInterceptor.isICloudApiUrl("https://user:pass@p68-drivews.icloud.com/getIcons"))
        assertFalse(ICloudPhotoInterceptor.isICloudApiUrl("https://cvws.icloud-content.com/B/abc"))
        assertFalse(ICloudPhotoInterceptor.isICloudApiUrl("https://cvws.icloud-content.com.cn/B/abc"))
    }

    @Test
    fun `classifyWebNavigation enforces Apple HTTPS allowlist and blocks dangerous schemes`() {
        assertEquals(WebNavDecision.ALLOW_IN_WEBVIEW, AppleUrlPolicy.classifyWebNavigation("https://www.icloud.com/photos/"))
        assertEquals(WebNavDecision.ALLOW_IN_WEBVIEW, AppleUrlPolicy.classifyWebNavigation("https://www.icloud.com.cn/notes/"))
        assertEquals(WebNavDecision.ALLOW_IN_WEBVIEW, AppleUrlPolicy.classifyWebNavigation("https://idmsa.apple.com/auth"))

        assertEquals(WebNavDecision.OPEN_EXTERNAL_HTTPS, AppleUrlPolicy.classifyWebNavigation("https://evil-icloud.com/phish"))
        assertEquals(WebNavDecision.OPEN_EXTERNAL_HTTPS, AppleUrlPolicy.classifyWebNavigation("https://icloud.com.evil.org/login"))

        assertEquals(WebNavDecision.BLOCK, AppleUrlPolicy.classifyWebNavigation("http://www.icloud.com/"))
        assertEquals(WebNavDecision.BLOCK, AppleUrlPolicy.classifyWebNavigation("file:///etc/hosts"))
        assertEquals(WebNavDecision.BLOCK, AppleUrlPolicy.classifyWebNavigation("content://app.acloudroid.qwq.fileprovider/a"))
        assertEquals(WebNavDecision.BLOCK, AppleUrlPolicy.classifyWebNavigation("javascript:alert(1)"))
        assertEquals(WebNavDecision.BLOCK, AppleUrlPolicy.classifyWebNavigation("https://user@www.icloud.com/"))
    }

    @Test
    fun `isSafeModelDownloadUrl allows https and LAN http only while blocking public http`() {
        assertTrue(AppleUrlPolicy.isSafeModelDownloadUrl("https://huggingface.co/model.onnx"))
        assertTrue(AppleUrlPolicy.isSafeModelDownloadUrl("https://hf-mirror.com/model.onnx"))
        assertTrue(AppleUrlPolicy.isSafeModelDownloadUrl("http://127.0.0.1:8080/model.onnx"))
        assertTrue(AppleUrlPolicy.isSafeModelDownloadUrl("http://192.168.1.25:9000/model.onnx"))
        assertTrue(AppleUrlPolicy.isSafeModelDownloadUrl("http://10.0.0.2/model.onnx"))
        assertTrue(AppleUrlPolicy.isSafeModelDownloadUrl("http://172.16.5.4/model.onnx"))
        assertTrue(AppleUrlPolicy.isSafeModelDownloadUrl("http://[::1]:8080/model.onnx"))

        assertFalse(AppleUrlPolicy.isSafeModelDownloadUrl("http://8.8.8.8/model.onnx"))
        assertFalse(AppleUrlPolicy.isSafeModelDownloadUrl("http://172.32.0.1/model.onnx"))
        assertFalse(AppleUrlPolicy.isSafeModelDownloadUrl("http://hf-mirror.com/model.onnx"))
        assertFalse(AppleUrlPolicy.isSafeModelDownloadUrl("file:///sdcard/model.onnx"))
    }

    @Test
    fun `SafeFileName driveThumbFile avoids 32-bit hashCode collisions`() {
        val dir = tempFolder.newFolder("drive_thumbs")
        val idA = "Aa"
        val idB = "BB"
        assertEquals(idA.hashCode(), idB.hashCode())

        val fileA = SafeFileName.driveThumbFile(dir, idA)
        val fileB = SafeFileName.driveThumbFile(dir, idB)
        assertNotEquals(fileA.name, fileB.name)
        assertTrue(fileA.canonicalPath.startsWith(dir.canonicalPath))
        assertTrue(fileB.canonicalPath.startsWith(dir.canonicalPath))
    }

    @Test
    fun `BoundedBitmapDecoder computeInSampleSize scales huge images cleanly`() {
        assertEquals(1, BoundedBitmapDecoder.computeInSampleSize(4032, 3024, 4096))
        assertEquals(2, BoundedBitmapDecoder.computeInSampleSize(8000, 6000, 4096))
        assertEquals(8, BoundedBitmapDecoder.computeInSampleSize(6000, 6000, 1024))
    }

    @Test
    fun `openValidatedConnection blocks redirects to untrusted domains`() {
        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val t = Thread {
            while (!server.isClosed) {
                try {
                    val s = server.accept()
                    val r = BufferedReader(InputStreamReader(s.getInputStream()))
                    while (true) {
                        val line = r.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    s.getOutputStream().write(
                        "HTTP/1.1 302 Found\r\nLocation: http://8.8.8.8/evil.onnx\r\nContent-Length: 0\r\n\r\n".toByteArray()
                    )
                    s.close()
                } catch (_: Exception) {
                    break
                }
            }
        }
        t.start()
        try {
            var blocked = false
            try {
                AppleUrlPolicy.openValidatedConnection(
                    initialUrl = "http://127.0.0.1:${server.localPort}/model.onnx",
                    allowUrl = { AppleUrlPolicy.isSafeModelDownloadUrl(it) }
                )
            } catch (_: SecurityException) {
                blocked = true
            }
            assertTrue("Redirect to public HTTP 8.8.8.8 must throw SecurityException", blocked)
        } finally {
            server.close()
            t.join(1000)
        }
    }
}
