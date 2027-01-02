package app.acloudroid.qwq.feature.drive.ui

import app.acloudroid.qwq.R
import app.acloudroid.qwq.ui.design.AppActionTooltip
import app.acloudroid.qwq.di.appContainer
import app.acloudroid.qwq.ui.component.applyHardenedICloudDefaults
import app.acloudroid.qwq.ui.component.handleICloudShouldOverrideUrlLoading
import app.acloudroid.qwq.ui.component.isTrustedInitialICloudWebUrl
import androidx.compose.ui.res.stringResource

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.acloudroid.qwq.feature.drive.data.db.DriveItemEntity

/**
 * Maps item type/extension (and optional server `shortGUID`) to the direct web iCloud iWork
 * document editor URL (`https://www.icloud.com[.cn]/<suite>/<shortGUID>#<title>`), falling back
 * to the suite home list when `shortGuid` is unavailable.
 */
fun resolveIWorkSuiteUrl(
    item: DriveItemEntity,
    isChinaMainland: Boolean = false,
    shortGuid: String? = null
): String {
    val domain = if (isChinaMainland) "www.icloud.com.cn" else "www.icloud.com"
    val ext = item.extension?.lowercase()?.trim() ?: ""
    val name = item.name.lowercase()

    val suite = when {
        ext == "pages" || name.contains("pages") -> "pages"
        ext == "numbers" || name.contains("numbers") -> "numbers"
        ext == "key" || ext == "keynote" || name.contains("keynote") -> "keynote"
        else -> null
    } ?: return "https://$domain/iclouddrive/"

    val guid = shortGuid?.trim().orEmpty()
    if (guid.isNotBlank()) {
        val baseName = item.name.trim().removeSuffix(".$ext").ifBlank { item.name.trim() }
        val fragment = android.net.Uri.encode(baseName.replace(' ', '_'))
        return if (fragment.isNotBlank()) {
            "https://$domain/$suite/$guid#$fragment"
        } else {
            "https://$domain/$suite/$guid"
        }
    }
    return "https://$domain/$suite/"
}

@androidx.compose.runtime.Composable
fun resolveIWorkSuiteTitle(item: DriveItemEntity): String {
    val ext = item.extension?.lowercase()?.trim() ?: ""
    val name = item.name.lowercase()

    return when {
        ext == "pages" || name.contains("pages") -> "iCloud Pages"
        ext == "numbers" || name.contains("numbers") -> "iCloud Numbers"
        ext == "key" || ext == "keynote" || name.contains("keynote") -> "iCloud Keynote"
        else -> stringResource(R.string.drive_iwork_fallback_title)
    }
}

/**
 * In-app Web Dialog loading iCloud iWork Web editor/viewer (Pages, Numbers, Keynote) with authenticated cookies.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DriveIWorkWebDialog(
    item: DriveItemEntity,
    isChinaMainland: Boolean = false,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val repository = remember(context) { context.appContainer().driveRepository }
    val title = resolveIWorkSuiteTitle(item)

    var resolvedTargetUrl by remember(item.drivewsid, isChinaMainland) { mutableStateOf<String?>(null) }
    var loadingProgress by remember { mutableFloatStateOf(0f) }
    var isLoading by remember { mutableStateOf(true) }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(item.drivewsid, isChinaMainland) {
        isLoading = true
        val shortGuid = repository.resolveIWorkShortGuid(item.drivewsid)
        resolvedTargetUrl = resolveIWorkSuiteUrl(item, isChinaMainland, shortGuid)
    }

    val externalUrl = resolvedTargetUrl ?: resolveIWorkSuiteUrl(item, isChinaMainland)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Header Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    AppActionTooltip(label = stringResource(R.string.drive_iwork_refresh)) {
                        IconButton(onClick = { webViewInstance?.reload() }) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.drive_iwork_refresh),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AppActionTooltip(label = stringResource(R.string.drive_iwork_open_ext)) {
                        IconButton(
                            onClick = {
                                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(externalUrl)).apply {
                                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { context.startActivity(intent) }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.OpenInNew,
                                contentDescription = stringResource(R.string.drive_iwork_open_ext),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Progress Bar
                AnimatedVisibility(visible = isLoading) {
                    app.acloudroid.qwq.ui.design.AppLinearProgressIndicator(
                        progress = loadingProgress,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // WebView Container
                Box(modifier = Modifier.weight(1f)) {
                    val urlToLoad = resolvedTargetUrl
                    if (urlToLoad != null) {
                        AndroidView(
                            factory = { context ->
                                WebView(context).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )

                                    // Use a Windows Desktop Chrome UA rather than Macintosh: Apple's
                                    // iCloud iWork shell detects iPadOS by checking
                                    // `Macintosh && navigator.maxTouchPoints > 1`, which triggers on
                                    // Android tablets/phones because Chromium WebView exposes touch
                                    // points before page JS overrides run. Windows desktops routinely
                                    // have touchscreens, so CloudOS treats it as a real desktop browser.
                                    val desktopUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

                                    settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = true
                                        databaseEnabled = true
                                        useWideViewPort = true
                                        loadWithOverviewMode = true
                                        textZoom = 100
                                        setSupportZoom(true)
                                        builtInZoomControls = true
                                        displayZoomControls = false
                                        javaScriptCanOpenWindowsAutomatically = true
                                        setSupportMultipleWindows(false)
                                        applyHardenedICloudDefaults()
                                        userAgentString = desktopUa
                                    }

                                    val cookieManager = CookieManager.getInstance()
                                    cookieManager.setAcceptCookie(true)
                                    cookieManager.setAcceptThirdPartyCookies(this, true)
                                    context.appContainer().sessionManager.syncCookiesToWebView(webView = this)

                                    val desktopJsOverride = """
                                        (function() {
                                            try {
                                                var desktopUA = '$desktopUa';
                                                Object.defineProperty(navigator, 'userAgent', { get: function() { return desktopUA; }, configurable: true });
                                                Object.defineProperty(navigator, 'platform', { get: function() { return 'Win32'; }, configurable: true });
                                                Object.defineProperty(navigator, 'maxTouchPoints', { get: function() { return 0; }, configurable: true });
                                                Object.defineProperty(navigator, 'vendor', { get: function() { return 'Google Inc.'; }, configurable: true });
                                                if (navigator.userAgentData) {
                                                    var fakeUAData = {
                                                        brands: [
                                                            { brand: 'Google Chrome', version: '131' },
                                                            { brand: 'Chromium', version: '131' },
                                                            { brand: 'Not_A Brand', version: '24' }
                                                        ],
                                                        mobile: false,
                                                        platform: 'Windows',
                                                        getHighEntropyValues: function() {
                                                            return Promise.resolve({
                                                                architecture: 'x86',
                                                                bitness: '64',
                                                                mobile: false,
                                                                model: '',
                                                                platform: 'Windows',
                                                                platformVersion: '15.0.0',
                                                                uaFullVersion: '131.0.0.0',
                                                                fullVersionList: this.brands
                                                            });
                                                        },
                                                        toJSON: function() {
                                                            return { brands: this.brands, mobile: false, platform: 'Windows' };
                                                        }
                                                    };
                                                    Object.defineProperty(navigator, 'userAgentData', { get: function() { return fakeUAData; }, configurable: true });
                                                }
                                            } catch (e) {}
                                        })();
                                    """.trimIndent()

                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                            loadingProgress = newProgress / 100f
                                        }
                                    }

                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean {
                                            return handleICloudShouldOverrideUrlLoading(context, request?.url)
                                        }

                                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                            isLoading = true
                                            view?.evaluateJavascript(desktopJsOverride, null)
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            isLoading = false
                                            view?.evaluateJavascript(desktopJsOverride, null)
                                            try {
                                                context.appContainer().sessionManager.trySyncFreshCookiesFromWeb()
                                            } catch (_: Exception) { }
                                        }
                                    }

                                    webViewInstance = this
                                    if (isTrustedInitialICloudWebUrl(urlToLoad)) {
                                        loadUrl(urlToLoad)
                                    }
                                }
                            },
                            update = { view ->
                                webViewInstance = view
                            },
                            onRelease = { view ->
                                view.stopLoading()
                                view.destroy()
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}
