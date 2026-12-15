package app.acloudroid.qwq.feature.photos.data

import app.acloudroid.qwq.data.session.SessionManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Issue2BackupGuardTest {

    @Test
    fun `isContentDuplicate requires matching non-blank SHA-256`() {
        assertTrue(
            UploadQueueGuards.isContentDuplicate(
                candidateSha256 = "abc123==",
                existingHashes = listOf("", null, "xyz999==", "abc123==")
            )
        )
        assertFalse(
            UploadQueueGuards.isContentDuplicate(
                candidateSha256 = "abc123==",
                existingHashes = listOf("def456==", "xyz999==")
            )
        )
        assertFalse(
            UploadQueueGuards.isContentDuplicate(
                candidateSha256 = "",
                existingHashes = listOf("", "abc123==")
            )
        )
        assertFalse(
            UploadQueueGuards.isContentDuplicate(
                candidateSha256 = null,
                existingHashes = listOf(null, "abc123==")
            )
        )
    }

    @Test
    fun `isReloginAccountMismatch allows same or unset DSID and blocks different DSID`() {
        assertFalse(SessionManager.isReloginAccountMismatch("1001", "1001"))
        assertFalse(SessionManager.isReloginAccountMismatch(" 1001 ", "1001"))
        assertFalse(SessionManager.isReloginAccountMismatch(null, "1001"))
        assertFalse(SessionManager.isReloginAccountMismatch("", "1001"))
        assertFalse(SessionManager.isReloginAccountMismatch("1001", null))
        assertFalse(SessionManager.isReloginAccountMismatch("1001", "  "))

        assertTrue(SessionManager.isReloginAccountMismatch("1001", "2002"))
        assertTrue(SessionManager.isReloginAccountMismatch("1001", " 2002 "))
    }
}
