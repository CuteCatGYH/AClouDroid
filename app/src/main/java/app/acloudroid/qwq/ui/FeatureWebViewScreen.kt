package app.acloudroid.qwq.ui

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import app.acloudroid.qwq.BuildConfig
import app.acloudroid.qwq.di.appContainer
import app.acloudroid.qwq.ui.component.applyHardenedICloudDefaults
import app.acloudroid.qwq.ui.component.handleICloudShouldOverrideUrlLoading
import app.acloudroid.qwq.ui.component.isTrustedInitialICloudWebUrl

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun FeatureWebViewScreen(
    url: String,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    AndroidView(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(bottom = contentPadding.calculateBottomPadding()),
        factory = { context ->
            val sessionManager = context.appContainer().sessionManager

            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    applyHardenedICloudDefaults()
                    userAgentString = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
                }

                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        sessionManager.trySyncFreshCookiesFromWeb()

                        if (BuildConfig.DEBUG) {
                            val diagJs = """
                                (function () {
                                  try {
                                    var res = [];
                                    var imgs = document.querySelectorAll('img');
                                    for (var i = 0; i < imgs.length; i++) {
                                      var p = imgs[i].parentElement ? (imgs[i].parentElement.className || imgs[i].parentElement.tagName) : '';
                                      res.push({i: i, src: imgs[i].src, alt: imgs[i].alt, cls: imgs[i].className, p: p, w: imgs[i].width, h: imgs[i].height});
                                    }
                                    var els = document.querySelectorAll('*');
                                    for (var j = 0; j < els.length; j++) {
                                      var st = window.getComputedStyle(els[j]);
                                      if (st && st.backgroundImage && st.backgroundImage !== 'none' && st.backgroundImage.includes('url(')) {
                                        res.push({bg: st.backgroundImage, tag: els[j].tagName, cls: els[j].className});
                                      }
                                    }
                                    return JSON.stringify(res);
                                  } catch (e) { return e.toString(); }
                                })()
                            """.trimIndent()

                            view?.postDelayed({
                                view.evaluateJavascript(diagJs) { raw ->
                                    android.util.Log.d("DOM_DIAGNOSTIC", "DOM_DIAGNOSTIC=$raw")
                                }
                            }, 3000L)
                        }
                    }

                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        if (handleICloudShouldOverrideUrlLoading(context, request?.url)) {
                            return true
                        }
                        sessionManager.trySyncFreshCookiesFromWeb()
                        return false
                    }
                }
                webChromeClient = WebChromeClient()

                val cookieManager = CookieManager.getInstance()
                cookieManager.setAcceptCookie(true)
                cookieManager.setAcceptThirdPartyCookies(this, true)
                sessionManager.syncCookiesToWebView(webView = this)

                if (isTrustedInitialICloudWebUrl(url)) {
                    loadUrl(url)
                }
            }
        },
        update = { webView ->
            // Prevent reloading the same URL when recomposing
            if (isTrustedInitialICloudWebUrl(url) && webView.url != url && webView.originalUrl != url) {
                webView.context.appContainer().sessionManager.syncCookiesToWebView(webView = webView)
                webView.loadUrl(url)
            }
        },
        onRelease = { webView ->
            webView.stopLoading()
            webView.destroy()
        }
    )
}
