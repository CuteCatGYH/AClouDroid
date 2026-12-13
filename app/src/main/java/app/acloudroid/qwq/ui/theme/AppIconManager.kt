package app.acloudroid.qwq.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import app.acloudroid.qwq.MainActivity

/**
 * Switches between the default Morandi Rose Pink launcher alias and the Android 12+ dynamic
 * Monet background launcher alias (`ic_launcher_monet`), allowing the app icon background to
 * follow the system wallpaper's Monet palette even when monochrome themed icons are turned off.
 */
object AppIconManager {

    private const val TAG = "AppIconManager"
    private const val ALIAS_DEFAULT_SUFFIX = "AliasDefault"
    private const val ALIAS_MONET_SUFFIX = "AliasMonet"

    private fun defaultAlias(context: Context): ComponentName =
        ComponentName(context.packageName, "${MainActivity::class.java.name}$ALIAS_DEFAULT_SUFFIX")

    private fun monetAlias(context: Context): ComponentName =
        ComponentName(context.packageName, "${MainActivity::class.java.name}$ALIAS_MONET_SUFFIX")

    /**
     * Enables the requested launcher alias first, then disables the inactive one with
     * [PackageManager.DONT_KILL_APP] so the launcher icon updates smoothly without killing the app.
     */
    fun applyDynamicIconBackground(context: Context, enabled: Boolean) {
        val useMonet = enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val pm = context.packageManager
        val toEnable = if (useMonet) monetAlias(context) else defaultAlias(context)
        val toDisable = if (useMonet) defaultAlias(context) else monetAlias(context)

        try {
            if (pm.getComponentEnabledSetting(toEnable) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                pm.setComponentEnabledSetting(
                    toEnable,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
            if (pm.getComponentEnabledSetting(toDisable) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                pm.setComponentEnabledSetting(
                    toDisable,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
            Log.i(TAG, "Switched launcher icon alias (dynamicMonet=$useMonet)")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to switch launcher icon alias: ${e.message}")
        }
    }
}
