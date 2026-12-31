package app.acloudroid.qwq.play

import app.acloudroid.qwq.BuildConfig
import app.acloudroid.qwq.provider.ShizukuMediaHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies per-distribution channel compliance flags so future changes cannot accidentally
 * re-enable restricted features or permissions in the Google Play or F-Droid builds.
 */
class DistributionFlavorConfigTest {

    @Test
    fun `distribution channel flags match channel compliance policy`() {
        when (BuildConfig.DISTRIBUTION_CHANNEL) {
            "play" -> {
                assertFalse("Google Play builds must disable self-update", BuildConfig.ENABLE_SELF_UPDATE)
                assertFalse("Google Play builds must exclude Shizuku", BuildConfig.ENABLE_SHIZUKU)
                assertFalse("Google Play builds must disable full-screen intent", BuildConfig.ENABLE_FULL_SCREEN_INTENT)
                assertFalse(
                    "Google Play builds must disable direct battery exemption intent",
                    BuildConfig.ENABLE_BATTERY_OPTIMIZATION_EXEMPTION
                )
                assertFalse(ShizukuMediaHelper.isShizukuAvailable())
                assertFalse(ShizukuMediaHelper.hasShizukuPermission())
                assertEquals("", ShizukuMediaHelper.adbCommand)
            }
            "fdroid" -> {
                assertFalse("F-Droid builds must disable self-update", BuildConfig.ENABLE_SELF_UPDATE)
                assertTrue(BuildConfig.ENABLE_SHIZUKU)
                assertTrue(BuildConfig.ENABLE_FULL_SCREEN_INTENT)
                assertTrue(BuildConfig.ENABLE_BATTERY_OPTIMIZATION_EXEMPTION)
            }
            "github" -> {
                assertTrue(BuildConfig.ENABLE_SELF_UPDATE)
                assertTrue(BuildConfig.ENABLE_SHIZUKU)
                assertTrue(BuildConfig.ENABLE_FULL_SCREEN_INTENT)
                assertTrue(BuildConfig.ENABLE_BATTERY_OPTIMIZATION_EXEMPTION)
            }
            else -> throw AssertionError("Unexpected DISTRIBUTION_CHANNEL: ${BuildConfig.DISTRIBUTION_CHANNEL}")
        }
    }
}
