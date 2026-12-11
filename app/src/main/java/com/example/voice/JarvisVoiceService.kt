package com.example.voice

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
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
private const val LEGACY_CHANNEL_ID = "jarvis_voice_channel"
private const val CHANNEL_ID = "jarvis_voice_minimized_v2"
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
    private var fallbackCommandJob: Job? = null
    private var overlayManager: JarvisOverlayManager? = null
    private var fallbackDeviceController: DeviceActionController? = null
    private var voskManager: VoskWakeWordManager? = null
    private var audioManager: AudioManager? = null
    private var powerManager: PowerManager? = null
    private var keyguardManager: KeyguardManager? = null
    private var standbyWakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private val prefs by lazy {
        applicationContext.getSharedPreferences(VOICE_PREFS_NAME, Context.MODE_PRIVATE)
    }

    @Volatile
    private var currentMode: VoiceListeningMode = VoiceListeningMode.OFF
    @Volatile
    private var isRecognizerActive: Boolean = false
    @Volatile
    private var pausedForAssistSheet: Boolean = false
    private var preferMicSource: Boolean = true
    private var languageTag: String = "en-IN"
    private var consecutiveErrors = 0
    @Volatile
    private var pendingBargeInCommand: String? = null

    private val startRecognizerRunnable = Runnable { startRecognizerOnce() }
    private val autoCollapseRunnable = Runnable { refreshOverlayIdleState() }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_SCREEN_ON || action == Intent.ACTION_USER_PRESENT) {
                if (keepWakeWordActive && !pausedForAssistSheet &&
                    currentMode == VoiceListeningMode.WAKE_WORD_STANDBY &&
                    (wakeJob == null || wakeJob?.isActive != true)
                ) {
                    Log.i(TAG, "Screen woke/unlocked; ensuring offline wake monitor is active")
                    startOfflineWakeWordMonitor(initialCooldownMs = 150L)
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(screenReceiver, filter)
            }
        }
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
        if (intent == null) {
            // Sticky restart after OEM process/memory cleanup
            if (prefs.getBoolean(PREF_WAKE_WORD_ACTIVE, false)) {
                keepWakeWordActive = true
                languageTag = prefs.getString(PREF_LANGUAGE_TAG, "en-IN") ?: "en-IN"
                promoteForeground("Standby: Say \"Hey JARVIS\"")
                startMode(VoiceListeningMode.WAKE_WORD_STANDBY)
                refreshOverlayIdleState()
            }
            return START_STICKY
        }

        when (intent.action) {
            ACTION_STOP_SERVICE -> {
                prefs.edit().putBoolean(PREF_WAKE_WORD_ACTIVE, false).apply()
                stopListeningInternal()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_WAKE_WORD -> {
                languageTag = intent.getStringExtra(EXTRA_LANGUAGE_TAG) ?: "en-IN"
                keepWakeWordActive = true
                prefs.edit()
                    .putBoolean(PREF_WAKE_WORD_ACTIVE, true)
                    .putString(PREF_LANGUAGE_TAG, languageTag)
                    .apply()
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
                abandonTransientSpeechFocus()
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
            ACTION_PAUSE_FOR_ASSIST -> {
                pausedForAssistSheet = true
                stopWakeMonitor()
                cancelRecognizer()
                overlayManager?.hideAll()
            }
            ACTION_RESUME_WAKE_WORD -> {
                pausedForAssistSheet = false
                if (keepWakeWordActive) {
                    promoteForeground("Standby: Say \"Hey JARVIS\"")
                    startMode(VoiceListeningMode.WAKE_WORD_STANDBY)
                    refreshOverlayIdleState()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { unregisterReceiver(screenReceiver) }
        currentMode = VoiceListeningMode.OFF
        _listeningMode.value = VoiceListeningMode.OFF
        _wakeWordSetupStatus.value = null
        _rmsLevel.value = 0f
        releaseStandbyWakeLock()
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
        val showBubble = prefs.getBoolean(PREF_SHOW_IDLE_BUBBLE, false)
        if (showBubble && keepWakeWordActive && currentMode != VoiceListeningMode.OFF && manager.canDrawOverlays()) {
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
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure { err ->
            Log.w(TAG, "Unable to promote foreground microphone service", err)
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireStandbyWakeLock() {
        val pm = powerManager ?: return
        runCatching {
            val lock = standbyWakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "Jarvis:WakeWordStandby"
            ).apply {
                setReferenceCounted(false)
                standbyWakeLock = this
            }
            if (!lock.isHeld) {
                lock.acquire()
            }
        }
    }

    private fun releaseStandbyWakeLock() {
        runCatching {
            standbyWakeLock?.let { if (it.isHeld) it.release() }
        }
    }

    private fun isDeviceLockedOrScreenOff(): Boolean {
        val locked = keyguardManager?.isKeyguardLocked == true
        val screenInteractive = powerManager?.isInteractive != false
        return locked || !screenInteractive
    }

    @Suppress("DEPRECATION")
    private fun wakeDisplayBriefly() {
        val pm = powerManager ?: return
        runCatching {
            val screenLock = pm.newWakeLock(
                PowerManager.FULL_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "Jarvis:WakeScreenPrompt"
            )
            screenLock.acquire(5000L)
        }
    }

    private fun launchGeminiAssistSheet(prefillQuery: String? = null) {
        if (isDeviceLockedOrScreenOff()) {
            wakeDisplayBriefly()
        }
        runCatching {
            val assistIntent = Intent(this, JarvisAssistActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
                if (!prefillQuery.isNullOrBlank()) {
                    putExtra(JarvisAssistActivity.EXTRA_PREFILL_QUERY, prefillQuery)
                }
            }
            startActivity(assistIntent)
        }.onFailure { err ->
            Log.w(TAG, "Could not launch JarvisAssistActivity", err)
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

        currentMode = mode
        _listeningMode.value = mode
        consecutiveErrors = 0
        mainHandler.removeCallbacks(startRecognizerRunnable)

        if (mode == VoiceListeningMode.ACTIVE_COMMAND) {
            stopWakeMonitor()
            requestTransientSpeechFocus()
            if (SpeechRecognizer.isRecognitionAvailable(this)) {
                mainHandler.post(startRecognizerRunnable)
            } else {
                startVoskCommandFallback()
            }
        } else if (mode == VoiceListeningMode.WAKE_WORD_STANDBY) {
            pausedForAssistSheet = false
            pendingBargeInCommand = null
            abandonTransientSpeechFocus()
            cancelRecognizer()
            acquireStandbyWakeLock()
            startOfflineWakeWordMonitor(initialCooldownMs = 200L)
        }
    }

    private fun stopListeningInternal() {
        currentMode = VoiceListeningMode.OFF
        _listeningMode.value = VoiceListeningMode.OFF
        _partialTranscript.value = ""
        _wakeWordSetupStatus.value = null
        _rmsLevel.value = 0f
        pendingBargeInCommand = null
        releaseStandbyWakeLock()
        stopWakeMonitor()
        fallbackCommandJob?.cancel()
        fallbackCommandJob = null
        abandonTransientSpeechFocus()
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

    private fun requestTransientSpeechFocus() {
        val am = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(attrs)
                    .setWillPauseWhenDucked(true)
                    .build()
                audioFocusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    null,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
                )
            }
        }
    }

    private fun abandonTransientSpeechFocus() {
        val am = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        }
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

            var detectedWake = false
            val boostBuffer = ShortArray(2048)
            val dspState = VoskWakeWordManager.AudioPreprocessState()
            val ringChunks = Array(3) { ShortArray(2048) }
            val ringLengths = IntArray(3)
            var ringWriteIdx = 0
            var ringStored = 0

            // Self-healing monitor loop: automatically recovers & flips AudioSource if OEM pauses mic
            while (isActive && currentMode == VoiceListeningMode.WAKE_WORD_STANDBY && !isRecognizerActive && !pausedForAssistSheet) {
                var recorder: AudioRecord? = null
                var recognizer: Recognizer? = null
                var noiseSuppressor: NoiseSuppressor? = null
                var echoCanceler: AcousticEchoCanceler? = null
                var automaticGainControl: AutomaticGainControl? = null
                var switchAudioSourceAndRetry = false

                try {
                    recognizer = manager.createWakeRecognizer(model)
                    val initialMusicActive = audioManager?.isMusicActive == true || isAssistantSpeaking
                    val (createdRecorder, usedVoiceRecSource) = createBestAudioRecordWithInfo(
                        sampleRate = sampleRate,
                        bufferSize = maxOf(minBuf * 2, 8192),
                        mediaOrSpeechActive = initialMusicActive
                    )
                    recorder = createdRecorder
                    if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                        Log.w(TAG, "AudioRecord failed to initialize; retrying alternate source...")
                        recorder?.release()
                        preferMicSource = !preferMicSource
                        delay(1200L)
                        continue
                    }

                    val sessionId = recorder.audioSessionId
                    if (NoiseSuppressor.isAvailable()) {
                        noiseSuppressor = runCatching {
                            NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                        }.getOrNull()
                    }
                    if (AcousticEchoCanceler.isAvailable()) {
                        echoCanceler = runCatching {
                            AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
                        }.getOrNull()
                    }
                    if (AutomaticGainControl.isAvailable()) {
                        automaticGainControl = runCatching {
                            AutomaticGainControl.create(sessionId)?.apply { enabled = true }
                        }.getOrNull()
                    }

                    recorder.startRecording()
                    val buffer = ShortArray(2048) // ~128ms chunks
                    var wasAssistantSpeaking = false
                    var lastResetElapsed = SystemClock.elapsedRealtime()
                    var consecutiveZeroChunks = 0
                    var consecutiveMediaChunksOnMic = 0
                    var notifiedZeroMic = false
                    ringStored = 0
                    ringWriteIdx = 0

                    while (isActive && currentMode == VoiceListeningMode.WAKE_WORD_STANDBY && !isRecognizerActive && !pausedForAssistSheet) {
                        val read = recorder.read(buffer, 0, buffer.size)
                        if (read <= 0) {
                            consecutiveZeroChunks++
                            if (consecutiveZeroChunks >= 25) {
                                switchAudioSourceAndRetry = true
                                break
                            }
                            delay(40L)
                            continue
                        }

                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val s = buffer[i].toDouble()
                            sumSq += s * s
                        }
                        val rawRms = sqrt(sumSq / read)
                        _rmsLevel.value = ((rawRms - 80.0) / 1600.0).toFloat().coerceIn(0f, 1f)

                        if (rawRms < 0.5) {
                            consecutiveZeroChunks++
                            if (consecutiveZeroChunks == 24) {
                                preferMicSource = !preferMicSource
                                switchAudioSourceAndRetry = true
                                break
                            }
                            if (consecutiveZeroChunks >= 48 && !notifiedZeroMic) {
                                notifiedZeroMic = true
                                Log.w(TAG, "Background mic delivering zeros (mic paused by OEM/call)")
                                updateNotification("Mic paused by system — tap Assist shortcut")
                            }
                        } else {
                            if (notifiedZeroMic) {
                                notifiedZeroMic = false
                                updateNotification("Standby: Say \"Hey JARVIS\"")
                            }
                            consecutiveZeroChunks = 0
                        }

                        val musicPlaying = audioManager?.isMusicActive == true
                        val assistantSpeakingNow = isAssistantSpeaking

                        // If user opens Reels/Shorts while standby was using raw MIC, switch to VOICE_RECOGNITION for cleaner speaker rejection
                        if (musicPlaying && !assistantSpeakingNow && !usedVoiceRecSource) {
                            consecutiveMediaChunksOnMic++
                            if (consecutiveMediaChunksOnMic >= 8) {
                                switchAudioSourceAndRetry = true
                                break
                            }
                        } else {
                            consecutiveMediaChunksOnMic = 0
                        }

                        val now = SystemClock.elapsedRealtime()
                        if (assistantSpeakingNow != wasAssistantSpeaking) {
                            wasAssistantSpeaking = assistantSpeakingNow
                            lastResetElapsed = now
                            ringStored = 0
                            runCatching { recognizer.reset() }
                        }

                        // Cut sub-270Hz loudspeaker boom from Reels/Shorts or TTS and boost filtered voice energy
                        val filteredRms = VoskWakeWordManager.preprocessPcmForWake(
                            source = buffer,
                            dest = boostBuffer,
                            length = read,
                            suppressSpeakerBass = musicPlaying || assistantSpeakingNow,
                            state = dspState
                        )

                        // Save chunk into 3-slot sliding ring buffer before decoding
                        boostBuffer.copyInto(ringChunks[ringWriteIdx], destinationOffset = 0, startIndex = 0, endIndex = read)
                        ringLengths[ringWriteIdx] = read
                        val justWrittenIdx = ringWriteIdx
                        ringWriteIdx = (ringWriteIdx + 1) % ringChunks.size
                        ringStored = minOf(ringStored + 1, ringChunks.size)

                        val isFinal = recognizer.acceptWaveForm(boostBuffer, read)
                        val json = if (isFinal) recognizer.result else recognizer.partialResult

                        if (assistantSpeakingNow) {
                            // Live mid-speech barge-in monitoring while JARVIS is speaking!
                            if (now - lastSpeechStartedElapsed >= 180L) {
                                val hasAecOrHeadset = (echoCanceler?.enabled == true) || isHeadsetOrBluetoothConnected()
                                val bargeIn = manager.evaluateBargeIn(
                                    jsonText = json,
                                    spokenReplyLower = currentSpokenReplyNormalized,
                                    isFinal = isFinal,
                                    hasAecOrHeadset = hasAecOrHeadset,
                                    speechEnergyRms = filteredRms
                                )
                                if (bargeIn != null) {
                                    Log.i(TAG, "Barge-in triggered mid-speech: action=${bargeIn.action}, rem='${bargeIn.commandRemainder}'")
                                    isAssistantSpeaking = false
                                    currentSpokenReplyNormalized = ""
                                    _events.tryEmit(VoiceEvent.StopSpeechRequested)
                                    if (bargeIn.action == VoskWakeWordManager.BargeInAction.STOP_SPEECH_ONLY) {
                                        lastResetElapsed = now
                                        ringStored = 0
                                        runCatching { recognizer.reset() }
                                        if (!isAppInForeground) {
                                            mainHandler.post {
                                                overlayManager?.updateCardIfExpanded(
                                                    status = "STANDBY",
                                                    query = null,
                                                    reply = "Stopped. Say \"Hey JARVIS\" anytime.",
                                                    accentHex = "#00E5FF"
                                                )
                                                scheduleOverlayCollapse(2200L)
                                            }
                                        }
                                        continue
                                    } else {
                                        pendingBargeInCommand = bargeIn.commandRemainder.takeIf { it.isNotBlank() }
                                        detectedWake = true
                                        break
                                    }
                                }
                            }
                        } else {
                            val hit = manager.extractWakePhrase(json, isFinal = isFinal)
                            if (hit != null) {
                                Log.i(TAG, "Offline Vosk detected wake phrase: '$hit'")
                                pendingBargeInCommand = null
                                detectedWake = true
                                break
                            }
                        }

                        // Prevent Reels dialogue / lyrics or TTS echo from bloating Vosk's beam search
                        if (isFinal) {
                            lastResetElapsed = now
                            ringStored = 0
                        } else {
                            val partialTxt = manager.extractSpokenCommandText(json, isFinal = false)
                            val wordCount = partialTxt.split(' ').count { it.isNotBlank() }
                            val resetWindowMs = if (musicPlaying || assistantSpeakingNow) 3_000L else 5_000L
                            val shouldReset = (now - lastResetElapsed >= resetWindowMs) ||
                                (wordCount >= 8 && now - lastResetElapsed >= 1_200L)
                            if (shouldReset) {
                                lastResetElapsed = now
                                runCatching {
                                    recognizer.reset()
                                    // Replay up to 2 prior chunks (~256ms) so a wake word crossing a reset boundary stays intact
                                    val replayCount = (ringStored - 1).coerceIn(0, 2)
                                    if (replayCount > 0) {
                                        val oldestIdx = (justWrittenIdx - replayCount + ringChunks.size) % ringChunks.size
                                        for (offset in 0 until replayCount) {
                                            val idx = (oldestIdx + offset) % ringChunks.size
                                            val len = ringLengths[idx]
                                            if (len > 0) recognizer.acceptWaveForm(ringChunks[idx], len)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (se: SecurityException) {
                    Log.e(TAG, "Microphone permission denied for wake listener", se)
                    _events.tryEmit(VoiceEvent.Error("Microphone permission is required for voice control."))
                    return@launch
                } catch (e: Exception) {
                    Log.w(TAG, "Offline wake loop interrupted; recovering", e)
                    switchAudioSourceAndRetry = true
                } finally {
                    _rmsLevel.value = 0f
                    runCatching { noiseSuppressor?.release() }
                    runCatching { echoCanceler?.release() }
                    runCatching { automaticGainControl?.release() }
                    runCatching {
                        recorder?.stop()
                        recorder?.release()
                    }
                    runCatching { recognizer?.close() }
                }

                if (detectedWake) break
                if (!switchAudioSourceAndRetry) break
                delay(if (audioManager?.isMusicActive == true) 120L else 600L)
            }

            if (detectedWake && isActive && currentMode == VoiceListeningMode.WAKE_WORD_STANDBY && !isRecognizerActive && !pausedForAssistSheet) {
                // Pause/duck Instagram/YouTube/TTS audio immediately & give audio HAL 160ms to release AudioRecord
                _events.tryEmit(VoiceEvent.WakeWordTriggered)
                requestTransientSpeechFocus()
                delay(160L)
                updateNotification("Yes Sir, listening...")

                // Lock screen OR missing overlay permission -> pop Gemini-style JarvisAssistActivity directly!
                val useAssistActivity = isDeviceLockedOrScreenOff() ||
                    (!isAppInForeground && overlayManager?.canDrawOverlays() != true)

                if (useAssistActivity) {
                    val prefill = pendingBargeInCommand
                    pendingBargeInCommand = null
                    mainHandler.post {
                        launchGeminiAssistSheet(prefillQuery = prefill)
                    }
                    return@launch
                }

                currentMode = VoiceListeningMode.ACTIVE_COMMAND
                _listeningMode.value = VoiceListeningMode.ACTIVE_COMMAND
                mainHandler.post {
                    if (!isAppInForeground) {
                        mainHandler.removeCallbacks(autoCollapseRunnable)
                        overlayManager?.showExpandedCard(
                            status = "LISTENING",
                            query = pendingBargeInCommand ?: "",
                            reply = "Yes Sir, listening...",
                            accentHex = "#00E5FF"
                        )
                    }
                    if (SpeechRecognizer.isRecognitionAvailable(this@JarvisVoiceService)) {
                        startRecognizerOnce()
                    } else {
                        startVoskCommandFallback()
                    }
                }
            }
        }
    }

    private fun isHeadsetOrBluetoothConnected(): Boolean {
        val am = audioManager ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { dev ->
                    dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        dev.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }
            } else {
                @Suppress("DEPRECATION")
                am.isWiredHeadsetOn || am.isBluetoothA2dpOn || am.isBluetoothScoOn
            }
        }.getOrDefault(false)
    }

    private fun applyAdaptiveSoftGain(
        source: ShortArray,
        scratch: ShortArray,
        length: Int,
        rms: Double
    ): ShortArray {
        if (rms < 20.0 || rms >= 1500.0) return source
        val gain = (2000.0 / rms).coerceIn(1.2, 4.0)
        for (i in 0 until length) {
            val boosted = (source[i] * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            scratch[i] = boosted.toShort()
        }
        return scratch
    }

    @SuppressLint("MissingPermission")
    private fun createBestAudioRecord(sampleRate: Int, bufferSize: Int): AudioRecord? {
        return createBestAudioRecordWithInfo(
            sampleRate = sampleRate,
            bufferSize = bufferSize,
            mediaOrSpeechActive = audioManager?.isMusicActive == true || isAssistantSpeaking
        ).first
    }

    @SuppressLint("MissingPermission")
    private fun createBestAudioRecordWithInfo(
        sampleRate: Int,
        bufferSize: Int,
        mediaOrSpeechActive: Boolean
    ): Pair<AudioRecord?, Boolean> {
        val sources = if (mediaOrSpeechActive || !preferMicSource) {
            intArrayOf(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC
            )
        } else {
            intArrayOf(
                MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.VOICE_RECOGNITION
            )
        }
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
                return rec to (src == MediaRecorder.AudioSource.VOICE_RECOGNITION)
            }
            rec?.release()
        }
        return null to false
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
        pendingBargeInCommand = null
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

        val isGestureAction = isMediaScrollNext || isMediaScrollPrev || "pause" in lower || "resume" in lower || "like" in lower
        if (isGestureAction) {
            mainHandler.removeCallbacks(autoCollapseRunnable)
            refreshOverlayIdleState()
            if (controller != null) {
                mainHandler.postDelayed({
                    when {
                        isMediaScrollPrev -> controller.performMediaGesture("previous")
                        isMediaScrollNext -> controller.performMediaGesture("next")
                        "pause" in lower || "resume" in lower -> controller.performMediaGesture("pause_resume")
                        "like" in lower -> controller.performMediaGesture("like")
                    }
                }, 160L)
                return
            }
        }

        val quickResult: DeviceActionResult? = when {
            controller == null -> null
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
            if (!isAppInForeground) {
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
                val bargeInFollowUp = pendingBargeInCommand
                pendingBargeInCommand = null
                if (!bargeInFollowUp.isNullOrBlank()) {
                    handleActiveCommandMatches(listOf(bargeInFollowUp))
                    return
                }
                abandonTransientSpeechFocus()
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
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_AUDIO,
            SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                // Fallback to offline Vosk command capture if background SpeechRecognizer is blocked by OEM ROM
                consecutiveErrors++
                if (!isAppInForeground && consecutiveErrors <= 1) {
                    startVoskCommandFallback()
                } else {
                    abandonTransientSpeechFocus()
                    if (!isAppInForeground) {
                        overlayManager?.updateCardIfExpanded(
                            status = "MIC BUSY",
                            query = null,
                            reply = "Tap the floating J orb or Speak button to retry.",
                            accentHex = "#FFAB00"
                        )
                        scheduleOverlayCollapse(3000L)
                    }
                    returnToStandbyOrStop(cooldownMs = 1200L)
                }
            }
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                abandonTransientSpeechFocus()
                _events.tryEmit(VoiceEvent.Error("Microphone permission is required for voice control."))
                stopListeningInternal()
                stopSelf()
            }
            else -> {
                abandonTransientSpeechFocus()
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

    @SuppressLint("MissingPermission")
    private fun startVoskCommandFallback() {
        fallbackCommandJob?.cancel()
        fallbackCommandJob = serviceScope.launch {
            val manager = voskManager
            val modelRes = manager?.ensureModelLoaded {}
            val model = modelRes?.getOrNull()
            if (manager == null || model == null) {
                abandonTransientSpeechFocus()
                returnToStandbyOrStop(cooldownMs = 1000L)
                return@launch
            }

            if (!isAppInForeground) {
                overlayManager?.showExpandedCard(
                    status = "LISTENING (OFFLINE)",
                    query = "",
                    reply = "Listening offline... speak your command",
                    accentHex = "#00E5FF"
                )
            }

            delay(140L)
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            var recorder: AudioRecord? = null
            var recognizer: Recognizer? = null
            var finalCommand = ""

            try {
                recognizer = manager.createWakeRecognizer(model)
                recorder = createBestAudioRecord(sampleRate, maxOf(minBuf * 2, 8192))
                if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                    recorder?.release()
                    return@launch
                }
                recorder.startRecording()
                val buf = ShortArray(2048)
                val boostBuf = ShortArray(2048)
                val startMs = SystemClock.elapsedRealtime()
                var lastSpeechMs = startMs
                var heardAnySpeech = false
                var zeroChunks = 0

                while (isActive && SystemClock.elapsedRealtime() - startMs < 5500L) {
                    val read = recorder.read(buf, 0, buf.size)
                    if (read <= 0) {
                        delay(40L)
                        continue
                    }
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = buf[i].toDouble()
                        sumSq += s * s
                    }
                    val rms = sqrt(sumSq / read)
                    _rmsLevel.value = ((rms - 80.0) / 1600.0).toFloat().coerceIn(0f, 1f)
                    if (rms < 0.5) {
                        zeroChunks++
                        if (zeroChunks >= 18) {
                            // OEM silenced background AudioRecord; switch to foreground translucent sheet cleanly
                            mainHandler.post { launchGeminiAssistSheet() }
                            return@launch
                        }
                    } else {
                        zeroChunks = 0
                    }
                    if (rms > 140.0) {
                        heardAnySpeech = true
                        lastSpeechMs = SystemClock.elapsedRealtime()
                    }

                    val boosted = applyAdaptiveSoftGain(buf, boostBuf, read, rms)
                    val isFinal = recognizer.acceptWaveForm(boosted, read)
                    val txt = manager.extractSpokenCommandText(
                        if (isFinal) recognizer.result else recognizer.partialResult,
                        isFinal = isFinal
                    )
                    if (txt.isNotBlank()) {
                        finalCommand = txt
                        if (!isAppInForeground) {
                            overlayManager?.updateCardIfExpanded(
                                status = "LISTENING",
                                query = txt,
                                reply = null,
                                accentHex = "#00E5FF"
                            )
                        }
                    }
                    if (isFinal && finalCommand.isNotBlank()) break
                    if (heardAnySpeech && SystemClock.elapsedRealtime() - lastSpeechMs > 1300L && finalCommand.isNotBlank()) {
                        break
                    }
                }
                if (finalCommand.isBlank()) {
                    finalCommand = manager.extractSpokenCommandText(recognizer.finalResult, isFinal = true)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Vosk fallback capture failed", e)
            } finally {
                _rmsLevel.value = 0f
                runCatching {
                    recorder?.stop()
                    recorder?.release()
                }
                runCatching { recognizer?.close() }
                abandonTransientSpeechFocus()
            }

            if (finalCommand.isNotBlank()) {
                mainHandler.post { handleActiveCommandMatches(listOf(finalCommand)) }
            } else {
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
        }
    }

    private fun returnToStandbyOrStop(cooldownMs: Long) {
        if (currentMode == VoiceListeningMode.OFF) return
        abandonTransientSpeechFocus()
        if (keepWakeWordActive) {
            currentMode = VoiceListeningMode.WAKE_WORD_STANDBY
            _listeningMode.value = VoiceListeningMode.WAKE_WORD_STANDBY
            updateNotification("Standby: Say \"Hey JARVIS\"")
            if (!isAppInForeground && overlayManager?.isExpanded() == false) {
                refreshOverlayIdleState()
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
            val nm = getSystemService(NotificationManager::class.java)
            runCatching { nm?.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.voice_channel_name),
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = getString(R.string.voice_channel_desc)
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
            }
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
        val hideIntent = PendingIntent.getActivity(
            this,
            2,
            buildChannelSettingsIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("JARVIS Standby")
            .setContentText(statusText)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentIntent(openAppIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Pause", stopIntent)
            .addAction(android.R.drawable.ic_menu_view, "Hide", hideIntent)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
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
        const val ACTION_PAUSE_FOR_ASSIST = "com.example.voice.PAUSE_FOR_ASSIST"
        const val ACTION_RESUME_WAKE_WORD = "com.example.voice.RESUME_WAKE_WORD"

        const val EXTRA_LANGUAGE_TAG = "extra_language_tag"
        const val EXTRA_IN_FOREGROUND = "extra_in_foreground"
        const val EXTRA_OVERLAY_STATUS = "extra_overlay_status"
        const val EXTRA_OVERLAY_QUERY = "extra_overlay_query"
        const val EXTRA_OVERLAY_REPLY = "extra_overlay_reply"
        const val EXTRA_OVERLAY_ACCENT = "extra_overlay_accent"
        const val EXTRA_OVERLAY_AUTOCOLLAPSE_MS = "extra_overlay_autocollapse_ms"
        const val EXTRA_PENDING_VOICE_COMMAND = "extra_pending_voice_command"
        private const val VOICE_PREFS_NAME = "jarvis_voice_prefs"
        private const val PREF_WAKE_WORD_ACTIVE = "pref_wake_word_active"
        private const val PREF_LANGUAGE_TAG = "pref_language_tag"
        private const val PREF_SHOW_IDLE_BUBBLE = "pref_show_idle_bubble"

        @Volatile
        var keepWakeWordActive: Boolean = false

        @Volatile
        var isAssistantSpeaking: Boolean = false

        @Volatile
        var currentSpokenReplyNormalized: String = ""

        @Volatile
        var lastSpeechStartedElapsed: Long = 0L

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

        fun isIdleBubbleEnabled(context: Context): Boolean {
            return context.applicationContext
                .getSharedPreferences(VOICE_PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(PREF_SHOW_IDLE_BUBBLE, false)
        }

        fun setIdleBubbleEnabled(context: Context, enabled: Boolean) {
            context.applicationContext
                .getSharedPreferences(VOICE_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(PREF_SHOW_IDLE_BUBBLE, enabled)
                .apply()
            collapseOverlayNow(context)
        }

        fun pauseForAssistSheet(context: Context) {
            if (_listeningMode.value == VoiceListeningMode.OFF && !keepWakeWordActive) return
            runCatching {
                context.startService(Intent(context, JarvisVoiceService::class.java).apply {
                    action = ACTION_PAUSE_FOR_ASSIST
                })
            }
        }

        fun resumeWakeWordAfterAssistSheet(context: Context) {
            if (!keepWakeWordActive) return
            runCatching {
                val intent = Intent(context, JarvisVoiceService::class.java).apply {
                    action = ACTION_RESUME_WAKE_WORD
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        private fun buildChannelSettingsIntent(context: Context): Intent {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = android.net.Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        }

        fun openVoiceNotificationSettings(context: Context) {
            runCatching {
                context.startActivity(buildChannelSettingsIntent(context))
            }
        }
    }
}
