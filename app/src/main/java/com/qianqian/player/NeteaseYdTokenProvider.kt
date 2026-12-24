package com.qianqian.player

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class NeteaseYdSnapshot(val token: String, val deviceCookies: Map<String, String>)

/**
 * Obtains NetEase's short-lived Yidun login checkToken from the official music.163.com
 * fingerprint page. The hidden WebView is destroyed after each attempt; credentials are
 * never read from or written to this WebView.
 */
object NeteaseYdTokenProvider {
    private const val HOME = "https://music.163.com/"
    private const val PRODUCT_NUMBER = "YD00000558929251"
    private const val LOGIN_BUSINESS_ID = "0b0cdd23ed1144a0b78de049edc09824"
    private const val BRIDGE_NAME = "QianqianYdBridge"

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    suspend fun getLoginSnapshot(context: Context): NeteaseYdSnapshot = withContext(Dispatchers.Main) {
        val tokenResult = CompletableDeferred<String>()
        val webView = WebView(context)
        var requested = false
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.userAgentString =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36 Edg/149.0.0.0"
        webView.webChromeClient = WebChromeClient()
        webView.addJavascriptInterface(object {
            @JavascriptInterface
            fun onToken(value: String?) {
                tokenResult.complete(value.orEmpty())
            }
        }, BRIDGE_NAME)
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                if (requested || view == null) return
                requested = true
                view.evaluateJavascript(
                    """
                    (function() {
                      function requestToken() {
                        try {
                          if (typeof initWatchman !== 'function') {
                            if (window.__qianqianWatchmanLoading) return;
                            window.__qianqianWatchmanLoading = true;
                            var script = document.createElement('script');
                            script.src = 'https://acstatic-dun.126.net/tool.min.js';
                            script.onload = function() { requestToken(); };
                            script.onerror = function() { window.QianqianYdBridge.onToken(''); };
                            document.head.appendChild(script);
                            return;
                          }
                          initWatchman({
                            productNumber: '$PRODUCT_NUMBER',
                            onload: function(instance) {
                              try {
                                instance.getToken('$LOGIN_BUSINESS_ID', function(token) {
                                  window.QianqianYdBridge.onToken(token || '');
                                });
                              } catch (error) {
                                window.QianqianYdBridge.onToken('');
                              }
                            }
                          });
                        } catch (error) {
                          window.QianqianYdBridge.onToken('');
                        }
                      }
                      requestToken();
                    })();
                    """.trimIndent(),
                    null
                )
            }
        }
        try {
            webView.loadUrl(HOME)
            val token = withTimeoutOrNull(15000L) { tokenResult.await() }.orEmpty()
            CookieManager.getInstance().flush()
            val raw = CookieManager.getInstance().getCookie(HOME).orEmpty()
            val cookies = linkedMapOf<String, String>()
            raw.split(';').map(String::trim).filter { it.contains('=') }.forEach { pair ->
                val index = pair.indexOf('=')
                if (index > 0) {
                    val name = pair.substring(0, index)
                    if (!name.startsWith("MUSIC_") && name != "__csrf" && name != "__remember_me") {
                        cookies[name] = pair.substring(index + 1)
                    }
                }
            }
            NeteaseYdSnapshot(token, cookies)
        } finally {
            runCatching {
                webView.removeJavascriptInterface(BRIDGE_NAME)
                webView.stopLoading()
                webView.webChromeClient = null
                webView.webViewClient = WebViewClient()
                webView.loadUrl("about:blank")
                webView.destroy()
            }
        }
    }
}
