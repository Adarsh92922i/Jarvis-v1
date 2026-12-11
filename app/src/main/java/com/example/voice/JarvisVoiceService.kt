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
import org.vosk.Recognizer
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
    private var wakeJob: Job? = null
    private var overlayManager: JarvisOverlayManager? = null
    private var fallbackDeviceController: DeviceActionController? = null
    private var voskManager: VoskWakeWordManager? = null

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
        voskManager = VoskWakeWordManager(applicationContext)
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
                _wakeWordSetupStatus.value = null
                _rmsLevel.value = 0f
                stopWakeMonitor()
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
            ACTION_COLLAPSE_OVERLAY -> {
                mainHandler.removeCallbacks(autoCollapseRunnable)
                refreshOverlayIdleState()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        currentMode = VoiceListeningMode.OFF
        _listeningMode.value = VoiceListeningMode.OFF
        _wakeWordSetupStatus.value = null
        _rmsLevel.value = 0f
        stopWakeMonitor()
        serviceScope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            overlayManager?.hideAll()
            runCatching {
                speechRecognizer?.destroy()
                speechRecognizer = null
            }
            voskManager?.releaseModel()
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
            stopWakeMonitor()
            mainHandler.post(startRecognizerRunnable)
        } else if (mode == VoiceListeningMode.WAKE_WORD_STANDBY) {
            cancelRecognizer()
            startOfflineWakeWordMonitor(initialCooldownMs = 250L)
        }
    }

    private fun stopListeningInternal() {
        currentMode = VoiceListeningMode.OFF
        _listeningMode.value = VoiceListeningMode.OFF
        _partialTranscript.value = ""
        _wakeWordSetupStatus.value = null
        _rmsLevel.value = 0f
        stopWakeMonitor()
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

    private fun stopWakeMonitor() {
        wakeJob?.cancel()
        wakeJob = null
    }

    /**
     * 100% offline, completely silent Vosk keyword-spotting standby loop.
     * Never invokes Android SpeechRecognizer (so NEVER beeps or steals audio focus)
     * until the user actually says "Hey JARVIS".
     */
    @SuppressLint("MissingPermission")
    private fun startOfflineWakeWordMonitor(initialCooldownMs: Long = 450L) {
        stopWakeMonitor()
        if (currentMode != VoiceListeningMode.WAKE_WORD_STANDBY) return

        wakeJob = serviceScope.launch {
            if (initialCooldownMs > 0L) delay(initialCooldownMs)
            if (!isActive || currentMode != VoiceListeningMode.WAKE_WORD_STANDBY || isRecognizerActive) return@launch

            val manager = voskManager ?: return@launch
            if (!manager.isModelReady()) {
                _wakeWordSetupStatus.value = "Preparing offline \"Hey JARVIS\" wake core..."
                updateNotification("Downloading offline wake core...")
            }

            val modelRes = manager.ensureModelLoaded { pct ->
                _wakeWordSetupStatus.value = "Downloading offline \"Hey JARVIS\" core ($pct%)..."
                updateNotification("Downloading offline wake core: $pct%")
            }
            _wakeWordSetupStatus.value = null

            val model = modelRes.getOrElse { err ->
                Log.e(TAG, "Offline wake model unavailable", err)
                keepWakeWordActive = false
                _events.tryEmit(
                    VoiceEvent.Error(
                        "Offline \"Hey JARVIS\" wake core needs internet once to download (36 MB): ${err.localizedMessage ?: "Download failed"}"
                    )
                )
                stopListeningInternal()
                stopSelf()
                return@launch
            }

            if (!isActive || currentMode != VoiceListeningMode.WAKE_WORD_STANDBY || isRecognizerActive) return@launch
            updateNotification("Standby: Say \"Hey JARVIS\"")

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
            var recognizer: Recognizer? = null
            var detectedWake = false

            try {
                recognizer = manager.createWakeRecognizer(model)
                recorder = createBestAudioRecord(sampleRate, maxOf(minBuf * 2, 8192))
                if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                    Log.w(TAG, "AudioRecord failed to initialize.")
                    recorder?.release()
                    return@launch
                }

                recorder.startRecording()
                val buffer = ShortArray(2048) // ~128ms chunks
                var wasAssistantSpeaking = false

                while (isActive && currentMode == VoiceListeningMode.WAKE_WORD_STANDBY && !isRecognizerActive) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read <= 0) {
                        delay(40L)
                        continue
                    }

                    // Keep waveform gently responsive while silent in standby
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = buffer[i].toDouble()
                        sumSq += s * s
                    }
                    val rms = sqrt(sumSq / read)
                    _rmsLevel.value = ((rms - 100.0) / 1800.0).toFloat().coerceIn(0f, 1f)

                    // Pause Vosk decoding while JARVIS is speaking via TTS so it never self-triggers
                    if (isAssistantSpeaking) {
                        wasAssistantSpeaking = true
                        continue
                    } else if (wasAssistantSpeaking) {
                        wasAssistantSpeaking = false
                        runCatching { recognizer.reset() }
                    }

                    val isFinal = recognizer.acceptWaveForm(buffer, read)
                    val json = if (isFinal) recognizer.result else recognizer.partialResult
                    val hit = manager.extractWakePhrase(json, isFinal = isFinal)
                    if (hit != null) {
                        Log.i(TAG, "Offline Vosk detected wake phrase: '$hit'")
                        detectedWake = true
                        break
                    }
                }
            } catch (se: SecurityException) {
                Log.e(TAG, "Microphone permission denied for wake listener", se)
                _events.tryEmit(VoiceEvent.Error("Microphone permission is required for voice control."))
                return@launch
            } catch (e: Exception) {
                Log.w(TAG, "Offline wake loop interrupted", e)
            } finally {
                _rmsLevel.value = 0f
                runCatching {
                    recorder?.stop()
                    recorder?.release()
                }
                runCatching { recognizer?.close() }
            }

            if (detectedWake && isActive && currentMode == VoiceListeningMode.WAKE_WORD_STANDBY && !isRecognizerActive) {
                // Hand microphone cleanly to SpeechRecognizer for single-turn command capture
                delay(60L)
                currentMode = VoiceListeningMode.ACTIVE_COMMAND
                _listeningMode.value = VoiceListeningMode.ACTIVE_COMMAND
                _events.tryEmit(VoiceEvent.WakeWordTriggered)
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
                mainHandler.post(startRecognizerRunnable)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createBestAudioRecord(sampleRate: Int, bufferSize: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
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
        if (currentMode != VoiceListeningMode.ACTIVE_COMMAND || isRecognizerActive) return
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
                    cancelRecognizer()
                    handleRecognizerError(error)
                }

                override fun onResults(results: Bundle?) {
                    _rmsLevel.value = 0f
                    isRecognizerActive = false
                    cancelRecognizer()
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    _partialTranscript.value = ""
                    handleActiveCommandMatches(matches)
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
                        if (!isAppInForeground) {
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
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            }
            recognizer.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start SpeechRecognizer", e)
            isRecognizerActive = false
            cancelRecognizer()
            returnToStandbyOrStop(cooldownMs = 1200L)
        }
    }

    private fun handleActiveCommandMatches(matches: List<String>) {
        val raw = matches.firstOrNull()?.trim().orEmpty()
        if (raw.isBlank()) {
            returnToStandbyOrStop(cooldownMs = 700L)
            return
        }

        // Strip trailing wake phrase if the user repeated "Hey JARVIS ..." right as STT started
        val cleaned = stripWakePrefixIfPresent(raw)
        val lower = cleaned.lowercase()

        if (lower == "stop" || lower == "stop speaking" || lower == "रुको" || lower == "बंद करो") {
            _events.tryEmit(VoiceEvent.StopSpeechRequested)
            returnToStandbyOrStop(cooldownMs = 900L)
            return
        }

        if (cleaned.isNotBlank()) {
            if (!isAppInForeground) {
                mainHandler.removeCallbacks(autoCollapseRunnable)
                overlayManager?.showExpandedCard(
                    status = "THINKING",
                    query = cleaned,
                    reply = "Processing...",
                    accentHex = "#7C4DFF"
                )
            }
            dispatchCommand(cleaned)
        }
        returnToStandbyOrStop(cooldownMs = 1200L)
    }

    private fun stripWakePrefixIfPresent(text: String): String {
        val regex = Regex("^(?i)(?:hey|ok|hi|hello)?\\s*(?:jarvis|jarvish|jarves|javis)[,\\s.!?]*")
        val stripped = text.replaceFirst(regex, "").trim()
        return stripped.ifBlank { text }
    }

    private fun dispatchCommand(commandText: String) {
        if (_events.subscriptionCount.value > 0) {
            _events.tryEmit(VoiceEvent.CommandRecognized(commandText))
            return
        }
        val lower = commandText.lowercase()
        val controller = fallbackDeviceController
        val isMediaScrollNext = ("scroll" in lower || "swipe" in lower || "next" in lower || "agla" in lower) &&
            ("reel" in lower || "short" in lower || "youtube" in lower || "yt" in lower ||
                "video" in lower || "down" in lower || "up" in lower) &&
            "scroll up" !in lower && "swipe down" !in lower && "prev" !in lower && "pichla" !in lower
        val isMediaScrollPrev = "previous reel" in lower || "previous short" in lower || "prev reel" in lower ||
            "scroll up" in lower || "swipe down" in lower || "pichla" in lower
        val isTakePhoto = "click photo" in lower || "click a photo" in lower || "take photo" in lower ||
            "take a photo" in lower || "take picture" in lower || "selfie" in lower ||
            "photo click" in lower || "photo khicho" in lower

        if (isMediaScrollNext || isMediaScrollPrev || "pause" in lower || "resume" in lower || "like" in lower) {
            mainHandler.removeCallbacks(autoCollapseRunnable)
            refreshOverlayIdleState()
        }

        val quickResult: DeviceActionResult? = when {
            controller == null -> null
            isMediaScrollPrev -> controller.performMediaGesture("previous")
            isMediaScrollNext -> controller.performMediaGesture("next")
            "pause" in lower || "resume" in lower -> controller.performMediaGesture("pause_resume")
            "like" in lower -> controller.performMediaGesture("like")
            isTakePhoto -> controller.takePhotoWithCamera(useFrontCamera = "selfie" in lower || "front" in lower)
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
            val isScrollExecuted = quickResult is DeviceActionResult.Executed &&
                (isMediaScrollNext || isMediaScrollPrev)
            if (!isAppInForeground && !isScrollExecuted) {
                overlayManager?.showExpandedCard(
                    status = if (quickResult is DeviceActionResult.Executed) "DONE" else "ACTION NEEDED",
                    query = commandText,
                    reply = replyMsg,
                    accentHex = if (quickResult is DeviceActionResult.Executed) "#00E676" else "#FFAB00"
                )
                scheduleOverlayCollapse(4500L)
            }
        } else {
            runCatching {
                val launch = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(EXTRA_PENDING_VOICE_COMMAND, commandText)
                }
                startActivity(launch)
            }
        }
    }

    private fun handleRecognizerError(errorCode: Int) {
        if (currentMode == VoiceListeningMode.OFF) return
        when (errorCode) {
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                if (!isAppInForeground) {
                    overlayManager?.updateCardIfExpanded(
                        status = "STANDBY",
                        query = null,
                        reply = "Didn't hear a command. Say \"Hey JARVIS\" anytime.",
                        accentHex = "#00E5FF"
                    )
                    scheduleOverlayCollapse(2500L)
                }
                returnToStandbyOrStop(cooldownMs = 700L)
            }
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                consecutiveErrors++
                returnToStandbyOrStop(cooldownMs = (900L * consecutiveErrors).coerceAtMost(3000L))
            }
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                _events.tryEmit(VoiceEvent.Error("Microphone permission is required for voice control."))
                stopListeningInternal()
                stopSelf()
            }
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                consecutiveErrors++
                if (consecutiveErrors > 2) {
                    _events.tryEmit(VoiceEvent.Error("Speech recognition network unavailable."))
                }
                returnToStandbyOrStop(cooldownMs = 1500L)
            }
            else -> {
                if (!keepWakeWordActive) {
                    _events.tryEmit(VoiceEvent.Error("Could not capture speech clearly. Tap the orb to retry."))
                    stopListeningInternal()
                    stopSelf()
                } else {
                    returnToStandbyOrStop(cooldownMs = 1000L)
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
            startOfflineWakeWordMonitor(initialCooldownMs = cooldownMs)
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
        const val ACTION_COLLAPSE_OVERLAY = "com.example.voice.COLLAPSE_OVERLAY"

        const val EXTRA_LANGUAGE_TAG = "extra_language_tag"
        const val EXTRA_IN_FOREGROUND = "extra_in_foreground"
        const val EXTRA_OVERLAY_STATUS = "extra_overlay_status"
        const val EXTRA_OVERLAY_QUERY = "extra_overlay_query"
        const val EXTRA_OVERLAY_REPLY = "extra_overlay_reply"
        const val EXTRA_OVERLAY_ACCENT = "extra_overlay_accent"
        const val EXTRA_OVERLAY_AUTOCOLLAPSE_MS = "extra_overlay_autocollapse_ms"
        const val EXTRA_PENDING_VOICE_COMMAND = "extra_pending_voice_command"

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

        private val _wakeWordSetupStatus = MutableStateFlow<String?>(null)
        val wakeWordSetupStatus: StateFlow<String?> = _wakeWordSetupStatus.asStateFlow()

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

        fun collapseOverlayNow(context: Context) {
            if (_listeningMode.value == VoiceListeningMode.OFF && !keepWakeWordActive) return
            runCatching {
                context.startService(Intent(context, JarvisVoiceService::class.java).apply {
                    action = ACTION_COLLAPSE_OVERLAY
                })
            }
        }
    }
}
