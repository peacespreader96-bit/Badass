package com.akhm.badass

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.Locale

object Web {
    const val HOME_URL = "https://venice.ai/chat/agent"

    private val AUTHORITY_REGEX = Regex("^[A-Za-z0-9.-]+(:[0-9]{1,5})?$")
    private val HOST_REGEX = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*$")

    interface Callbacks {
        fun onMainFrameError()
        fun onMainFrameLoaded(url: String)
        fun onNavigationStateChanged(canGoBack: Boolean)
        fun onRenderProcessGone(deadView: WebView)
        fun onShowFileChooser(
            filePathCallback: ValueCallback<Array<Uri>>,
            params: WebChromeClient.FileChooserParams
        ): Boolean
    }

    @Volatile
    private var serviceWorkerConfigured = false

    fun isAllowedMainFrame(uri: Uri?): Boolean {
        if (uri == null) return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        if (scheme != "https") return false
        if (uri.userInfo != null) return false

        val rawAuthority = uri.encodedAuthority ?: return false
        if (!AUTHORITY_REGEX.matches(rawAuthority)) return false

        val rawHost = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (rawHost.isEmpty() || rawHost.startsWith('.') || rawHost.contains("..")) return false
        val host = if (rawHost.endsWith('.')) rawHost.dropLast(1) else rawHost
        if (host.isEmpty() || !HOST_REGEX.matches(host)) return false

        return host == "venice.ai" || host.endsWith(".venice.ai")
    }

    fun isAllowedMainFrame(url: String?): Boolean {
        if (url.isNullOrEmpty()) return false
        return isAllowedMainFrame(Uri.parse(url))
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(webView: WebView, callbacks: Callbacks) {
        webView.setBackgroundColor(Color.BLACK)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            @Suppress("DEPRECATION")
            setGeolocationEnabled(false)
            setSupportMultipleWindows(false)
            userAgentString = userAgentString
                .replace("; wv", "")
                .replace("Version/4.0 ", "")
        }

        configureServiceWorkerBlocking()

        webView.webViewClient = object : WebViewClient() {
            private var mainFrameFailed = false
            private var blockedRedirectCount = 0

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                if (!request.isForMainFrame) return false
                return !isAllowedMainFrame(request.url)
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                val target = url ?: view.url
                if (target != null && target != "about:blank" && !isAllowedMainFrame(target)) {
                    view.stopLoading()
                    blockedRedirectCount++
                    if (blockedRedirectCount <= MAX_BLOCKED_REDIRECTS) {
                        view.loadUrl(HOME_URL)
                    } else {
                        mainFrameFailed = true
                        callbacks.onMainFrameError()
                    }
                    return
                }
                mainFrameFailed = false
            }

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                if (request.isForMainFrame && !isAllowedMainFrame(request.url)) {
                    return Blocklist.emptyResponse()
                }
                return if (Blocklist.isBlocked(request.url)) {
                    Blocklist.emptyResponse()
                } else {
                    null
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame && isAllowedMainFrame(request.url)) {
                    mainFrameFailed = true
                    callbacks.onMainFrameError()
                }
            }

            override fun onPageFinished(view: WebView, url: String?) {
                callbacks.onNavigationStateChanged(view.canGoBack())
                if (!mainFrameFailed && url != null && url != "about:blank" && isAllowedMainFrame(url)) {
                    blockedRedirectCount = 0
                    callbacks.onMainFrameLoaded(url)
                }
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                callbacks.onNavigationStateChanged(view.canGoBack())
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: SslError
            ) {
                handler.cancel()
            }

            override fun onRenderProcessGone(
                view: WebView,
                detail: RenderProcessGoneDetail
            ): Boolean {
                callbacks.onRenderProcessGone(view)
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                request.deny()
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String,
                callback: GeolocationPermissions.Callback
            ) {
                callback.invoke(origin, false, false)
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                return callbacks.onShowFileChooser(filePathCallback, fileChooserParams)
            }
        }
    }

    private fun configureServiceWorkerBlocking() {
        if (serviceWorkerConfigured) return
        synchronized(this) {
            if (serviceWorkerConfigured) return
            try {
                ServiceWorkerController.getInstance().setServiceWorkerClient(
                    object : ServiceWorkerClient() {
                        override fun shouldInterceptRequest(
                            request: WebResourceRequest
                        ): WebResourceResponse? {
                            return if (Blocklist.isBlocked(request.url)) {
                                Blocklist.emptyResponse()
                            } else {
                                null
                            }
                        }
                    }
                )
                serviceWorkerConfigured = true
            } catch (_: Throwable) {
                // ServiceWorkerController unavailable on this WebView provider.
            }
        }
    }

    private const val MAX_BLOCKED_REDIRECTS = 2
}
