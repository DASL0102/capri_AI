package com.agenteia.assistant.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.agenteia.assistant.data.AvatarState

/**
 * Hardware-accelerated transparent WebView hosting the offline 3D Capri GLB avatar (Three.js).
 * Served locally from assets/avatar/ via https://capri.local/ with zero network dependency.
 */
object Capri3DWebViewFactory {

    @SuppressLint("SetJavaScriptEnabled")
    fun create(context: Context, mode: String): WebView {
        val appCtx = context.applicationContext
        return WebView(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                cacheMode = WebSettings.LOAD_DEFAULT
                mediaPlaybackRequiresUserGesture = false
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val uri = request?.url ?: return super.shouldInterceptRequest(view, request)
                    return interceptLocalAsset(appCtx, uri) ?: super.shouldInterceptRequest(view, request)
                }
            }

            loadUrl("https://capri.local/capri_scene.html?mode=$mode")
        }
    }

    fun pushState(webView: WebView?, state: AvatarState, energy: Float) {
        if (webView == null) return
        val clamped = energy.coerceIn(0f, 1f)
        val js = "window.setCapriState && window.setCapriState('${state.name}', $clamped);"
        webView.evaluateJavascript(js, null)
    }

    fun triggerGlitch(webView: WebView?, intensity: Float = 1.1f) {
        if (webView == null) return
        val js = "window.triggerGlitch && window.triggerGlitch($intensity);"
        webView.evaluateJavascript(js, null)
    }

    fun setAction(webView: WebView?, action: String) {
        if (webView == null) return
        val js = "window.setCapriAction && window.setCapriAction('$action');"
        webView.evaluateJavascript(js, null)
    }

    private fun interceptLocalAsset(context: Context, uri: Uri): WebResourceResponse? {
        if (uri.host != "capri.local") return null
        val path = uri.path?.trimStart('/').orEmpty()
        if (path.isEmpty() || path.contains("..")) return null

        val mime = when {
            path.endsWith(".html") -> "text/html"
            path.endsWith(".js") -> "application/javascript"
            path.endsWith(".glb") -> "model/gltf-binary"
            path.endsWith(".png") -> "image/png"
            path.endsWith(".jpg") || path.endsWith(".jpeg") -> "image/jpeg"
            else -> "application/octet-stream"
        }

        return runCatching {
            val stream = context.assets.open("avatar/$path")
            val headers = mapOf(
                "Access-Control-Allow-Origin" to "*",
                "Cache-Control" to "no-cache"
            )
            WebResourceResponse(mime, if (mime.startsWith("text/") || mime.contains("javascript")) "UTF-8" else null, 200, "OK", headers, stream)
        }.getOrNull()
    }
}
