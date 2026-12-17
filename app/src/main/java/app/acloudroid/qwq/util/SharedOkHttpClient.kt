package app.acloudroid.qwq.util

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Process-wide base OkHttpClient.
 *
 * SessionManager's avatar fetcher, ICloudLibraryMetaFetcher and Coil each used to build their own
 * OkHttpClient, which means three separate connection pools and three dispatcher thread pools.
 * Clients derived from this base with newBuilder() share the connection pool and dispatcher while
 * keeping their own timeouts / redirect policy, so there is exactly one pool per process.
 */
object SharedOkHttpClient {
    val base: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
}