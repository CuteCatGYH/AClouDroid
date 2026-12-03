package app.acloudroid.qwq.ui.design

import android.os.Build
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppMaterialConfigTest {

    @Test
    fun blurDisabledAlwaysInactiveRegardlessOfApiLevel() {
        val config = AppMaterialConfig(blurEnabled = false)
        assertFalse(config.isBlurActive(sdkInt = Build.VERSION_CODES.Q))
        assertFalse(config.isBlurActive(sdkInt = Build.VERSION_CODES.S))
        assertFalse(config.isBlurActive(sdkInt = Build.VERSION_CODES.TIRAMISU))
        assertFalse(config.isBlurActive(sdkInt = 36))
    }

    @Test
    fun blurEnabledRequiresAndroid13OrHigher() {
        val config = AppMaterialConfig(blurEnabled = true)
        assertFalse(config.isBlurActive(sdkInt = Build.VERSION_CODES.Q))
        assertFalse(config.isBlurActive(sdkInt = Build.VERSION_CODES.R))
        assertFalse(config.isBlurActive(sdkInt = Build.VERSION_CODES.S))
        assertFalse(config.isBlurActive(sdkInt = Build.VERSION_CODES.S_V2))
        assertTrue(config.isBlurActive(sdkInt = Build.VERSION_CODES.TIRAMISU))
        assertTrue(config.isBlurActive(sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE))
        assertTrue(config.isBlurActive(sdkInt = 36))
    }

    @Test
    fun defaultConfigHasSafeDefaults() {
        val defaults = AppMaterialConfig()
        assertFalse(defaults.blurEnabled)
        assertTrue(defaults.floatingNavBar)
        assertFalse(defaults.tiltHighlight)
    }

    @Test
    fun floatingNavBarRequiresAdvancedMaterialsEnabledAndApi33() {
        val blurOff = AppMaterialConfig(blurEnabled = false, floatingNavBar = true)
        assertFalse(blurOff.isFloatingNavBarActive(sdkInt = Build.VERSION_CODES.TIRAMISU))
        assertFalse(blurOff.isFloatingNavBarActive(sdkInt = 36))

        val floatingOff = AppMaterialConfig(blurEnabled = true, floatingNavBar = false)
        assertFalse(floatingOff.isFloatingNavBarActive(sdkInt = Build.VERSION_CODES.TIRAMISU))

        val bothOn = AppMaterialConfig(blurEnabled = true, floatingNavBar = true)
        assertFalse(bothOn.isFloatingNavBarActive(sdkInt = Build.VERSION_CODES.S_V2))
        assertTrue(bothOn.isFloatingNavBarActive(sdkInt = Build.VERSION_CODES.TIRAMISU))
        assertTrue(bothOn.isFloatingNavBarActive(sdkInt = 36))
    }
}
