package app.acloudroid.qwq.provider

/**
 * Google Play build stub for [ShizukuMediaHelper].
 *
 * Play builds exclude `rikka.shizuku` dependencies and shell-privilege activation completely while
 * keeping [ICloudMediaProvider] registered for official Google Cloud Media Provider allowlisting.
 */
object ShizukuMediaHelper {

    private val packageName: String
        get() = app.acloudroid.qwq.BuildConfig.APPLICATION_ID

    val providerAuthority: String
        get() = "$packageName.cloudmedia"

    val adbCommand: String
        get() = ""

    fun isShizukuAvailable(): Boolean = false

    fun hasShizukuPermission(): Boolean = false

    fun requestShizukuPermission(requestCode: Int = 1001) = Unit

    fun observeState(
        permissionRequestCode: Int = 1001,
        onStateChanged: (isRunning: Boolean, hasPermission: Boolean) -> Unit
    ): () -> Unit = {}

    suspend fun executeActivation(): Result<String> =
        Result.failure(UnsupportedOperationException("Shizuku is disabled in Google Play builds"))
}
