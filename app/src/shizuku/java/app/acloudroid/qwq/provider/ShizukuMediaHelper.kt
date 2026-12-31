package app.acloudroid.qwq.provider

import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Helper to interact with Shizuku for registering AClouDroid as an allowed CloudMediaProvider
 * on GitHub and F-Droid builds.
 */
object ShizukuMediaHelper {

    /**
     * 当前变体的包名。debug 变体是 `app.acloudroid.qwq.debug`。
     *
     * 绝不能写死 `app.acloudroid.qwq` —— 那会让 debug 包去激活**正式版**的白名单，
     * 而 debug 自己的 CloudMediaProvider 依旧不可见。
     */
    private val packageName: String
        get() = app.acloudroid.qwq.BuildConfig.APPLICATION_ID

    /** 当前变体的 CloudMediaProvider authority，与 Manifest 中的 `${applicationId}.cloudmedia` 对应。 */
    val providerAuthority: String
        get() = "$packageName.cloudmedia"

    /** 供「手动 ADB 激活」面板展示的命令，随变体动态生成。 */
    val adbCommand: String
        get() = "adb shell \"device_config set_sync_disabled_for_tests persistent && " +
            "device_config override mediaprovider allowed_cloud_providers $packageName,com.google.android.apps.photos && " +
            "device_config override storage_native_boot allowed_cloud_providers $packageName,com.google.android.apps.photos && " +
            "content call --uri content://media/ --method set_cloud_provider --extra cloud_provider:s:$providerAuthority\""

    fun isShizukuAvailable(): Boolean {
        return try {
            Shizuku.pingBinder()
        } catch (e: Throwable) {
            false
        }
    }

    fun hasShizukuPermission(): Boolean {
        return try {
            if (!isShizukuAvailable()) return false
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (e: Throwable) {
            false
        }
    }

    fun requestShizukuPermission(requestCode: Int = 1001) {
        try {
            if (isShizukuAvailable()) {
                Shizuku.requestPermission(requestCode)
            }
        } catch (e: Throwable) {
            // Ignored
        }
    }

    /**
     * Observes Shizuku binder and permission state updates without leaking `rikka.shizuku` types
     * into shared UI code. Returns a cleanup lambda to unregister both listeners.
     */
    fun observeState(
        permissionRequestCode: Int = 1001,
        onStateChanged: (isRunning: Boolean, hasPermission: Boolean) -> Unit
    ): () -> Unit {
        val binderListener = Shizuku.OnBinderReceivedListener {
            onStateChanged(isShizukuAvailable(), hasShizukuPermission())
        }
        val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == permissionRequestCode) {
                onStateChanged(
                    isShizukuAvailable(),
                    grantResult == PackageManager.PERMISSION_GRANTED
                )
            }
        }
        try {
            Shizuku.addBinderReceivedListener(binderListener)
            Shizuku.addRequestPermissionResultListener(permissionListener)
        } catch (_: Throwable) {
            // Ignored
        }
        return {
            try {
                Shizuku.removeBinderReceivedListener(binderListener)
                Shizuku.removeRequestPermissionResultListener(permissionListener)
            } catch (_: Throwable) {
                // Ignored
            }
        }
    }

    suspend fun executeActivation(): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (!isShizukuAvailable()) {
                return@withContext Result.failure(IllegalStateException("Shizuku 服务未运行"))
            }
            if (!hasShizukuPermission()) {
                return@withContext Result.failure(IllegalStateException("未授予 Shizuku 权限"))
            }

            // In dev.rikka.shizuku:api 13.x, newProcess is private static
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            method.isAccessible = true

            val shellCmd = arrayOf(
                "sh",
                "-c",
                "device_config set_sync_disabled_for_tests persistent && " +
                "device_config override mediaprovider allowed_cloud_providers $packageName,com.google.android.apps.photos && " +
                "device_config override storage_native_boot allowed_cloud_providers $packageName,com.google.android.apps.photos && " +
                "content call --uri content://media/ --method set_cloud_provider --extra cloud_provider:s:$providerAuthority"
            )

            val process = method.invoke(null, shellCmd, null, null) as Process
            val (output, errOutput, exitCode) = coroutineScope {
                val stderrDeferred = async(Dispatchers.IO) {
                    BufferedReader(InputStreamReader(process.errorStream)).use { errReader ->
                        errReader.readText()
                    }
                }
                val stdout = BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    reader.readText()
                }
                val stderr = stderrDeferred.await()
                val code = process.waitFor()
                Triple(stdout, stderr, code)
            }

            if (exitCode == 0) {
                Result.success("激活成功！系统云端媒体已绑定 AClouDroid。")
            } else {
                val combined = listOf(output.trim(), errOutput.trim()).filter { it.isNotEmpty() }.joinToString("\n")
                Result.failure(RuntimeException("执行失败 (exitCode=$exitCode): $combined"))
            }
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }
}
