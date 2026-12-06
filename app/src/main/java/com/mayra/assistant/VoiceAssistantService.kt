package com.mayra.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.util.Base64
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import okhttp3.*
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class VoiceAssistantService : Service() {
    companion object {
        const val ACTION_START = "com.mayra.assistant.START"
        const val ACTION_STOP = "com.mayra.assistant.STOP"
        private const val CHANNEL_ID = "mayra_voice"
        private const val NOTIFICATION_ID = 2501
        private const val MODEL = "gemini-3.1-flash-live-preview"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var socket: WebSocket? = null
    private var recorder: AudioRecord? = null
    private var player: AudioTrack? = null
    private var captureJob: Job? = null
    @Volatile private var active = false
    @Volatile private var playing = false
    private val client by lazy {
        OkHttpClient.Builder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopSession()
            ACTION_START -> startSession()
        }
        return START_NOT_STICKY
    }

    private fun startSession() {
        if (active) return
        val key = getSharedPreferences("mayra", MODE_PRIVATE).getString("api_key", "").orEmpty()
        if (key.isBlank()) { stopSelf(); return }
        createChannel()
        startForeground(NOTIFICATION_ID, notification())
        active = true

        val request = Request.Builder()
            .url("wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$key")
            .build()

        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val setup = JSONObject().put("setup", JSONObject()
                    .put("model", "models/$MODEL")
                    .put("generationConfig", JSONObject()
                        .put("responseModalities", org.json.JSONArray().put("AUDIO"))
                        .put("speechConfig", JSONObject().put("voiceConfig",
                            JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", "Kore")))))
                    .put("systemInstruction", JSONObject().put("parts", org.json.JSONArray().put(
                        JSONObject().put("text",
                            "You are Mayra, a confident, witty, friendly voice assistant. Be warm, clever, concise and respectful. Avoid romantic or sexual language. Speak Arabic naturally when the user speaks Arabic, otherwise match their language. You are an assistant, not a human."))
                    )))
                webSocket.send(setup.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val root = JSONObject(text)
                    if (root.has("setupComplete")) startCapture()
                    val serverContent = root.optJSONObject("serverContent") ?: return
                    if (serverContent.optBoolean("interrupted")) {
                        playing = false
                        player?.pause()
                        player?.flush()
                    }
                    val parts = serverContent.optJSONObject("modelTurn")?.optJSONArray("parts") ?: return
                    for (i in 0 until parts.length()) {
                        val data = parts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data") ?: continue
                        playPcm(Base64.decode(data, Base64.DEFAULT))
                    }
                } catch (_: Exception) { }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                stopSession()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                stopSession()
            }
        })
    }

    private fun startCapture() {
        if (!active || captureJob != null) return
        val sampleRate = 16000
        val min = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (min <= 0) { stopSession(); return }
        try {
            recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400)
            )
            recorder?.startRecording()
            captureJob = scope.launch {
                val buffer = ByteArray(3200)
                while (isActive && active) {
                    val count = recorder?.read(buffer, 0, buffer.size) ?: -1
                    if (count > 0) {
                        // Barge-in: stop current playback as soon as the user begins speaking.
                        var peak = 0
                        var p = 0
                        while (p + 1 < count) {
                            val value = ((buffer[p + 1].toInt() shl 8) or (buffer[p].toInt() and 0xff)).toShort().toInt()
                            peak = maxOf(peak, abs(value))
                            p += 2
                        }
                        if (peak > 1800 && playing) {
                            playing = false
                            player?.pause()
                            player?.flush()
                            socket?.send(JSONObject().put("realtimeInput",
                                JSONObject().put("audioStreamEnd", true)).toString())
                        }
                        val chunk = if (count == buffer.size) buffer else buffer.copyOf(count)
                        val message = JSONObject().put("realtimeInput", JSONObject().put(
                            "mediaChunks", org.json.JSONArray().put(
                                JSONObject().put("mimeType", "audio/pcm;rate=16000")
                                    .put("data", Base64.encodeToString(chunk, Base64.NO_WRAP))
                            )
                        ))
                        socket?.send(message.toString())
                    } else delay(10)
                }
            }
        } catch (_: SecurityException) {
            stopSession()
        } catch (_: Exception) {
            stopSession()
        }
    }

    @Synchronized
    private fun playPcm(bytes: ByteArray) {
        if (!active || bytes.isEmpty()) return
        try {
            if (player == null) {
                val min = AudioTrack.getMinBufferSize(
                    24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
                )
                player = AudioTrack.Builder()
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(24000)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(maxOf(min, 9600))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }
            if (player?.playState != AudioTrack.PLAYSTATE_PLAYING) player?.play()
            playing = true
            player?.write(bytes, 0, bytes.size)
        } catch (_: Exception) { }
    }

    private fun stopSession() {
        active = false
        captureJob?.cancel()
        captureJob = null
        try { recorder?.stop() } catch (_: Exception) { }
        recorder?.release()
        recorder = null
        try { player?.pause(); player?.flush(); player?.release() } catch (_: Exception) { }
        player = null
        socket?.close(1000, "User stopped")
        socket = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Mayra voice session", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Mayra AI تعمل")
            .setContentText("جلسة صوتية نشطة — اضغط إيقاف من التطبيق لإنهائها")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

    override fun onDestroy() {
        stopSession()
        scope.cancel()
        client.dispatcher.executorService.shutdown()
        super.onDestroy()
    }
}
