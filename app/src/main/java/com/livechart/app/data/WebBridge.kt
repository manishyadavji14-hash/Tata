package com.livechart.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Fallback transport. IRCTC's firewall sometimes rejects non-browser HTTP clients,
 * so this loads the official online-charts page in an invisible WebView and runs
 * `fetch()` from inside it. Requests then look exactly like the IRCTC website's own.
 */
class WebBridge(private val context: Context) {

    private var webView: WebView? = null
    private var ready = CompletableDeferred<Unit>()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<HttpResult>>()

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private suspend fun ensureLoaded() {
        withContext(Dispatchers.Main) {
            if (webView == null) {
                ready = CompletableDeferred()
                val wv = WebView(context)
                wv.settings.javaScriptEnabled = true
                wv.settings.domStorageEnabled = true
                wv.addJavascriptInterface(this@WebBridge, "LivechartBridge")
                wv.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        ready.complete(Unit)
                    }

                    // Stay on irctc.co.in; never navigate anywhere else.
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val host = request?.url?.host ?: return true
                        return !host.endsWith("irctc.co.in")
                    }
                }
                wv.loadUrl("${IrctcClient.BASE}/online-charts/")
                webView = wv
            }
        }
        withTimeout(45_000) { ready.await() }
    }

    @JavascriptInterface
    fun onResult(id: String, status: Int, body: String) {
        pending.remove(id)?.complete(HttpResult(status, body))
    }

    suspend fun fetch(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult {
        ensureLoaded()
        val id = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<HttpResult>()
        pending[id] = deferred
        val headerJson = JSONObject(headers as Map<*, *>).toString()
        val bodyJs = if (body == null) "undefined" else JSONObject.quote(body)
        val script = """
            (function(){
              fetch(${JSONObject.quote(url)}, {method:${JSONObject.quote(method)}, headers:$headerJson, body:$bodyJs, credentials:'include'})
                .then(function(r){ return r.text().then(function(t){ LivechartBridge.onResult(${JSONObject.quote(id)}, r.status, t); }); })
                .catch(function(e){ LivechartBridge.onResult(${JSONObject.quote(id)}, -1, String(e)); });
            })();
        """.trimIndent()
        withContext(Dispatchers.Main) { webView?.evaluateJavascript(script, null) }
        return try {
            withTimeout(45_000) { deferred.await() }
        } finally {
            pending.remove(id)
        }
    }
}

data class HttpResult(val status: Int, val body: String)
