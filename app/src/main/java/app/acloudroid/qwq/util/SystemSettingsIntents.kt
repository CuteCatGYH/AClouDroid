package app.acloudroid.qwq.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import app.acloudroid.qwq.BuildConfig

/**
 * Channel-aware helper for launching system battery optimization settings.
 *
 * - GitHub / F-Droid builds declare `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` and may invoke the
 *   direct exemption prompt (`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`).
 * - Google Play builds omit that restricted permission and instead direct the user to the standard
 *   system battery optimization settings page (falling back to App Details if OEM settings reject
 *   the intent).
 */
object SystemSettingsIntents {

    fun openBatteryOptimizationSettings(
        context: Context,
        requestDirectExemption: Boolean = true
    ): Boolean {
        val candidates = buildList {
            if (requestDirectExemption && BuildConfig.ENABLE_BATTERY_OPTIMIZATION_EXEMPTION) {
                add(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                )
            }
            add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            add(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
            )
        }

        for (intent in candidates) {
            val launched = runCatching {
                context.startActivity(intent)
            }.isSuccess
            if (launched) return true
        }
        return false
    }
}
