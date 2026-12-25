package com.saflouh.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

class WakeWordService : Service() {
    private var recognizer: SpeechRecognizer? = null
    private var assistantName: String = "سفلوح"
    private var restarting = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        assistantName = intent?.getStringExtra(EXTRA_NAME)?.trim()?.take(24)?.ifBlank { "سفلوح" } ?: assistantName
        startForeground(NOTIFICATION_ID, buildNotification())
        beginRecognition()
        return START_STICKY
    }

    private fun beginRecognition() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            broadcastStatus("خدمة التعرف الصوتي غير متاحة على هذا الهاتف")
            stopSelf()
            return
        }
        if (recognizer == null) recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { broadcastStatus("أستمع لاسم $assistantName") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) { scheduleRestart() }
            override fun onResults(results: Bundle?) {
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                val normalized = heard.lowercase(Locale.ROOT)
                val name = assistantName.lowercase(Locale.ROOT)
                val index = normalized.indexOf(name)
                if (index >= 0) {
                    val command = heard.substring((index + assistantName.length).coerceAtMost(heard.length))
                        .trimStart(' ', '،', ',', ':', '؛')
                    if (command.isNotBlank()) {
                        sendBroadcast(Intent(ACTION_COMMAND).setPackage(packageName).putExtra(EXTRA_COMMAND, command))
                    } else {
                        broadcastStatus("نعم، أنا أستمع إليك")
                    }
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

    private fun scheduleRestart() {
        if (restarting) return
        restarting = true
        android.os.Handler(mainLooper).postDelayed({
            restarting = false
            if (recognizer != null) beginRecognition()
        }, 900)
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("SAFLOUH AI — الاستماع الصوتي")
            .setContentText("يستمع لاسم $assistantName. أوقفه من إعدادات التطبيق.")
            .setOngoing(true)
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
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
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
        private const val CHANNEL_ID = "saflouh_voice"
        private const val NOTIFICATION_ID = 7711
    }
}
