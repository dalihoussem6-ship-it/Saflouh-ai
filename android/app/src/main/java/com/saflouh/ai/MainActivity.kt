package com.saflouh.ai

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.content.Context
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.Build
import android.webkit.JavascriptInterface
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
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
    private var wakeServiceRequested = false
    private var pendingNativeListen = false
    private var singleRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var textToSpeechReady = false
    private val wakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                WakeWordService.ACTION_COMMAND -> {
                    val command = intent.getStringExtra(WakeWordService.EXTRA_COMMAND).orEmpty()
                    if (tryOpenRequestedApp(command)) return
                    webView.evaluateJavascript("window.receiveNativeVoiceCommand && window.receiveNativeVoiceCommand(" + org.json.JSONObject.quote(command) + ")", null)
                }
                WakeWordService.ACTION_STATUS -> {
                    val status = intent.getStringExtra(WakeWordService.EXTRA_STATUS).orEmpty()
                    webView.evaluateJavascript("window.setNativeVoiceStatus && window.setNativeVoiceStatus(" + org.json.JSONObject.quote(status) + ")", null)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(7, 17, 31)
        window.navigationBarColor = Color.rgb(7, 17, 31)

        rootLayout = FrameLayout(this)
        rootLayout.setBackgroundColor(Color.rgb(3, 9, 20))
        rootLayout.addView(
            CyberGridView(this),
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        webView = WebView(this)
        webView.setBackgroundColor(Color.rgb(7, 17, 31))
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.mediaPlaybackRequiresUserGesture = true
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = false
        webView.addJavascriptInterface(VoiceBridge(), "SaflouhVoice")
        initializeTextToSpeech()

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
        val filter = IntentFilter().apply { addAction(WakeWordService.ACTION_COMMAND); addAction(WakeWordService.ACTION_STATUS) }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(wakeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(wakeReceiver, filter)
        }

        if (savedInstanceState == null) {
            webView.loadUrl("https://saflouh-ai.onrender.com/")
        } else {
            webView.restoreState(savedInstanceState)
            if (webView.url == null) webView.loadUrl("https://saflouh-ai.onrender.com/")
        }
    }

    private fun tryOpenRequestedApp(command: String): Boolean {
        val text = command.lowercase()
        val apps = listOf(
            listOf("واتساب", "whatsapp") to "com.whatsapp",
            listOf("يوتيوب", "youtube") to "com.google.android.youtube",
            listOf("فيسبوك", "facebook") to "com.facebook.katana",
            listOf("انستغرام", "instagram", "إنستغرام") to "com.instagram.android",
            listOf("كروم", "chrome") to "com.android.chrome",
            listOf("تيليغرام", "تلغرام", "telegram") to "org.telegram.messenger"
        )
        val match = apps.firstOrNull { pair -> pair.first.any { text.contains(it) } }
        if (match != null && (text.contains("افتح") || text.contains("شغل") || text.contains("launch") || text.contains("open"))) {
            val launch = packageManager.getLaunchIntentForPackage(match.second)
            if (launch != null) {
                startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            }
            webView.evaluateJavascript("window.setNativeVoiceStatus && window.setNativeVoiceStatus('التطبيق غير مثبت أو لا يمكن فتحه')", null)
            return true
        }
        return false
    }

    private inner class VoiceBridge {
        @JavascriptInterface fun startWake(name: String) {
            runOnUiThread {
                val cleanName = name.trim().take(24).ifBlank { "سفلوح" }
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    wakeServiceRequested = true
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), audioRequestCode)
                    return@runOnUiThread
                }
                val serviceIntent = Intent(this@MainActivity, WakeWordService::class.java).apply { action = WakeWordService.ACTION_START; putExtra(WakeWordService.EXTRA_NAME, cleanName) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent) else startService(serviceIntent)
            }
        }
        @JavascriptInterface fun stopWake() { stopService(Intent(this@MainActivity, WakeWordService::class.java)) }
        @JavascriptInterface fun startListening() {
            runOnUiThread {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    pendingNativeListen = true
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), audioRequestCode)
                } else {
                    startNativeListening()
                }
            }
        }
        @JavascriptInterface fun stopListening() {
            runOnUiThread { stopNativeListening() }
        }
        @JavascriptInterface fun speak(text: String) {
            runOnUiThread {
                val engine = textToSpeech
                if (!textToSpeechReady || engine == null) {
                    webView.evaluateJavascript("window.nativeSpeechOutputUnavailable && window.nativeSpeechOutputUnavailable()", null)
                } else {
                    engine.speak(text.take(3500), TextToSpeech.QUEUE_FLUSH, null, "saflouh_reply")
                }
            }
        }
        @JavascriptInterface fun stopSpeaking() {
            runOnUiThread { textToSpeech?.stop() }
        }
    }

    private fun initializeTextToSpeech() {
        textToSpeech = TextToSpeech(this) { result ->
            runOnUiThread {
                val engine = textToSpeech
                if (result == TextToSpeech.SUCCESS && engine != null) {
                    var language = engine.setLanguage(Locale("ar", "TN"))
                    if (language < TextToSpeech.LANG_AVAILABLE) {
                        language = engine.setLanguage(Locale("ar"))
                    }
                    if (language < TextToSpeech.LANG_AVAILABLE) {
                        language = engine.setLanguage(Locale("ar", "SA"))
                    }
                    textToSpeechReady = language >= TextToSpeech.LANG_AVAILABLE
                    engine.setSpeechRate(0.94f)
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            runOnUiThread {
                                if (::webView.isInitialized) webView.evaluateJavascript("window.nativeSpeechOutputStarted && window.nativeSpeechOutputStarted()", null)
                            }
                        }
                        override fun onDone(utteranceId: String?) {
                            runOnUiThread {
                                if (::webView.isInitialized) webView.evaluateJavascript("window.nativeSpeechOutputFinished && window.nativeSpeechOutputFinished()", null)
                            }
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            runOnUiThread {
                                if (::webView.isInitialized) webView.evaluateJavascript("window.nativeSpeechOutputUnavailable && window.nativeSpeechOutputUnavailable()", null)
                            }
                        }
                    })
                    if (!textToSpeechReady && ::webView.isInitialized) {
                        webView.evaluateJavascript("window.nativeSpeechOutputUnavailable && window.nativeSpeechOutputUnavailable()", null)
                    }
                } else {
                    textToSpeechReady = false
                    if (::webView.isInitialized) webView.evaluateJavascript("window.nativeSpeechOutputUnavailable && window.nativeSpeechOutputUnavailable()", null)
                }
            }
        }
    }

    private fun startNativeListening() {
        stopService(Intent(this, WakeWordService::class.java))
        stopNativeListening()
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            webView.evaluateJavascript("window.receiveNativeSpeechError && window.receiveNativeSpeechError('unavailable')", null)
            return
        }
        try {
            singleRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            singleRecognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    webView.evaluateJavascript("window.setNativeVoiceStatus && window.setNativeVoiceStatus('أستمع إليك الآن...')", null)
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    val reason = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "permission"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                        SpeechRecognizer.ERROR_NO_MATCH -> "empty"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS,
                        SpeechRecognizer.ERROR_CLIENT -> "busy"
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "unavailable"
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                        SpeechRecognizer.ERROR_SERVER -> "recognition"
                        else -> "recognition"
                    }
                    webView.evaluateJavascript("window.receiveNativeSpeechError && window.receiveNativeSpeechError(" + org.json.JSONObject.quote(reason) + ")", null)
                    stopNativeListening()
                }
                override fun onResults(results: Bundle?) {
                    val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                    if (heard.isNotBlank()) {
                        val safeText = org.json.JSONObject.quote(heard)
                        webView.evaluateJavascript("window.receiveNativeSpeechResult && window.receiveNativeSpeechResult($safeText)", null)
                    } else {
                        webView.evaluateJavascript("window.receiveNativeSpeechError && window.receiveNativeSpeechError('empty')", null)
                    }
                    stopNativeListening()
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-TN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-TN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            singleRecognizer?.startListening(request)
        } catch (_: Exception) {
            stopNativeListening()
            webView.evaluateJavascript("window.receiveNativeSpeechError && window.receiveNativeSpeechError('start')", null)
        }
    }

    private fun stopNativeListening() {
        val active = singleRecognizer ?: return
        singleRecognizer = null
        runCatching { active.cancel() }
        runCatching { active.destroy() }
    }

    private fun createSplashView(): View {
        val background = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.TRANSPARENT)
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


    private inner class CyberGridView(context: android.content.Context) : View(context) {
        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(24, 66, 217, 245)
            strokeWidth = 1f
        }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(42, 66, 217, 245)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val step = 34f * resources.displayMetrics.density
            var x = 0f
            while (x <= width) {
                canvas.drawLine(x, 0f, x, height.toFloat(), gridPaint)
                x += step
            }
            var y = 0f
            while (y <= height) {
                canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
                y += step
            }
            val cx = width / 2f
            val cy = height * 0.43f
            val radius = width * 0.34f
            canvas.drawCircle(cx, cy, radius, glowPaint)
            canvas.drawCircle(cx, cy, radius * 0.78f, glowPaint)
        }
    }

    private fun Int.dp(): Int = (this * resources.displayMetrics.density).toInt()

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == audioRequestCode) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            val request = pendingPermissionRequest
            pendingPermissionRequest = null
            if (granted) {
                if (pendingNativeListen) {
                    pendingNativeListen = false
                    startNativeListening()
                }
                request?.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                if (wakeServiceRequested) {
                    wakeServiceRequested = false
                    val serviceIntent = Intent(this, WakeWordService::class.java).apply {
                        action = WakeWordService.ACTION_START
                        putExtra(WakeWordService.EXTRA_NAME, "سفلوح")
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent) else startService(serviceIntent)
                }
            } else {
                pendingNativeListen = false
                webView.evaluateJavascript("window.receiveNativeSpeechError && window.receiveNativeSpeechError('permission')", null)
                wakeServiceRequested = false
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
        stopNativeListening()
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        textToSpeechReady = false
        if (::webView.isInitialized) webView.destroy()
        super.onDestroy()
    }
}
