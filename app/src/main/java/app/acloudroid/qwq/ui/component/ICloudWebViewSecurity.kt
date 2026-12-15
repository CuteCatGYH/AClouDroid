package app.acloudroid.qwq.ui.component

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.webkit.WebSettings
import app.acloudroid.qwq.util.AppleUrlPolicy
import app.acloudroid.qwq.util.WebNavDecision

private const val TAG = "ICloudWebViewSecurity"

/**
 * Applies uniform file/content/mixed-content hardening to WebViews that display iCloud web
 * sessions or carry session cookies.
 */
@Suppress("DEPRECATION")
@SuppressLint("SetJavaScriptEnabled")
fun WebSettings.applyHardenedICloudDefaults() {
    allowFileAccess = false
    allowContentAccess = false
    allowFileAccessFromFileURLs = false
    allowUniversalAccessFromFileURLs = false
    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
}

/**
 * Enforces HTTPS + Apple/iCloud domain allowlisting for navigation inside session-bearing WebViews.
 * External HTTPS destinations are handed off to the system browser; all non-HTTPS schemes are blocked.
 */
fun handleICloudShouldOverrideUrlLoading(context: Context, uri: Uri?): Boolean {
    val urlStr = uri?.toString()
    return when (AppleUrlPolicy.classifyWebNavigation(urlStr)) {
        WebNavDecision.ALLOW_IN_WEBVIEW -> false
        WebNavDecision.OPEN_EXTERNAL_HTTPS -> {
            if (uri != null) {
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }.onFailure { err ->
                    Log.w(TAG, "Failed opening external URL externally: ${err.message}")
                }
            }
            true
        }
        WebNavDecision.BLOCK -> {
            Log.w(TAG, "Blocked unsafe WebView navigation scheme=${uri?.scheme} host=${AppleUrlPolicy.safeUrlHost(urlStr)}")
            true
        }
    }
}

fun isTrustedInitialICloudWebUrl(url: String): Boolean =
    AppleUrlPolicy.isTrustedAppleHttpsUrl(url)
