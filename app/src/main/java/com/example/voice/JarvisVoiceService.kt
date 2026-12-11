package com.example.voice

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

private const val TAG = "JarvisVoiceService"
private const val CHANNEL_ID = "jarvis_voice_channel"
private const val NOTIFICATION_ID = 7001

enum class VoiceListeningMode {
    OFF,
    WAKE_WORD_STANDBY,
    ACTIVE_COMMAND
}

sealed interface VoiceEvent {
    data class CommandRecognized(val text: String) : VoiceEvent
    data object WakeWordTriggered : VoiceEvent
    data object StopSpeechRequested : VoiceEvent
    data class Error(val message: String) : VoiceEvent
}

class JarvisVoiceService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var speechRecognizer: SpeechRecognizer? = null
    private var vadJob: Job? = null
    @Volatile
    private var currentMode: VoiceListeningMode = VoiceListeningMode.OFF
    @Volatile
    private var isRecognizerActive: Boolean = false
    private var languageTag: String = "en-IN"
    private var consecutiveErrors = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                stopListeningInternal()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_WAKE_WORD -> {
                languageTag = intent.getStringExtra(EXTRA_LANGUAGE_TAG) ?: "en-IN"
                promoteForeground("Standby: Say \"Hey JARVIS\"")
                startMode(VoiceListeningMode.WAKE_WORD_STANDBY)
            }
            ACTION_START_ACTIVE_LISTEN -> {
                languageTag = intent.getStringExtra(EXTRA_LANGUAGE_TAG) ?: "en-IN"
                promoteForeground("Listening for command...")
                startMode(VoiceListeningMode.ACTIVE_COMMAND)
            }
            ACTION_PAUSE_LISTENING -> {
                currentMode = VoiceListeningMode.OFF
                _listeningMode.value = VoiceListeningMode.OFF
                _partialTranscript.value = ""
                _rmsLevel.value = 0f
                stopVadMonitor()
                cancelRecognizer()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        currentMode = VoiceListeningMode.OFF
        _listeningMode.value = VoiceListeningMode.OFF
        _rmsLevel.value = 0f
        stopVadMonitor()
        serviceScope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            runCatching {
                speechRecognizer?.destroy()
                speechRecognizer = null
            }
        }
    }

    private fun promoteForeground(statusText: String) {
        val notification = buildNotification(statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startMode(mode: VoiceListeningMode) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            _events.tryEmit(VoiceEvent.Error("Microphone permission is required for voice control."))
            stopSelf()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            _events.tryEmit(VoiceEvent.Error("Speech recognition service is unavailable on this device."))
            stopSelf()
            return
        }

        currentMode = mode
        _listeningMode.value = mode
        consecutiveErrors = 0
        mainHandler.removeCallbacksAndMessages(null)

        if (mode == VoiceListeningMode.ACTIVE_COMMAND) {
            stopVadMonitor()
            mainHandler.post { startRecognizerOnce() }
        } else if (mode == VoiceListeningMode.WAKE_WORD_STANDBY) {
            cancelRecognizer()
            startSilentVadMonitor(initialCooldownMs = 300L)
        }
    }

    private fun stopListeningInternal() {
        currentMode = VoiceListeningMode.OFF
        _listeningMode.value = VoiceListeningMode.OFF
        _partialTranscript.value = ""
        _rmsLevel.value = 0f
        stopVadMonitor()
        mainHandler.removeCallbacksAndMessages(null)
        cancelRecognizer()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun stopVadMonitor() {
        vadJob?.cancel()
        vadJob = null
    }

    /**
     * Silent Voice Activity Detector using AudioRecord so wake-word standby NEVER plays
     * Google SpeechRecognizer's start/stop beep sounds while waiting in a quiet room.
     */
    @SuppressLint("MissingPermission")
    private fun startSilentVadMonitor(initialCooldownMs: Long = 800L) {
        stopVadMonitor()
        if (currentMode != VoiceListeningMode.WAKE_WORD_STANDBY) return

        vadJob = serviceScope.launch {
            if (initialCooldownMs > 0L) delay(initialCooldownMs)
            if (!isActive || currentMode != VoiceListeningMode.WAKE_WORD_STANDBY || isRecognizerActive) return@launch

            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                Log.w(TAG, "AudioRecord invalid min buffer size: $minBuf")
                return@launch
            }

            var recorder: AudioRecord? = null
            try {
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf * 2, 4096)
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    Log.w(TAG, "AudioRecord failed to initialize.")
                    recorder.release()
                    return@launch
                }

                recorder.startRecording()
                val buffer = ShortArray(1024) // ~64ms frames
                var consecutiveSpeechFrames = 0

                while (isActive && currentMode == VoiceListeningMode.WAKE_WORD_STANDBY && !isRecognizerActive) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read <= 0) {
                        delay(40L)
                        continue
                    }

                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = buffer[i].toDouble()
                        sumSq += s * s
                    }
                    val rms = sqrt(sumSq / read)
                    _rmsLevel.value = ((rms - 200.0) / 4000.0).toFloat().coerceIn(0f, 1f)

                    // Ignore JARVIS's own TTS output so it never self-triggers
                    if (isAssistantSpeaking) {
                        consecutiveSpeechFrames = 0
                        continue
                    }

                    // Require ~190ms (3 frames) of clear speech above background noise before invoking SpeechRecognizer
                    if (rms > 1550.0) {
                        consecutiveSpeechFrames++
                        if (consecutiveSpeechFrames >= 3) {
                            break
                        }
                    } else {
                        consecutiveSpeechFrames = 0
                    }
                }
            } catch (se: SecurityException) {
                Log.e(TAG, "Microphone permission denied for VAD", se)
                _events.tryEmit(VoiceEvent.Error("Microphone permission is required for voice control."))
                return@launch
            } catch (e: Exception) {
                Log.w(TAG, "VAD loop interrupted", e)
            } finally {
                _rmsLevel.value = 0f
                runCatching {
                    recorder?.stop()
                    recorder?.release()
                }
            }

            if (isActive && currentMode == VoiceListeningMode.WAKE_WORD_STANDBY && !isRecognizerActive) {
                mainHandler.post { startRecognizerOnce() }
            }
        }
    }

    private fun cancelRecognizer() {
        isRecognizerActive = false
        mainHandler.post {
            runCatching {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
                speechRecognizer = null
            }
        }
    }

    private fun startRecognizerOnce() {
        if (currentMode == VoiceListeningMode.OFF || isRecognizerActive) return
        isRecognizerActive = true
        try {
            speechRecognizer?.destroy()
            val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    consecutiveErrors = 0
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    _rmsLevel.value = normalized
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    _rmsLevel.value = 0f
                }

                override fun onError(error: Int) {
                    _rmsLevel.value = 0f
                    isRecognizerActive = false
                    handleRecognizerError(error)
                }

                override fun onResults(results: Bundle?) {
                    _rmsLevel.value = 0f
                    isRecognizerActive = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val best = matches.firstOrNull()?.trim().orEmpty()
                    _partialTranscript.value = ""
                    handleFinalTranscript(best)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        _partialTranscript.value = partial
                        val lower = partial.lowercase()
                        if (lower == "stop" || lower == "jarvis stop" || lower == "रुको" || lower == "रुक जाओ") {
                            _events.tryEmit(VoiceEvent.StopSpeechRequested)
                        }
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                if (currentMode == VoiceListeningMode.WAKE_WORD_STANDBY) {
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
                }
            }
            recognizer.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start SpeechRecognizer", e)
            isRecognizerActive = false
            returnToStandbyOrStop(cooldownMs = 1500L)
        }
    }

    private fun handleFinalTranscript(transcript: String) {
        if (transcript.isBlank()) {
            returnToStandbyOrStop(cooldownMs = 1200L)
            return
        }

        val lower = transcript.lowercase()
        if (lower == "stop" || lower == "jarvis stop" || lower == "stop speaking" || lower == "रुको" || lower == "बंद करो") {
            _events.tryEmit(VoiceEvent.StopSpeechRequested)
            returnToStandbyOrStop(cooldownMs = 1200L)
            return
        }

        if (currentMode == VoiceListeningMode.WAKE_WORD_STANDBY) {
            val wakeMatch = WAKE_PATTERNS.firstOrNull { lower.contains(it) }
            if (wakeMatch != null) {
                val remainder = lower.substringAfter(wakeMatch).trim(' ', ',', '.', '!', '?')
                val originalRemainder = if (remainder.isNotBlank()) {
                    transcript.takeLast(remainder.length).trim()
                } else ""
                _events.tryEmit(VoiceEvent.WakeWordTriggered)
                if (originalRemainder.length >= 2) {
                    _events.tryEmit(VoiceEvent.CommandRecognized(originalRemainder))
                    startSilentVadMonitor(initialCooldownMs = 1800L)
                } else {
                    currentMode = VoiceListeningMode.ACTIVE_COMMAND
                    _listeningMode.value = VoiceListeningMode.ACTIVE_COMMAND
                    updateNotification("Yes Sir, listening...")
                    mainHandler.postDelayed({ startRecognizerOnce() }, 200L)
                }
            } else {
                // Speech did not contain wake word — go straight back to silent VAD (no beep loop!)
                startSilentVadMonitor(initialCooldownMs = 1400L)
            }
        } else if (currentMode == VoiceListeningMode.ACTIVE_COMMAND) {
            _events.tryEmit(VoiceEvent.CommandRecognized(transcript))
            returnToStandbyOrStop(cooldownMs = 1800L)
        }
    }

    private fun handleRecognizerError(errorCode: Int) {
        if (currentMode == VoiceListeningMode.OFF) return
        when (errorCode) {
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                returnToStandbyOrStop(cooldownMs = 1400L)
            }
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                consecutiveErrors++
                returnToStandbyOrStop(cooldownMs = (1200L * consecutiveErrors).coerceAtMost(4000L))
            }
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                _events.tryEmit(VoiceEvent.Error("Microphone permission is required for voice control."))
                stopListeningInternal()
                stopSelf()
            }
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                consecutiveErrors++
                if (consecutiveErrors > 3) {
                    _events.tryEmit(VoiceEvent.Error("Speech recognition network unavailable."))
                }
                returnToStandbyOrStop(cooldownMs = 3000L)
            }
            else -> {
                consecutiveErrors++
                if (currentMode == VoiceListeningMode.ACTIVE_COMMAND && !keepWakeWordActive) {
                    _events.tryEmit(VoiceEvent.Error("Could not capture speech clearly. Tap the orb to retry."))
                    stopListeningInternal()
                    stopSelf()
                } else {
                    returnToStandbyOrStop(cooldownMs = (1500L * consecutiveErrors).coerceAtMost(5000L))
                }
            }
        }
    }

    private fun returnToStandbyOrStop(cooldownMs: Long) {
        if (currentMode == VoiceListeningMode.OFF) return
        if (keepWakeWordActive) {
            currentMode = VoiceListeningMode.WAKE_WORD_STANDBY
            _listeningMode.value = VoiceListeningMode.WAKE_WORD_STANDBY
            updateNotification("Standby: Say \"Hey JARVIS\"")
            startSilentVadMonitor(initialCooldownMs = cooldownMs)
        } else {
            currentMode = VoiceListeningMode.OFF
            _listeningMode.value = VoiceListeningMode.OFF
            stopListeningInternal()
            stopSelf()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.voice_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.voice_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(statusText: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, buildNotification(statusText))
    }

    private fun buildNotification(statusText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, JarvisVoiceService::class.java).apply { action = ACTION_STOP_SERVICE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("JARVIS Neural Voice Core")
            .setContentText(statusText)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentIntent(openAppIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Pause", stopIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    companion object {
        const val ACTION_START_WAKE_WORD = "com.example.voice.START_WAKE_WORD"
        const val ACTION_START_ACTIVE_LISTEN = "com.example.voice.START_ACTIVE_LISTEN"
        const val ACTION_PAUSE_LISTENING = "com.example.voice.PAUSE_LISTENING"
        const val ACTION_STOP_SERVICE = "com.example.voice.STOP_SERVICE"
        const val EXTRA_LANGUAGE_TAG = "extra_language_tag"

        private val WAKE_PATTERNS = listOf(
            "hey jarvis",
            "ok jarvis",
            "jarvis",
            "हे जार्विस",
            "जार्विस"
        )

        @Volatile
        var keepWakeWordActive: Boolean = false

        @Volatile
        var isAssistantSpeaking: Boolean = false

        private val _listeningMode = MutableStateFlow(VoiceListeningMode.OFF)
        val listeningMode: StateFlow<VoiceListeningMode> = _listeningMode.asStateFlow()

        private val _rmsLevel = MutableStateFlow(0f)
        val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

        private val _partialTranscript = MutableStateFlow("")
        val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

        private val _events = MutableSharedFlow<VoiceEvent>(extraBufferCapacity = 16)
        val events: SharedFlow<VoiceEvent> = _events.asSharedFlow()

        fun startWakeWordMode(context: Context, languageTag: String) {
            keepWakeWordActive = true
            val intent = Intent(context, JarvisVoiceService::class.java).apply {
                action = ACTION_START_WAKE_WORD
                putExtra(EXTRA_LANGUAGE_TAG, languageTag)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun startActiveCommand(context: Context, languageTag: String) {
            val intent = Intent(context, JarvisVoiceService::class.java).apply {
                action = ACTION_START_ACTIVE_LISTEN
                putExtra(EXTRA_LANGUAGE_TAG, languageTag)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopService(context: Context) {
            keepWakeWordActive = false
            context.startService(Intent(context, JarvisVoiceService::class.java).apply {
                action = ACTION_STOP_SERVICE
            })
        }
    }
}
