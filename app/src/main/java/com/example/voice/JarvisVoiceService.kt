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
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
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
import com.example.device.DeviceActionController
import com.example.device.DeviceActionResult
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
    private var overlayManager: JarvisOverlayManager? = null
    private var fallbackDeviceController: DeviceActionController? = null

    @Volatile
    private var currentMode: VoiceListeningMode = VoiceListeningMode.OFF
    @Volatile
    private var isRecognizerActive: Boolean = false
    private var languageTag: String = "en-IN"
    private var consecutiveErrors = 0

    private val startRecognizerRunnable = Runnable { startRecognizerOnce() }
    private val autoCollapseRunnable = Runnable { refreshOverlayIdleState() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        fallbackDeviceController = DeviceActionController(applicationContext)
        overlayManager = JarvisOverlayManager(
            context = applicationContext,
            onMicRequested = {
                mainHandler.removeCallbacks(autoCollapseRunnable)
                _events.tryEmit(VoiceEvent.StopSpeechRequested)
                if (!isAppInForeground) {
                    overlayManager?.showExpandedCard(
                        status = "LISTENING",
                        query = "",
                        reply = "Speak your command...",
                        accentHex = "#00E5FF"
                    )
                }
                promoteForeground("Listening for command...")
                startMode(VoiceListeningMode.ACTIVE_COMMAND)
            },
            onStopRequested = {
                _events.tryEmit(VoiceEvent.StopSpeechRequested)
                if (!isAppInForeground) {
                    overlayManager?.updateCardIfExpanded(
                        status = "STANDBY",
                        query = null,
                        reply = "Speech paused. Tap Speak or say \"Hey JARVIS\".",
                        accentHex = "#00E5FF"
                    )
                    scheduleOverlayCollapse(2500L)
                }
            },
            onCollapseRequested = {
                mainHandler.removeCallbacks(autoCollapseRunnable)
                refreshOverlayIdleState()
            }
        )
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
                refreshOverlayIdleState()
            }
            ACTION_START_ACTIVE_LISTEN -> {
                languageTag = intent.getStringExtra(EXTRA_LANGUAGE_TAG) ?: "en-IN"
                mainHandler.removeCallbacks(autoCollapseRunnable)
                promoteForeground("Listening for command...")
                if (!isAppInForeground) {
                    overlayManager?.showExpandedCard(
                        status = "LISTENING",
                        query = "",
                        reply = "Listening for your command...",
                        accentHex = "#00E5FF"
                    )
                }
                startMode(VoiceListeningMode.ACTIVE_COMMAND)
            }
            ACTION_PAUSE_LISTENING -> {
                currentMode = VoiceListeningMode.OFF
                _listeningMode.value = VoiceListeningMode.OFF
                _partialTranscript.value = ""
                _rmsLevel.value = 0f
                stopVadMonitor()
                cancelRecognizer()
                overlayManager?.hideAll()
            }
            ACTION_UPDATE_FOREGROUND_STATE -> {
                val fg = intent.getBooleanExtra(EXTRA_IN_FOREGROUND, false)
                isAppInForeground = fg
                mainHandler.removeCallbacks(autoCollapseRunnable)
                if (fg) {
                    overlayManager?.hideAll()
                } else {
                    refreshOverlayIdleState()
                }
            }
            ACTION_UPDATE_OVERLAY -> {
                val status = intent.getStringExtra(EXTRA_OVERLAY_STATUS) ?: return START_STICKY
                val query = intent.getStringExtra(EXTRA_OVERLAY_QUERY)
                val reply = intent.getStringExtra(EXTRA_OVERLAY_REPLY)
                val accent = intent.getStringExtra(EXTRA_OVERLAY_ACCENT) ?: "#00E5FF"
                val autoCollapseMs = intent.getLongExtra(EXTRA_OVERLAY_AUTOCOLLAPSE_MS, 0L)

                if (!isAppInForeground && overlayManager?.canDrawOverlays() == true) {
                    mainHandler.removeCallbacks(autoCollapseRunnable)
                    overlayManager?.showExpandedCard(
                        status = status,
                        query = query ?: "",
                        reply = reply ?: "",
                        accentHex = accent
                    )
                    if (autoCollapseMs > 0L) {
                        scheduleOverlayCollapse(autoCollapseMs)
                    }
                }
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
            overlayManager?.hideAll()
            runCatching {
                speechRecognizer?.destroy()
                speechRecognizer = null
            }
        }
    }

    private fun refreshOverlayIdleState() {
        val manager = overlayManager ?: return
        if (isAppInForeground) {
            manager.hideAll()
            return
        }
        if (keepWakeWordActive && currentMode != VoiceListeningMode.OFF && manager.canDrawOverlays()) {
            manager.showBubble()
        } else {
            manager.hideAll()
        }
    }

    private fun scheduleOverlayCollapse(delayMs: Long) {
        mainHandler.removeCallbacks(autoCollapseRunnable)
        mainHandler.postDelayed(autoCollapseRunnable, delayMs)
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
        mainHandler.removeCallbacks(startRecognizerRunnable)

        if (mode == VoiceListeningMode.ACTIVE_COMMAND) {
            stopVadMonitor()
            mainHandler.post(startRecognizerRunnable)
        } else if (mode == VoiceListeningMode.WAKE_WORD_STANDBY) {
            cancelRecognizer()
            startSilentVadMonitor(initialCooldownMs = 250L)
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
        overlayManager?.hideAll()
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
     * Silent adaptive Voice Activity Detector using AudioRecord so wake-word standby NEVER plays
     * Google SpeechRecognizer's start/stop beep sounds while waiting in a quiet room, yet remains
     * responsive to conversational speech both in-app and over other apps.
     */
    @SuppressLint("MissingPermission")
    private fun startSilentVadMonitor(initialCooldownMs: Long = 500L) {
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
                recorder = createBestAudioRecord(sampleRate, maxOf(minBuf * 2, 4096))
                if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                    Log.w(TAG, "AudioRecord failed to initialize.")
                    recorder?.release()
                    return@launch
                }

                recorder.startRecording()
                val buffer = ShortArray(720) // ~45ms frames at 16kHz
                var consecutiveSpeechFrames = 0
                var noiseFloor = 95.0

                while (isActive && currentMode == VoiceListeningMode.WAKE_WORD_STANDBY && !isRecognizerActive) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read <= 0) {
                        delay(35L)
                        continue
                    }

                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = buffer[i].toDouble()
                        sumSq += s * s
                    }
                    val rms = sqrt(sumSq / read)
                    _rmsLevel.value = ((rms - 70.0) / 1600.0).toFloat().coerceIn(0f, 1f)

                    // Ignore JARVIS's own TTS output so it never self-triggers
                    if (isAssistantSpeaking) {
                        consecutiveSpeechFrames = 0
                        continue
                    }

                    val triggerThreshold = maxOf(190.0, noiseFloor * 2.15)
                    if (rms > triggerThreshold) {
                        consecutiveSpeechFrames++
                        if (consecutiveSpeechFrames >= 2) {
                            Log.d(TAG, "VAD triggered wake check (rms=${rms.toInt()}, threshold=${triggerThreshold.toInt()})")
                            break
                        }
                    } else {
                        consecutiveSpeechFrames = 0
                        noiseFloor = (noiseFloor * 0.90 + rms * 0.10).coerceIn(35.0, 650.0)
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

            // Brief pause so AudioFlinger cleanly hands microphone focus back to SpeechRecognizer
            delay(50L)
            if (isActive && currentMode == VoiceListeningMode.WAKE_WORD_STANDBY && !isRecognizerActive) {
                mainHandler.post(startRecognizerRunnable)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createBestAudioRecord(sampleRate: Int, bufferSize: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        )
        for (src in sources) {
            val rec = runCatching {
                AudioRecord(
                    src,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            }.getOrNull()
            if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) {
                return rec
            }
            rec?.release()
        }
        return null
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
                    _partialTranscript.value = ""
                    handleRecognitionMatches(matches)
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
                        if (currentMode == VoiceListeningMode.ACTIVE_COMMAND && !isAppInForeground) {
                            overlayManager?.updateCardIfExpanded(
                                status = "LISTENING",
                                query = partial,
                                reply = null,
                                accentHex = "#00E5FF"
                            )
                        }
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                if (currentMode == VoiceListeningMode.WAKE_WORD_STANDBY) {
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
                }
            }
            recognizer.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start SpeechRecognizer", e)
            isRecognizerActive = false
            returnToStandbyOrStop(cooldownMs = 1200L)
        }
    }

    private fun handleRecognitionMatches(matches: List<String>) {
        if (matches.isEmpty()) {
            returnToStandbyOrStop(cooldownMs = 800L)
            return
        }

        val primary = matches.first().trim()
        val lowerPrimary = primary.lowercase()
        if (lowerPrimary == "stop" || lowerPrimary == "jarvis stop" || lowerPrimary == "stop speaking" ||
            lowerPrimary == "रुको" || lowerPrimary == "बंद करो"
        ) {
            _events.tryEmit(VoiceEvent.StopSpeechRequested)
            returnToStandbyOrStop(cooldownMs = 900L)
            return
        }

        if (currentMode == VoiceListeningMode.WAKE_WORD_STANDBY) {
            var matchedOriginal: String? = null
            var matchedPattern: String? = null
            for (candidate in matches) {
                val low = candidate.lowercase()
                val pat = WAKE_PATTERNS.firstOrNull { low.contains(it) }
                if (pat != null) {
                    matchedOriginal = candidate.trim()
                    matchedPattern = pat
                    break
                }
            }

            if (matchedOriginal != null && matchedPattern != null) {
                playWakeChime()
                val lowerMatch = matchedOriginal.lowercase()
                val idx = lowerMatch.indexOf(matchedPattern)
                val remainder = if (idx >= 0) {
                    matchedOriginal.substring(idx + matchedPattern.length).trim(' ', ',', '.', '!', '?')
                } else ""

                _events.tryEmit(VoiceEvent.WakeWordTriggered)

                if (remainder.length >= 2) {
                    if (!isAppInForeground) {
                        mainHandler.removeCallbacks(autoCollapseRunnable)
                        overlayManager?.showExpandedCard(
                            status = "THINKING",
                            query = remainder,
                            reply = "Processing...",
                            accentHex = "#7C4DFF"
                        )
                    }
                    dispatchCommand(remainder)
                    startSilentVadMonitor(initialCooldownMs = 1500L)
                } else {
                    currentMode = VoiceListeningMode.ACTIVE_COMMAND
                    _listeningMode.value = VoiceListeningMode.ACTIVE_COMMAND
                    updateNotification("Yes Sir, listening...")
                    if (!isAppInForeground) {
                        mainHandler.removeCallbacks(autoCollapseRunnable)
                        overlayManager?.showExpandedCard(
                            status = "LISTENING",
                            query = "",
                            reply = "Yes Sir, speak your command...",
                            accentHex = "#00E5FF"
                        )
                    }
                    mainHandler.postDelayed(startRecognizerRunnable, 160L)
                }
            } else {
                // Speech did not contain wake word — return smoothly to silent VAD (no beep loop)
                startSilentVadMonitor(initialCooldownMs = 900L)
            }
        } else if (currentMode == VoiceListeningMode.ACTIVE_COMMAND) {
            if (primary.isNotBlank()) {
                if (!isAppInForeground) {
                    mainHandler.removeCallbacks(autoCollapseRunnable)
                    overlayManager?.showExpandedCard(
                        status = "THINKING",
                        query = primary,
                        reply = "Processing...",
                        accentHex = "#7C4DFF"
                    )
                }
                dispatchCommand(primary)
            }
            returnToStandbyOrStop(cooldownMs = 1500L)
        }
    }

    private fun dispatchCommand(commandText: String) {
        if (_events.subscriptionCount.value > 0) {
            _events.tryEmit(VoiceEvent.CommandRecognized(commandText))
            return
        }
        // Fallback when MainActivity/ViewModel was terminated by OS while service stayed running
        val lower = commandText.lowercase()
        val controller = fallbackDeviceController
        val quickResult: DeviceActionResult? = when {
            controller == null -> null
            "next reel" in lower || "next short" in lower || "scroll down" in lower || "next video" in lower ->
                controller.performMediaGesture("next")
            "previous reel" in lower || "previous short" in lower || "scroll up" in lower ->
                controller.performMediaGesture("previous")
            "pause" in lower || "resume" in lower ->
                controller.performMediaGesture("pause_resume")
            "like" in lower ->
                controller.performMediaGesture("like")
            "open camera" in lower -> controller.openCamera()
            "open instagram" in lower -> controller.openAppByName("instagram")
            "open youtube" in lower -> controller.openAppByName("youtube")
            "open whatsapp" in lower -> controller.openAppByName("whatsapp")
            else -> null
        }

        if (quickResult != null) {
            val replyMsg = when (quickResult) {
                is DeviceActionResult.Executed -> quickResult.message
                is DeviceActionResult.NeedsPermission -> quickResult.message
                is DeviceActionResult.Unavailable -> quickResult.message
            }
            if (!isAppInForeground) {
                overlayManager?.showExpandedCard(
                    status = "DONE",
                    query = commandText,
                    reply = replyMsg,
                    accentHex = "#00E676"
                )
                scheduleOverlayCollapse(4500L)
            }
        } else {
            // Launch MainActivity to process full Gemini request
            runCatching {
                val launch = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(EXTRA_PENDING_VOICE_COMMAND, commandText)
                }
                startActivity(launch)
            }
        }
    }

    private fun playWakeChime() {
        serviceScope.launch {
            runCatching {
                val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 45)
                tg.startTone(ToneGenerator.TONE_PROP_BEEP, 85)
                delay(110L)
                tg.release()
            }
        }
    }

    private fun handleRecognizerError(errorCode: Int) {
        if (currentMode == VoiceListeningMode.OFF) return
        when (errorCode) {
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                if (currentMode == VoiceListeningMode.ACTIVE_COMMAND && !isAppInForeground) {
                    overlayManager?.updateCardIfExpanded(
                        status = "STANDBY",
                        query = null,
                        reply = "Didn't catch that. Tap Speak or say \"Hey JARVIS\".",
                        accentHex = "#00E5FF"
                    )
                    scheduleOverlayCollapse(3000L)
                }
                returnToStandbyOrStop(cooldownMs = 900L)
            }
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                consecutiveErrors++
                returnToStandbyOrStop(cooldownMs = (1000L * consecutiveErrors).coerceAtMost(3500L))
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
                returnToStandbyOrStop(cooldownMs = 2500L)
            }
            else -> {
                consecutiveErrors++
                if (currentMode == VoiceListeningMode.ACTIVE_COMMAND && !keepWakeWordActive) {
                    _events.tryEmit(VoiceEvent.Error("Could not capture speech clearly. Tap the orb to retry."))
                    stopListeningInternal()
                    stopSelf()
                } else {
                    returnToStandbyOrStop(cooldownMs = (1200L * consecutiveErrors).coerceAtMost(4000L))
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
            if (!isAppInForeground && overlayManager?.isExpanded() == false) {
                overlayManager?.showBubble()
            }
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
        const val ACTION_UPDATE_FOREGROUND_STATE = "com.example.voice.UPDATE_FOREGROUND_STATE"
        const val ACTION_UPDATE_OVERLAY = "com.example.voice.UPDATE_OVERLAY"

        const val EXTRA_LANGUAGE_TAG = "extra_language_tag"
        const val EXTRA_IN_FOREGROUND = "extra_in_foreground"
        const val EXTRA_OVERLAY_STATUS = "extra_overlay_status"
        const val EXTRA_OVERLAY_QUERY = "extra_overlay_query"
        const val EXTRA_OVERLAY_REPLY = "extra_overlay_reply"
        const val EXTRA_OVERLAY_ACCENT = "extra_overlay_accent"
        const val EXTRA_OVERLAY_AUTOCOLLAPSE_MS = "extra_overlay_autocollapse_ms"
        const val EXTRA_PENDING_VOICE_COMMAND = "extra_pending_voice_command"

        private val WAKE_PATTERNS = listOf(
            "hey jarvis",
            "ok jarvis",
            "hi jarvis",
            "hello jarvis",
            "a jarvis",
            "hey jarvish",
            "hey jarves",
            "hey jarviz",
            "hey javis",
            "hey service",
            "ok service",
            "jarvis",
            "jarvish",
            "jarves",
            "jarviz",
            "javis",
            "हे जार्विस",
            "ओके जार्विस",
            "जार्विस",
            "जारविस"
        )

        @Volatile
        var keepWakeWordActive: Boolean = false

        @Volatile
        var isAssistantSpeaking: Boolean = false

        @Volatile
        var isAppInForeground: Boolean = false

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
            runCatching {
                context.startService(Intent(context, JarvisVoiceService::class.java).apply {
                    action = ACTION_STOP_SERVICE
                })
            }
        }

        fun setAppInForeground(context: Context, inForeground: Boolean) {
            isAppInForeground = inForeground
            if (_listeningMode.value == VoiceListeningMode.OFF && !keepWakeWordActive) return
            runCatching {
                context.startService(Intent(context, JarvisVoiceService::class.java).apply {
                    action = ACTION_UPDATE_FOREGROUND_STATE
                    putExtra(EXTRA_IN_FOREGROUND, inForeground)
                })
            }
        }

        fun updateOverlay(
            context: Context,
            status: String,
            query: String? = null,
            reply: String? = null,
            accentHex: String = "#00E5FF",
            autoCollapseMs: Long = 0L
        ) {
            if (isAppInForeground) return
            if (_listeningMode.value == VoiceListeningMode.OFF && !keepWakeWordActive) return
            runCatching {
                context.startService(Intent(context, JarvisVoiceService::class.java).apply {
                    action = ACTION_UPDATE_OVERLAY
                    putExtra(EXTRA_OVERLAY_STATUS, status)
                    if (query != null) putExtra(EXTRA_OVERLAY_QUERY, query)
                    if (reply != null) putExtra(EXTRA_OVERLAY_REPLY, reply)
                    putExtra(EXTRA_OVERLAY_ACCENT, accentHex)
                    putExtra(EXTRA_OVERLAY_AUTOCOLLAPSE_MS, autoCollapseMs)
                })
            }
        }
    }
}
