package com.example.data.genius

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.coroutines.resume

private const val TAG = "GeniusWebFetcher"

class GeniusWebFetcher(private val context: Context) {
    private val mutex = Mutex()

    fun getCookiesForGenius(): String? {
        return try {
            CookieManager.getInstance().getCookie("https://genius.com")
        } catch (e: Exception) {
            null
        }
    }

    fun getDefaultUserAgent(): String {
        return try {
            WebSettings.getDefaultUserAgent(context)
        } catch (e: Exception) {
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }
    }

    suspend fun fetchSearchJsonViaWebView(url: String): WebFetchResult =
        fetchViaWebView(url = url, mode = FetchMode.JSON_TEXT)

    suspend fun fetchLyricsViaWebView(url: String): WebFetchResult =
        fetchViaWebView(url = url, mode = FetchMode.LYRICS_DOM)

    private enum class FetchMode {
        JSON_TEXT,
        LYRICS_DOM
    }

    sealed interface WebFetchResult {
        data class Success(val payload: String) : WebFetchResult
        data class CloudflareChallenge(val url: String) : WebFetchResult
        data class Error(val message: String) : WebFetchResult
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun fetchViaWebView(
        url: String,
        mode: FetchMode
    ): WebFetchResult = mutex.withLock {
        withContext(Dispatchers.Main) {
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)

            val webView = WebView(context.applicationContext)
            try {
                cookieManager.setAcceptThirdPartyCookies(webView, true)
                webView.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    loadsImagesAutomatically = false
                    blockNetworkImage = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                }

                val pageLoaded = loadUrlAndWaitForFinish(webView, url)
                if (!pageLoaded) {
                    return@withContext WebFetchResult.Error("Timed out loading Genius in WebView.")
                }

                // Poll briefly in case Cloudflare runs an automatic JS challenge redirect
                repeat(12) { attempt ->
                    val statusJson = evaluateJs(
                        webView,
                        """
                        (function() {
                            var title = document.title || '';
                            var bodyText = document.body ? (document.body.innerText || '') : '';
                            var html = document.documentElement ? document.documentElement.innerHTML : '';
                            var isCf = title.indexOf('Just a moment') !== -1 ||
                                html.indexOf('cloudflare_content') !== -1 ||
                                html.indexOf('cf-turnstile') !== -1 ||
                                html.indexOf('recaptcha_widget') !== -1 ||
                                !!document.querySelector('#challenge-form');
                            return JSON.stringify({ isCf: isCf, ready: document.readyState, len: bodyText.length });
                        })();
                        """.trimIndent()
                    )
                    val isCf = parseBooleanFlag(statusJson, "isCf")
                    if (!isCf) {
                        cookieManager.flush()
                        val payload = when (mode) {
                            FetchMode.JSON_TEXT -> extractJsonBody(webView)
                            FetchMode.LYRICS_DOM -> extractLyricsDom(webView)
                        }
                        if (payload.isNotBlank()) {
                            return@withContext WebFetchResult.Success(payload)
                        }
                        // If DOM isn't populated yet on first check, wait briefly
                        if (attempt >= 3) {
                            return@withContext WebFetchResult.Error(
                                if (mode == FetchMode.JSON_TEXT) {
                                    "Genius returned an empty search response."
                                } else {
                                    "No lyrics containers found on this Genius page."
                                }
                            )
                        }
                    }
                    delay(500L)
                }

                WebFetchResult.CloudflareChallenge(url)
            } catch (e: Exception) {
                Log.e(TAG, "WebView fetch failed for $url", e)
                WebFetchResult.Error(e.localizedMessage ?: "WebView error loading Genius.")
            } finally {
                try {
                    webView.stopLoading()
                    webView.destroy()
                } catch (_: Exception) {
                }
            }
        }
    }

    private suspend fun loadUrlAndWaitForFinish(webView: WebView, url: String): Boolean {
        val result = withTimeoutOrNull(15_000L) {
            suspendCancellableCoroutine<Boolean> { cont ->
                var resumed = false
                webView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                        if (!resumed && cont.isActive) {
                            resumed = true
                            cont.resume(true)
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true && !resumed && cont.isActive) {
                            resumed = true
                            cont.resume(false)
                        }
                    }
                }
                webView.loadUrl(url)
            }
        }
        return result == true
    }

    private suspend fun extractJsonBody(webView: WebView): String {
        val raw = evaluateJs(
            webView,
            """
            (function() {
                var pre = document.querySelector('pre');
                if (pre && pre.innerText) return pre.innerText;
                return document.body ? (document.body.innerText || '') : '';
            })();
            """.trimIndent()
        )
        return decodeJsString(raw)
    }

    private suspend fun extractLyricsDom(webView: WebView): String {
        val raw = evaluateJs(
            webView,
            """
            (function() {
                var containers = document.querySelectorAll('div[data-lyrics-container="true"]');
                if (!containers || containers.length === 0) return '';
                var parts = [];
                containers.forEach(function(container) {
                    var clone = container.cloneNode(true);
                    clone.querySelectorAll('[data-exclude-from-selection="true"]').forEach(function(el) {
                        el.remove();
                    });
                    clone.querySelectorAll('br').forEach(function(br) {
                        br.replaceWith('\n');
                    });
                    var text = (clone.innerText || clone.textContent || '').trim();
                    if (text) parts.push(text);
                });
                return parts.join('\n\n').trim();
            })();
            """.trimIndent()
        )
        return decodeJsString(raw)
    }

    private suspend fun evaluateJs(webView: WebView, script: String): String {
        return withTimeoutOrNull(4_000L) {
            suspendCancellableCoroutine { cont ->
                webView.evaluateJavascript(script) { value ->
                    if (cont.isActive) {
                        cont.resume(value ?: "")
                    }
                }
            }
        } ?: ""
    }

    private fun decodeJsString(jsResult: String): String {
        if (jsResult.isBlank() || jsResult == "null") return ""
        return try {
            JSONObject("{\"v\":$jsResult}").optString("v", "")
        } catch (_: Exception) {
            jsResult.removeSurrounding("\"").replace("\\n", "\n")
        }
    }

    private fun parseBooleanFlag(jsResult: String, key: String): Boolean {
        val decoded = decodeJsString(jsResult)
        if (!decoded.startsWith("{")) return false
        return try {
            JSONObject(decoded).optBoolean(key, false)
        } catch (_: Exception) {
            false
        }
    }
}
