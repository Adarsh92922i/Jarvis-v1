package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.LanguageMode
import com.example.data.model.OrbState
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.ui.JarvisViewModel
import com.example.ui.components.JarvisOrb
import com.example.ui.components.VoiceWaveformStrip
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.BorderCyan
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SurfaceNavy
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletAura
import com.example.voice.VoskWakeWordManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.vosk.Recognizer

@SuppressLint("MissingPermission")
@Composable
fun JarvisLiveScreen(
    viewModel: JarvisViewModel,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val profileState by viewModel.userProfileState.collectAsStateWithLifecycle()
    val profile = (profileState as? UiState.Success)?.data ?: UserProfile()
    val langTag = LanguageMode.fromString(profile.preferredLanguage).localeTag

    val liveTurns by viewModel.liveTurns.collectAsStateWithLifecycle()
    val liveStreaming by viewModel.liveStreamingReply.collectAsStateWithLifecycle()
    val isThinking by viewModel.isLiveThinking.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val speakingEnergy by viewModel.speakingEnergy.collectAsStateWithLifecycle()

    var isPaused by remember { mutableStateOf(false) }
    var isListeningNow by remember { mutableStateOf(false) }
    var livePartialCaption by remember { mutableStateOf("") }
    var liveRms by remember { mutableFloatStateOf(0f) }
    var quietRetryCount by remember { mutableIntStateOf(0) }
    var prevSpeaking by remember { mutableStateOf(false) }
    var recognizerRef by remember { mutableStateOf<SpeechRecognizer?>(null) }

    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val voskManager = remember { VoskWakeWordManager(context) }
    val listState = rememberLazyListState()

    fun stopSpeechRec() {
        isListeningNow = false
        liveRms = 0f
        runCatching {
            recognizerRef?.cancel()
            recognizerRef?.destroy()
        }
        recognizerRef = null
    }

    fun startSpeechListen() {
        if (isPaused || isListeningNow) return
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasMic || !SpeechRecognizer.isRecognitionAvailable(context)) return

        viewModel.stopSpeaking()
        runCatching {
            recognizerRef?.cancel()
            recognizerRef?.destroy()
        }
        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        recognizerRef = sr
        isListeningNow = true
        livePartialCaption = ""

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {
                quietRetryCount = 0
            }
            override fun onRmsChanged(rmsdB: Float) {
                liveRms = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                liveRms = 0f
            }
            override fun onError(error: Int) {
                stopSpeechRec()
                if (!isPaused && !isSpeaking && !isThinking &&
                    (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) &&
                    quietRetryCount < 1
                ) {
                    quietRetryCount++
                    mainHandler.postDelayed({ startSpeechListen() }, 250L)
                }
            }
            override fun onResults(results: Bundle?) {
                stopSpeechRec()
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                livePartialCaption = ""
                if (text.isNotBlank()) {
                    quietRetryCount = 0
                    viewModel.sendLiveTurn(text) {
                        if (!isPaused) {
                            mainHandler.postDelayed({ startSpeechListen() }, 250L)
                        }
                    }
                } else if (!isPaused) {
                    mainHandler.postDelayed({ startSpeechListen() }, 250L)
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                if (p.isNotBlank()) livePartialCaption = p
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        runCatching { sr.startListening(intent) }.onFailure { stopSpeechRec() }
    }

    BackHandler {
        stopSpeechRec()
        onClose()
    }

    DisposableEffect(Unit) {
        mainHandler.postDelayed({ startSpeechListen() }, 180L)
        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
            stopSpeechRec()
        }
    }

    // Scroll live transcript cleanly
    LaunchedEffect(liveTurns.size, liveStreaming, livePartialCaption) {
        val count = liveTurns.size + if (liveStreaming.isNotBlank()) 1 else 0
        if (count > 0) listState.animateScrollToItem((count - 1).coerceAtLeast(0))
    }

    // Automatically re-open mic right after JARVIS finishes speaking (continuous Gemini Live flow)
    LaunchedEffect(isSpeaking, isPaused, isThinking) {
        if (prevSpeaking && !isSpeaking && !isPaused && !isThinking) {
            delay(220L)
            startSpeechListen()
        }
        prevSpeaking = isSpeaking
    }

    // Real-time Barge-In monitor during TTS playback in Live mode
    LaunchedEffect(isSpeaking, isPaused) {
        if (!isSpeaking || isPaused) return@LaunchedEffect
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val model = VoskWakeWordManager.getCachedModelOrNull()
        if (!hasMic || model == null) return@LaunchedEffect

        withContext(Dispatchers.Default) {
            delay(200L)
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) return@withContext
            var rec: AudioRecord? = null
            var recog: Recognizer? = null
            var ns: NoiseSuppressor? = null
            var aec: AcousticEchoCanceler? = null
            try {
                recog = voskManager.createWakeRecognizer(model)
                rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf * 2, 8192)
                )
                if (rec.state != AudioRecord.STATE_INITIALIZED) return@withContext
                if (NoiseSuppressor.isAvailable()) {
                    ns = runCatching { NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull()
                }
                if (AcousticEchoCanceler.isAvailable()) {
                    aec = runCatching { AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull()
                }
                rec.startRecording()
                val buf = ShortArray(2048)
                val boost = ShortArray(2048)
                val dspState = VoskWakeWordManager.AudioPreprocessState()
                val spokenTextLower = liveTurns.lastOrNull { !it.isUser }?.text.orEmpty().lowercase()
                var lastReset = SystemClock.elapsedRealtime()

                while (isActive && isSpeaking && !isPaused) {
                    val read = rec.read(buf, 0, buf.size)
                    if (read <= 0) {
                        delay(40L)
                        continue
                    }
                    val rms = VoskWakeWordManager.preprocessPcmForWake(buf, boost, read, suppressSpeakerBass = true, state = dspState)
                    val isFinal = recog.acceptWaveForm(boost, read)
                    val json = if (isFinal) recog.result else recog.partialResult
                    val hit = voskManager.evaluateBargeIn(
                        jsonText = json,
                        spokenReplyLower = spokenTextLower,
                        isFinal = isFinal,
                        hasAecOrHeadset = aec?.enabled == true,
                        speechEnergyRms = rms
                    )
                    if (hit != null) {
                        mainHandler.post {
                            viewModel.stopSpeaking()
                            if (hit.action != VoskWakeWordManager.BargeInAction.STOP_SPEECH_ONLY) {
                                startSpeechListen()
                            }
                        }
                        break
                    }
                    val now = SystemClock.elapsedRealtime()
                    if (isFinal || now - lastReset >= 3_000L) {
                        lastReset = now
                        if (!isFinal) runCatching { recog.reset() }
                    }
                }
            } catch (_: Exception) {
            } finally {
                runCatching { ns?.release() }
                runCatching { aec?.release() }
                runCatching { rec?.stop(); rec?.release() }
                runCatching { recog?.close() }
            }
        }
    }

    val liveOrbState = when {
        isSpeaking -> OrbState.SPEAKING
        isThinking -> OrbState.THINKING
        isListeningNow -> OrbState.LISTENING
        else -> OrbState.IDLE
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF040814),
                        DeepNavy,
                        Color(0xFF070C1F)
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = CyanGlow, modifier = Modifier.size(20.dp))
                    Text(
                        text = "JARVIS Live",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            brush = Brush.horizontalGradient(listOf(CyanGlow, ElectricBlue, VioletAura))
                        )
                    )
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = SurfaceNavy,
                    border = BorderStroke(1.dp, BorderCyan.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = when {
                            isPaused -> "Paused"
                            isSpeaking -> "Speaking • Interrupt anytime"
                            isThinking -> "Thinking..."
                            isListeningNow -> "Listening..."
                            else -> "Tap Orb to talk"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = CyanGlow,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // Captions feed
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(liveTurns, key = { it.id }) { turn ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = if (turn.isUser) Alignment.End else Alignment.Start
                    ) {
                        Text(
                            text = if (turn.isUser) "You" else "JARVIS",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (turn.isUser) TextSecondary else CyanGlow
                        )
                        Text(
                            text = turn.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = TextPrimary,
                            textAlign = if (turn.isUser) TextAlign.End else TextAlign.Start,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
                if (livePartialCaption.isNotBlank()) {
                    item(key = "live_partial") {
                        Text(
                            text = "\"$livePartialCaption\"",
                            style = MaterialTheme.typography.bodyLarge,
                            color = CyanGlow.copy(alpha = 0.85f),
                            textAlign = TextAlign.End,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                if (liveStreaming.isNotBlank()) {
                    item(key = "live_stream") {
                        Text(
                            text = liveStreaming,
                            style = MaterialTheme.typography.bodyLarge,
                            color = TextPrimary,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Centered Digital Holographic JARVIS Orb (Tap to interrupt & speak)
            JarvisOrb(
                orbState = liveOrbState,
                audioLevel = liveRms,
                speakingEnergy = speakingEnergy,
                onClick = {
                    isPaused = false
                    viewModel.stopSpeaking()
                    startSpeechListen()
                },
                orbSize = 210.dp
            )

            Spacer(modifier = Modifier.height(14.dp))

            VoiceWaveformStrip(
                orbState = liveOrbState,
                audioLevel = liveRms,
                speakingEnergy = speakingEnergy,
                modifier = Modifier.padding(horizontal = 24.dp)
            )

            Spacer(modifier = Modifier.height(22.dp))

            // Gemini Live Bottom Controls (Pause/Resume, Mic Interrupt, End)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = SurfaceNavy,
                    border = BorderStroke(1.dp, BorderCyan.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .clickable {
                            isPaused = !isPaused
                            if (isPaused) {
                                stopSpeechRec()
                                viewModel.stopSpeaking()
                            } else {
                                startSpeechListen()
                            }
                        }
                ) {
                    Icon(
                        imageVector = if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = if (isPaused) "Resume live chat" else "Pause live chat",
                        tint = TextPrimary,
                        modifier = Modifier.padding(16.dp)
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = if (isListeningNow) CyanGlow else ElectricBlue,
                    modifier = Modifier
                        .size(66.dp)
                        .clip(CircleShape)
                        .clickable {
                            isPaused = false
                            if (isListeningNow) {
                                stopSpeechRec()
                            } else {
                                viewModel.stopSpeaking()
                                startSpeechListen()
                            }
                        }
                ) {
                    Icon(
                        imageVector = if (isPaused) Icons.Filled.MicOff else Icons.Filled.Mic,
                        contentDescription = "Interrupt and speak",
                        tint = if (isListeningNow) ObsidianBlack else TextPrimary,
                        modifier = Modifier.padding(18.dp)
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = AlertCrimson.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, AlertCrimson),
                    modifier = Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .clickable {
                            stopSpeechRec()
                            onClose()
                        }
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "End JARVIS Live",
                        tint = AlertCrimson,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
    }
}
