package app.acloudroid.qwq.security

import android.content.SharedPreferences
import app.acloudroid.qwq.data.session.SessionManager
import app.acloudroid.qwq.util.ExternalUriValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class P0SecurityTest {

    @Test
    fun `ExternalUriValidator rejects file scheme and self authorities`() {
        val pkg = "app.acloudroid.qwq.debug"
        // File scheme attacks
        assertFalse(ExternalUriValidator.isSafeExternalShareUri("file", "", pkg))
        assertFalse(ExternalUriValidator.isSafeExternalShareUri("file", null, pkg))
        assertFalse(ExternalUriValidator.isSafeExternalShareUri("FILE", "", pkg))
        assertFalse(ExternalUriValidator.isSafeExternalShareUri("javascript", "foo", pkg))

        // Self FileProvider / MediaProvider / DocumentsProvider confused-deputy attacks
        assertFalse(ExternalUriValidator.isSafeExternalShareUri("content", "app.acloudroid.qwq.debug.fileprovider", pkg))
        assertFalse(ExternalUriValidator.isSafeExternalShareUri("content", "app.acloudroid.qwq.fileprovider", pkg))
        assertFalse(ExternalUriValidator.isSafeExternalShareUri("content", "app.acloudroid.qwq.debug.cloudmedia", pkg))
        assertFalse(ExternalUriValidator.isSafeExternalShareUri("content", "app.acloudroid.qwq.documents", pkg))
        assertFalse(ExternalUriValidator.isSafeExternalShareUri("content", "user@app.acloudroid.qwq.debug.fileprovider", pkg))
        assertFalse(ExternalUriValidator.isSafeExternalShareUri("content", "", pkg))
        assertFalse(ExternalUriValidator.isSafeExternalShareUri("content", null, pkg))

        // Legitimate external providers
        assertTrue(ExternalUriValidator.isSafeExternalShareUri("content", "media", pkg))
        assertTrue(ExternalUriValidator.isSafeExternalShareUri("content", "com.android.providers.media.documents", pkg))
        assertTrue(ExternalUriValidator.isSafeExternalShareUri("content", "com.sec.android.gallery3d.fileprovider", pkg))
    }

    @Test
    fun `ExternalUriValidator sanitizeExtension blocks path traversal`() {
        assertEquals("jpg", ExternalUriValidator.sanitizeExtension("JPG"))
        assertEquals("bin", ExternalUriValidator.sanitizeExtension("../../bin"))
        assertEquals("sharedpref", ExternalUriValidator.sanitizeExtension("../shared_prefs/a.xml/sh"))
        assertEquals("", ExternalUriValidator.sanitizeExtension("../../.."))
        assertEquals("abcdefghij", ExternalUriValidator.sanitizeExtension("abcdefghijklmno"))
    }

    @Test
    fun `SessionManager initEncryptedPrefsWithFactory retries once then fails closed without plaintext fallback`() {
        var deleteCalled = 0
        var attempts = 0
        val dummyPrefs = java.lang.reflect.Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)
        ) { _, _, _ -> null } as SharedPreferences

        // First call fails, cleanup runs, second call succeeds
        val recovered = SessionManager.initEncryptedPrefsWithFactory(
            deletePrefs = { deleteCalled++ },
            factory = {
                attempts++
                if (attempts == 1) throw RuntimeException("KeyStore permanently invalidated")
                dummyPrefs
            }
        )
        assertSame(dummyPrefs, recovered)
        assertEquals(1, deleteCalled)
        assertEquals(2, attempts)

        // Both attempts fail -> must throw IllegalStateException, never degrade to plaintext
        var doubleFailDeletes = 0
        var thrown: Throwable? = null
        try {
            SessionManager.initEncryptedPrefsWithFactory(
                deletePrefs = { doubleFailDeletes++ },
                factory = { throw RuntimeException("KeyStore broken") }
            )
        } catch (t: Throwable) {
            thrown = t
        }
        assertTrue(thrown is IllegalStateException)
        assertEquals(1, doubleFailDeletes)
    }

    @Test
    fun `SessionManager isTrustedAvatarUrl enforces HTTPS and Apple-iCloud domain whitelist`() {
        // Trusted HTTPS iCloud/Apple hosts
        assertTrue(SessionManager.isTrustedAvatarUrl("https://p01-avatar.icloud.com/123/photo.jpg"))
        assertTrue(SessionManager.isTrustedAvatarUrl("https://p42-avatar.icloud.com.cn/123/photo.png"))
        assertTrue(SessionManager.isTrustedAvatarUrl("https://cvws.icloud-content.com/B/abc"))
        assertTrue(SessionManager.isTrustedAvatarUrl("https://cvws.icloud-content.com.cn/B/abc"))
        assertTrue(SessionManager.isTrustedAvatarUrl("https://idmsa.apple.com/avatar.jpg"))
        assertTrue(SessionManager.isTrustedAvatarUrl("https://is1-ssl.mzstatic.com/image/thumb/a.jpg"))

        // Rejected: non-HTTPS, spoofing, userinfo bypass, untrusted hosts
        assertFalse(SessionManager.isTrustedAvatarUrl("http://p01-avatar.icloud.com/123/photo.jpg"))
        assertFalse(SessionManager.isTrustedAvatarUrl("https://evil.com/icloud.com/photo.jpg"))
        assertFalse(SessionManager.isTrustedAvatarUrl("https://icloud.com.evil.com/photo.jpg"))
        assertFalse(SessionManager.isTrustedAvatarUrl("https://user@icloud.com/photo.jpg"))
        assertFalse(SessionManager.isTrustedAvatarUrl("file:///data/data/app.acloudroid.qwq/a.jpg"))
        assertFalse(SessionManager.isTrustedAvatarUrl("javascript:alert(1)"))
    }
}
