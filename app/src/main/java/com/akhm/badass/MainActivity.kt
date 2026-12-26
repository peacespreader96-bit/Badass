package com.akhm.badass

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

class MainActivity : Activity(), Web.Callbacks {

    private lateinit var root: FrameLayout
    private lateinit var webContainer: FrameLayout
    private lateinit var toolbar: LinearLayout
    private lateinit var toolbarHandle: FrameLayout
    private lateinit var offlineOverlay: LinearLayout
    private var webView: WebView? = null

    private var lastAllowedUrl: String = Web.HOME_URL
    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null
    private var backInvokedCallback: OnBackInvokedCallback? = null
    private var backCallbackRegistered = false

    private val handler = Handler(Looper.getMainLooper())
    private val hideToolbarRunnable = Runnable { hideToolbar() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureWindowBeforeContent()
        buildUi()
        configureWindowAfterContent()
        mountWebView(lastAllowedUrl)
        startService(Intent(this, WipeService::class.java))
    }

    override fun onDestroy() {
        handler.removeCallbacks(hideToolbarRunnable)
        cancelPendingUpload()
        updateBackHandler(enabled = false)
        webView?.let { wv ->
            webContainer.removeView(wv)
            wv.stopLoading()
            wv.destroy()
        }
        webView = null
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val wv = webView
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != FILE_CHOOSER_REQUEST_CODE) {
            @Suppress("DEPRECATION")
            super.onActivityResult(requestCode, resultCode, data)
            return
        }
        val callback = fileUploadCallback ?: return
        fileUploadCallback = null

        val result: Array<Uri>? = if (resultCode == RESULT_OK && data != null) {
            val clip = data.clipData
            if (clip != null && clip.itemCount > 0) {
                val uris = ArrayList<Uri>(clip.itemCount)
                for (i in 0 until clip.itemCount) {
                    clip.getItemAt(i)?.uri?.let { uris.add(it) }
                }
                if (uris.isNotEmpty()) uris.toTypedArray() else null
            } else {
                data.data?.let { arrayOf(it) }
                    ?: WebChromeClient.FileChooserParams.parseResult(resultCode, data)
            }
        } else {
            null
        }
        callback.onReceiveValue(result)
    }

    override fun onMainFrameError() {
        runOnUiThread {
            offlineOverlay.visibility = View.VISIBLE
        }
    }

    override fun onMainFrameLoaded(url: String) {
        runOnUiThread {
            lastAllowedUrl = url
            offlineOverlay.visibility = View.GONE
        }
    }

    override fun onNavigationStateChanged(canGoBack: Boolean) {
        runOnUiThread {
            updateBackHandler(enabled = canGoBack)
        }
    }

    override fun onRenderProcessGone(deadView: WebView) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (webView === deadView) {
                cancelPendingUpload()
                updateBackHandler(enabled = false)
                webContainer.removeView(deadView)
                deadView.destroy()
                webView = null
                mountWebView(lastAllowedUrl)
            }
        }
    }

    override fun onShowFileChooser(
        filePathCallback: ValueCallback<Array<Uri>>,
        params: WebChromeClient.FileChooserParams
    ): Boolean {
        cancelPendingUpload()
        fileUploadCallback = filePathCallback

        val allowMultiple = params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        val validMimeTypes = params.acceptTypes
            ?.map { it.trim() }
            ?.filter { it.contains('/') }
            ?.distinct()
            .orEmpty()

        val chooserIntent = try {
            params.createIntent().apply {
                if (allowMultiple) {
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                if (validMimeTypes.size > 1) {
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, validMimeTypes.toTypedArray())
                }
            }
        } catch (_: Throwable) {
            Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = if (validMimeTypes.size == 1) validMimeTypes[0] else "*/*"
                if (validMimeTypes.size > 1) {
                    putExtra(Intent.EXTRA_MIME_TYPES, validMimeTypes.toTypedArray())
                }
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, allowMultiple)
            }
        }

        return try {
            @Suppress("DEPRECATION")
            startActivityForResult(chooserIntent, FILE_CHOOSER_REQUEST_CODE)
            true
        } catch (_: ActivityNotFoundException) {
            cancelPendingUpload()
            true
        } catch (_: SecurityException) {
            cancelPendingUpload()
            true
        }
    }

    private fun cancelPendingUpload() {
        val pending = fileUploadCallback ?: return
        fileUploadCallback = null
        pending.onReceiveValue(null)
    }

    private fun configureWindowBeforeContent() {
        window.decorView.setBackgroundColor(Color.BLACK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            @Suppress("DEPRECATION")
            window.setDecorFitsSystemWindows(false)
        }
    }

    private fun configureWindowAfterContent() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(
                0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            )
        }
    }

    private fun buildUi() {
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val mask = WindowInsets.Type.systemBars() or
                    WindowInsets.Type.displayCutout() or
                    WindowInsets.Type.ime()
                val bars = insets.getInsets(mask)
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                WindowInsets.Builder(insets)
                    .setInsets(mask, Insets.NONE)
                    .build()
            } else {
                val cutout = insets.displayCutout
                @Suppress("DEPRECATION")
                val left = maxOf(insets.systemWindowInsetLeft, cutout?.safeInsetLeft ?: 0)
                @Suppress("DEPRECATION")
                val top = maxOf(insets.systemWindowInsetTop, cutout?.safeInsetTop ?: 0)
                @Suppress("DEPRECATION")
                val right = maxOf(insets.systemWindowInsetRight, cutout?.safeInsetRight ?: 0)
                @Suppress("DEPRECATION")
                val bottom = maxOf(insets.systemWindowInsetBottom, cutout?.safeInsetBottom ?: 0)
                view.setPadding(left, top, right, bottom)
                @Suppress("DEPRECATION")
                insets.consumeSystemWindowInsets()
            }
        }

        webContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        root.addView(webContainer)

        offlineOverlay = buildOfflineOverlay()
        root.addView(offlineOverlay)

        toolbar = buildToolbar()
        root.addView(toolbar)

        toolbarHandle = buildToolbarHandle()
        root.addView(toolbarHandle)

        setContentView(root)
        root.requestApplyInsets()
    }

    private fun mountWebView(url: String) {
        val wv = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        Web.configure(wv, this)
        webContainer.addView(wv)
        webView = wv
        offlineOverlay.visibility = View.GONE
        wv.loadUrl(if (Web.isAllowedMainFrame(url)) url else Web.HOME_URL)
    }

    private fun buildToolbarHandle(): FrameLayout {
        val pill = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(2).toFloat()
            }
            alpha = 0.55f
            layoutParams = FrameLayout.LayoutParams(dp(40), dp(4), Gravity.CENTER)
        }

        return FrameLayout(this).apply {
            contentDescription = getString(R.string.toolbar_handle_cd)
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                dp(88),
                dp(24),
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            )
            addView(pill)
            setOnClickListener { showToolbar() }
        }
    }

    private fun buildToolbar(): LinearLayout {
        val barBackground = GradientDrawable().apply {
            setColor(Color.BLACK)
            setStroke(dp(1), Color.WHITE)
            cornerRadius = dp(6).toFloat()
        }

        val homeBtn = makeToolbarButton(getString(R.string.nav_home), bold = false) {
            offlineOverlay.visibility = View.GONE
            webView?.loadUrl(Web.HOME_URL)
            scheduleHideToolbar()
        }

        val reloadBtn = makeToolbarButton(getString(R.string.nav_reload), bold = false) {
            offlineOverlay.visibility = View.GONE
            val wv = webView
            val current = wv?.url
            if (wv != null && Web.isAllowedMainFrame(current)) {
                wv.reload()
            } else {
                wv?.loadUrl(Web.HOME_URL)
            }
            scheduleHideToolbar()
        }

        val nukeBtn = makeToolbarButton(getString(R.string.nav_nuke), bold = true) {
            RestartActivity.launch(this)
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = barBackground
            visibility = View.GONE
            setPadding(dp(6), dp(4), dp(6), dp(4))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = dp(8)
            }
            addView(homeBtn)
            addView(makeDivider())
            addView(reloadBtn)
            addView(makeDivider())
            addView(nukeBtn)
        }
    }

    private fun makeToolbarButton(label: String, bold: Boolean, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    private fun makeDivider(): View {
        return View(this).apply {
            setBackgroundColor(Color.WHITE)
            alpha = 0.35f
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(18)).apply {
                gravity = Gravity.CENTER_VERTICAL
            }
        }
    }

    private fun buildOfflineOverlay(): LinearLayout {
        val title = TextView(this).apply {
            text = getString(R.string.offline_title)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

        val message = TextView(this).apply {
            text = getString(R.string.offline_message)
            setTextColor(Color.WHITE)
            alpha = 0.75f
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(20))
        }

        val retryButton = TextView(this).apply {
            text = getString(R.string.offline_retry)
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(6).toFloat()
            }
            setPadding(dp(24), dp(10), dp(24), dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                offlineOverlay.visibility = View.GONE
                val wv = webView
                val target = wv?.url
                if (wv != null && Web.isAllowedMainFrame(target)) {
                    wv.reload()
                } else {
                    wv?.loadUrl(lastAllowedUrl)
                }
            }
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setPadding(dp(24), dp(24), dp(24), dp(24))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            addView(title)
            addView(message)
            addView(retryButton)
        }
    }

    private fun showToolbar() {
        toolbarHandle.visibility = View.GONE
        toolbar.visibility = View.VISIBLE
        scheduleHideToolbar()
    }

    private fun hideToolbar() {
        handler.removeCallbacks(hideToolbarRunnable)
        toolbar.visibility = View.GONE
        toolbarHandle.visibility = View.VISIBLE
    }

    private fun scheduleHideToolbar() {
        handler.removeCallbacks(hideToolbarRunnable)
        handler.postDelayed(hideToolbarRunnable, TOOLBAR_AUTO_HIDE_MS)
    }

    private fun updateBackHandler(enabled: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (enabled && !backCallbackRegistered) {
            val callback = backInvokedCallback ?: OnBackInvokedCallback {
                val wv = webView
                if (wv != null && wv.canGoBack()) {
                    wv.goBack()
                    updateBackHandler(enabled = wv.canGoBack())
                } else {
                    updateBackHandler(enabled = false)
                    finish()
                }
            }.also { backInvokedCallback = it }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                callback
            )
            backCallbackRegistered = true
        } else if (!enabled && backCallbackRegistered) {
            backInvokedCallback?.let {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it)
            }
            backCallbackRegistered = false
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    companion object {
        private const val FILE_CHOOSER_REQUEST_CODE = 1001
        private const val TOOLBAR_AUTO_HIDE_MS = 3_000L
    }
}
