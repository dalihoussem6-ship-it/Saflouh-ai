package com.saflouh.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Explicitly enabled, user-visible microphone foreground service.
 * It listens for "يا سفلوح", captures the next utterance, calls the SAFLOUH
 * server directly, and speaks the answer without depending on MainActivity/WebView.
 */
class WakeWordService : Service() {
    private var recognizer: SpeechRecognizer? = null
    private var assistantName: String = "سفلوح"
    private var restarting = false
    private var awaitingCommand = false
    private var processingCommand = false
    private var continueAwaitingAfterSpeech = false
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var wakeLock: PowerManager.WakeLock? = null
    private val network = Executors.newSingleThreadExecutor()

    override fun onCreate() {
        super.onCreate()
        createChannel()
        initializeSpeechOutput()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        assistantName = intent?.getStringExtra(EXTRA_NAME)?.trim()?.take(24)?.ifBlank { "سفلوح" } ?: assistantName
        startForeground(NOTIFICATION_ID, buildNotification())
        acquireWakeLock()
        beginRecognition()
        return START_STICKY
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val manager = getSystemService(PowerManager::class.java)
        wakeLock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SAFLOUH:BackgroundVoice").apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }
    }

    private fun beginRecognition() {
        if (processingCommand) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            broadcastStatus("خدمة التعرف الصوتي غير متاحة على هذا الهاتف")
            stopSelf()
            return
        }
        if (recognizer == null) recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                broadcastStatus(if (awaitingCommand) "أنا أستمع إلى أمرك الآن" else "سفلوح في وضع الاستعداد")
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) { scheduleRestart() }
            override fun onResults(results: Bundle?) {
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                if (heard.isBlank()) {
                    scheduleRestart()
                    return
                }

                val normalized = normalizeArabic(heard)
                val wakePhrases = listOf("يا سفلوح", "سفلوح", "يا سفلوه", "سفلوه")
                val phrase = wakePhrases.firstOrNull { normalized.contains(it) }

                if (awaitingCommand && phrase == null) {
                    awaitingCommand = false
                    answerUser(heard)
                    return
                }

                if (phrase != null) {
                    val command = removeWakePhrase(heard)
                    if (command.isNotBlank()) {
                        awaitingCommand = false
                        answerUser(command)
                    } else {
                        awaitingCommand = true
                        speakPrompt("نعم، تفضل. أنا أسمعك.")
                    }
                    return
                }

                scheduleRestart()
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-TN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-TN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        runCatching { recognizer?.startListening(request) }.onFailure { scheduleRestart() }
    }

    private fun normalizeArabic(value: String): String {
        return value.lowercase(Locale.ROOT)
            .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
            .replace('ى', 'ي')
            .replace(Regex("[ًٌٍَُِّْـ]"), "")
            .replace(Regex("[،,:؛.!؟]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun removeWakePhrase(value: String): String {
        val patterns = listOf("يا سفلوح", "سفلوح", "يا سفلوه", "سفلوه")
        val normalized = normalizeArabic(value)
        val found = patterns.firstOrNull { normalized.contains(it) } ?: return ""
        val at = normalized.indexOf(found)
        // The supported wake phrase has the same practical character positions in the
        // original utterance for common Arabic recognizer output; remove it safely.
        val originalAt = value.indexOf(found, ignoreCase = true)
        if (originalAt >= 0) return (value.substring(0, originalAt) + " " + value.substring(originalAt + found.length)).trim()
        return value.substring((at + found.length).coerceAtMost(value.length)).trim()
    }

    private fun answerUser(command: String) {
        processingCommand = true
        awaitingCommand = false
        broadcastStatus("أفكر في إجابتك...")
        network.execute {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(CHAT_ENDPOINT).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 45000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                    val accessToken = getSharedPreferences("saflouh_session", MODE_PRIVATE).getString("access_token", null)
                    if (!accessToken.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $accessToken")
                }
                val preferences = getSharedPreferences("saflouh_session", MODE_PRIVATE)
                val conversationId = preferences.getString("conversation_id", null) ?: UUID.randomUUID().toString().also { preferences.edit().putString("conversation_id", it).apply() }
                val messages = JSONArray().put(JSONObject().put("role", "user").put("content", command.take(4000)))
                val payload = JSONObject().put("conversationId", conversationId).put("messages", messages).toString()
                connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                var code = connection.responseCode
                if (code == 401) {
                    connection.disconnect()
                    connection = null
                    val refreshedToken = refreshAccessToken()
                    if (!refreshedToken.isNullOrBlank()) {
                        connection = (URL(CHAT_ENDPOINT).openConnection() as HttpURLConnection).apply {
                            requestMethod = "POST"
                            connectTimeout = 15000
                            readTimeout = 45000
                            doOutput = true
                            setRequestProperty("Content-Type", "application/json; charset=utf-8")
                            setRequestProperty("Accept", "application/json")
                            setRequestProperty("Authorization", "Bearer $refreshedToken")
                        }
                        connection!!.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                        code = connection.responseCode
                    }
                }
                val activeConnection = connection ?: throw IllegalStateException("تعذر الاتصال بخدمة سفلوح")
                val stream = if (code in 200..299) activeConnection.inputStream else activeConnection.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val data = JSONObject(body.ifBlank { "{}" })
                if (code !in 200..299) throw IllegalStateException(data.optString("error", "تعذر الاتصال بخدمة سفلوح"))
                val answer = data.optString("answer").trim()
                if (answer.isBlank()) throw IllegalStateException("لم يصل رد من سفلوح")
                runOnMain { speakReply(answer) }
            } catch (error: Exception) {
                val message = error.message?.take(180) ?: "تعذر الحصول على إجابة الآن"
                runOnMain { speakReply("عذراً، $message") }
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun refreshAccessToken(): String? {
        val preferences = getSharedPreferences("saflouh_session", MODE_PRIVATE)
        val refreshToken = preferences.getString("refresh_token", null) ?: return null
        var refreshConnection: HttpURLConnection? = null
        return try {
            refreshConnection = (URL(AUTH_ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            val body = JSONObject().put("action", "refresh").put("refreshToken", refreshToken).toString()
            refreshConnection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (refreshConnection.responseCode !in 200..299) return null
            val response = refreshConnection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val session = JSONObject(response).optJSONObject("session") ?: return null
            val access = session.optString("accessToken")
            val nextRefresh = session.optString("refreshToken")
            if (access.isBlank() || nextRefresh.isBlank()) return null
            preferences.edit().putString("access_token", access).putString("refresh_token", nextRefresh).apply()
            access
        } catch (_: Exception) {
            null
        } finally {
            refreshConnection?.disconnect()
        }
    }

    private fun initializeSpeechOutput() {
        tts = TextToSpeech(this) { result ->
            ttsReady = result == TextToSpeech.SUCCESS
            if (ttsReady) {
                val engine = tts
                val language = engine?.setLanguage(Locale("ar")) ?: TextToSpeech.LANG_MISSING_DATA
                ttsReady = language >= TextToSpeech.LANG_AVAILABLE
                engine?.setSpeechRate(0.94f)
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        broadcastStatus("سفلوح يتحدث إليك")
                    }
                    override fun onDone(utteranceId: String?) {
                        runOnMain {
                            processingCommand = false
                            if (!continueAwaitingAfterSpeech) awaitingCommand = false
                            continueAwaitingAfterSpeech = false
                            scheduleRestart()
                        }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        runOnMain {
                            processingCommand = false
                            scheduleRestart()
                        }
                    }
                })
            }
        }
    }

    private fun speakPrompt(message: String) {
        processingCommand = true
        continueAwaitingAfterSpeech = true
        speakReply(message)
    }

    private fun speakReply(message: String) {
        if (!ttsReady || tts == null) {
            broadcastStatus("وصل رد سفلوح، لكن محرك النطق العربي غير جاهز")
            processingCommand = false
            scheduleRestart()
            return
        }
        val result = tts?.speak(message.take(3500), TextToSpeech.QUEUE_FLUSH, null, "saflouh_background_reply")
        if (result == TextToSpeech.ERROR) {
            processingCommand = false
            broadcastStatus("تعذر تشغيل الرد الصوتي")
            scheduleRestart()
        }
    }

    private fun scheduleRestart() {
        if (restarting || processingCommand) return
        restarting = true
        android.os.Handler(mainLooper).postDelayed({
            restarting = false
            if (recognizer != null && !processingCommand) beginRecognition()
        }, 850)
    }

    private fun runOnMain(action: () -> Unit) {
        android.os.Handler(mainLooper).post(action)
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, WakeWordService::class.java).apply { action = ACTION_STOP }
        val stopPendingIntent = PendingIntent.getService(
            this, 7712, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("SAFLOUH AI — الاستماع الصوتي")
            .setContentText("سفلوح ينتظر عبارة «يا سفلوح»")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "إيقاف الاستماع", stopPendingIntent).build())
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "استماع سفلوح", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun broadcastStatus(message: String) {
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_STATUS, message))
    }

    override fun onDestroy() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
        network.shutdownNow()
        wakeLock?.let { lock -> if (lock.isHeld) runCatching { lock.release() } }
        wakeLock = null
        broadcastStatus("تم إيقاف الاستماع الصوتي")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.saflouh.ai.START_WAKE"
        const val ACTION_STOP = "com.saflouh.ai.STOP_WAKE"
        const val ACTION_COMMAND = "com.saflouh.ai.WAKE_COMMAND"
        const val ACTION_STATUS = "com.saflouh.ai.WAKE_STATUS"
        const val EXTRA_NAME = "assistant_name"
        const val EXTRA_COMMAND = "voice_command"
        const val EXTRA_STATUS = "voice_status"
        private const val CHAT_ENDPOINT = "https://saflouh-ai.onrender.com/api/chat"
        private const val AUTH_ENDPOINT = "https://saflouh-ai.onrender.com/api/auth"
        private const val CHANNEL_ID = "saflouh_voice"
        private const val NOTIFICATION_ID = 7711
    }
}
