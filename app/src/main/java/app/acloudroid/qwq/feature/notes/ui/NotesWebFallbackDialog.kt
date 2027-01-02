package app.acloudroid.qwq.feature.notes.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.acloudroid.qwq.R
import app.acloudroid.qwq.di.appContainer
import app.acloudroid.qwq.ui.component.applyHardenedICloudDefaults
import app.acloudroid.qwq.ui.component.handleICloudShouldOverrideUrlLoading
import app.acloudroid.qwq.ui.component.isTrustedInitialICloudWebUrl
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppLinearProgressIndicator
import app.acloudroid.qwq.ui.design.AppSmallTopBar
import app.acloudroid.qwq.ui.theme.UiStyle
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.material3.MaterialTheme

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun NotesWebFallbackDialog(
    isChinaMainland: Boolean,
    subtitle: String = "",
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val uiStyle = LocalUiStyle.current
    val targetUrl = remember(isChinaMainland) {
        val domain = if (isChinaMainland) "www.icloud.com.cn" else "www.icloud.com"
        "https://$domain/notes/"
    }

    var loadingProgress by remember { mutableFloatStateOf(0f) }
    var isLoading by remember { mutableStateOf(true) }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
        )
    ) {
        val bgColor = if (uiStyle == UiStyle.MIUIX) {
            MiuixTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.background
        }
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            color = bgColor,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                AppSmallTopBar(
                    title = stringResource(R.string.notes_web_title),
                    subtitle = subtitle.ifBlank { stringResource(R.string.notes_web_subtitle_readonly_hint) },
                    navigationIcon = {
                        AppIconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.action_close),
                            )
                        }
                    },
                    actions = {
                        AppIconButton(
                            onClick = { webViewInstance?.reload() },
                            tooltip = stringResource(R.string.drive_iwork_refresh)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.drive_iwork_refresh),
                            )
                        }
                        AppIconButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { context.startActivity(intent) }
                            },
                            tooltip = stringResource(R.string.drive_iwork_open_ext)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = stringResource(R.string.drive_iwork_open_ext),
                            )
                        }
                    }
                )

                AnimatedVisibility(visible = isLoading) {
                    AppLinearProgressIndicator(
                        progress = loadingProgress.takeIf { it > 0.05f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                setSupportZoom(true)
                                builtInZoomControls = true
                                displayZoomControls = false
                                applyHardenedICloudDefaults()
                                userAgentString = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
                            }

                            val cookieManager = CookieManager.getInstance()
                            cookieManager.setAcceptCookie(true)
                            cookieManager.setAcceptThirdPartyCookies(this, true)
                            ctx.appContainer().sessionManager.syncCookiesToWebView(
                                isChinaOverride = isChinaMainland,
                                webView = this
                            )

                            val desktopJsOverride = """
                                (function() {
                                    try {
                                        var desktopUA = 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';
                                        Object.defineProperty(navigator, 'userAgent', { get: function() { return desktopUA; } });
                                        Object.defineProperty(navigator, 'platform', { get: function() { return 'MacIntel'; } });
                                        Object.defineProperty(navigator, 'maxTouchPoints', { get: function() { return 0; } });
                                    } catch (e) {}
                                })();
                            """.trimIndent()

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    loadingProgress = newProgress / 100f
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    return handleICloudShouldOverrideUrlLoading(ctx, request?.url)
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    isLoading = true
                                    view?.evaluateJavascript(desktopJsOverride, null)
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    isLoading = false
                                    view?.evaluateJavascript(desktopJsOverride, null)
                                    runCatching {
                                        ctx.appContainer().sessionManager.trySyncFreshCookiesFromWeb()
                                    }
                                }
                            }

                            val extraHeaders = mapOf(
                                "Sec-CH-UA-Mobile" to "?0",
                                "Sec-CH-UA-Platform" to "\"macOS\"",
                                "Sec-CH-UA" to "\"Chromium\";v=\"131\", \"Not_A Brand\";v=\"24\", \"Google Chrome\";v=\"131\""
                            )

                            webViewInstance = this
                            if (isTrustedInitialICloudWebUrl(targetUrl)) {
                                loadUrl(targetUrl, extraHeaders)
                            }
                        }
                    },
                    update = { view ->
                        webViewInstance = view
                    },
                    onRelease = { view ->
                        view.stopLoading()
                        view.destroy()
                        if (webViewInstance === view) {
                            webViewInstance = null
                        }
                    }
                )
            }
        }
    }
}
