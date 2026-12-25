package com.saflouh.ai

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private lateinit var rootLayout: FrameLayout
    private lateinit var splashView: View
    private var pendingPermissionRequest: PermissionRequest? = null
    private val appHost = "saflouh-ai.onrender.com"
    private val audioRequestCode = 4102

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(7, 17, 31)
        window.navigationBarColor = Color.rgb(7, 17, 31)

        rootLayout = FrameLayout(this)
        rootLayout.setBackgroundColor(Color.rgb(7, 17, 31))

        webView = WebView(this)
        webView.setBackgroundColor(Color.rgb(7, 17, 31))
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.mediaPlaybackRequiresUserGesture = true
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = false

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri: Uri = request?.url ?: return false
                return uri.host != appHost
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                webView.visibility = View.VISIBLE
                splashView.visibility = View.GONE
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                val trustedOrigin = runCatching { Uri.parse(request.origin.toString()).host == appHost }.getOrDefault(false)
                val wantsAudio = request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                if (!trustedOrigin || !wantsAudio) {
                    request.deny()
                    return
                }
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                } else {
                    pendingPermissionRequest = request
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), audioRequestCode)
                }
            }
        }

        webView.visibility = View.INVISIBLE
        rootLayout.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        splashView = createSplashView()
        rootLayout.addView(
            splashView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(rootLayout)

        if (savedInstanceState == null) {
            webView.loadUrl("https://saflouh-ai.onrender.com/")
        } else {
            webView.restoreState(savedInstanceState)
            if (webView.url == null) webView.loadUrl("https://saflouh-ai.onrender.com/")
        }
    }

    private fun createSplashView(): View {
        val background = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(7, 17, 31))
            setPadding(32, 32, 32, 32)
        }

        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        background.addView(
            logo,
            LinearLayout.LayoutParams(112.dp(), 112.dp()).apply {
                bottomMargin = 22.dp()
            }
        )

        val title = TextView(this).apply {
            text = "SAFLOUH AI"
            setTextColor(Color.WHITE)
            textSize = 27f
            gravity = Gravity.CENTER
            letterSpacing = 0.12f
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        background.addView(title)

        val subtitle = TextView(this).apply {
            text = "مساعدك الذكي"
            setTextColor(Color.rgb(66, 217, 245))
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 8.dp(), 0, 28.dp())
        }
        background.addView(subtitle)

        val progress = ProgressBar(this).apply {
            isIndeterminate = true
        }
        background.addView(
            progress,
            LinearLayout.LayoutParams(36.dp(), 36.dp())
        )

        return background
    }

    private fun Int.dp(): Int = (this * resources.displayMetrics.density).toInt()

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == audioRequestCode) {
            val request = pendingPermissionRequest
            pendingPermissionRequest = null
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                request?.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
            } else {
                request?.deny()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        webView.saveState(outState)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Deprecated in Android API")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        if (::webView.isInitialized) webView.destroy()
        super.onDestroy()
    }
}
