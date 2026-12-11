package com.example.voice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.device.DeviceActionController
import com.example.device.DeviceActionResult
import com.example.ui.theme.BorderCyan
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.JarvisTheme
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SurfaceNavy
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletAura

/**
 * Gemini-style Android Digital Assistant Sheet (triggered via ACTION_ASSIST / Home or Power gesture).
 * Floats cleanly over Instagram, YouTube, or any app, runs Reels/Shorts scroll or photo click in place,
 * or forwards full AI questions seamlessly.
 */
class JarvisAssistActivity : ComponentActivity() {

    private var speechRecognizer: SpeechRecognizer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var deviceController: DeviceActionController

    private var transcriptState = mutableStateOf("")
    private var statusState = mutableStateOf("Listening...")
    private var isListeningState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        deviceController = DeviceActionController(applicationContext)

        setContent {
            JarvisTheme {
                GeminiAssistSheet(
                    status = statusState.value,
                    transcript = transcriptState.value,
                    isListening = isListeningState.value,
                    onStartMic = { beginAssistListening() },
                    onSubmitCommand = { cmd -> executeCommand(cmd) },
                    onOpenFullApp = {
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            }
                        )
                        finish()
                    },
                    onDismiss = { finish() }
                )
            }
        }

        beginAssistListening()
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
    }

    private fun beginAssistListening() {
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasMic || !SpeechRecognizer.isRecognitionAvailable(this)) {
            isListeningState.value = false
            statusState.value = "Ask JARVIS or tap a quick action"
            return
        }

        runCatching { speechRecognizer?.destroy() }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer = recognizer
        isListeningState.value = true
        statusState.value = "Listening..."

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { isListeningState.value = false }
            override fun onError(error: Int) {
                isListeningState.value = false
                statusState.value = "Tap mic or choose a command"
            }

            override fun onResults(results: Bundle?) {
                isListeningState.value = false
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (spoken.isNotBlank()) {
                    transcriptState.value = spoken
                    executeCommand(spoken)
                } else {
                    statusState.value = "Tap mic or type a question"
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (partial.isNotBlank()) transcriptState.value = partial
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        runCatching { recognizer.startListening(intent) }.onFailure {
            isListeningState.value = false
            statusState.value = "Type or tap a quick command"
        }
    }

    private fun executeCommand(rawText: String) {
        val lower = rawText.trim().lowercase()
        val isPrev = "previous" in lower || "prev" in lower || "scroll up" in lower || "swipe down" in lower || "pichla" in lower
        val isNext = !isPrev && ("scroll" in lower || "swipe" in lower || "next" in lower || "agla" in lower)
        val isPause = "pause" in lower || "resume" in lower || "play" in lower
        val isLike = "like" in lower
        val isPhoto = "click photo" in lower || "take photo" in lower || "selfie" in lower || "photo click" in lower

        when {
            isPrev || isNext || isPause || isLike -> {
                val gesture = when {
                    isPrev -> "previous"
                    isNext -> "next"
                    isPause -> "pause_resume"
                    else -> "like"
                }
                finish()
                // Wait briefly so the underlying app (Instagram / YouTube) regains focus before Accessibility swipes
                mainHandler.postDelayed({
                    deviceController.performMediaGesture(gesture)
                }, 180L)
            }
            isPhoto -> {
                val res = deviceController.takePhotoWithCamera(useFrontCamera = "selfie" in lower || "front" in lower)
                if (res is DeviceActionResult.Executed) {
                    finish()
                } else {
                    statusState.value = when (res) {
                        is DeviceActionResult.NeedsPermission -> res.message
                        is DeviceActionResult.Unavailable -> res.message
                        is DeviceActionResult.Executed -> res.message
                    }
                }
            }
            else -> {
                startActivity(
                    Intent(this, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        putExtra(JarvisVoiceService.EXTRA_PENDING_VOICE_COMMAND, rawText)
                    }
                )
                finish()
            }
        }
    }
}

@Composable
private fun GeminiAssistSheet(
    status: String,
    transcript: String,
    isListening: Boolean,
    onStartMic: () -> Unit,
    onSubmitCommand: (String) -> Unit,
    onOpenFullApp: () -> Unit,
    onDismiss: () -> Unit
) {
    var inputDraft by remember(transcript) { mutableStateOf(transcript) }
    val pulseTransition = rememberInfiniteTransition(label = "assist_glow")
    val glowAlpha by pulseTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "glow_alpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
    ) {
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp)
                .navigationBarsPadding()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            shape = RoundedCornerShape(28.dp),
            color = DeepNavy.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, BorderCyan.copy(alpha = 0.7f))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Gemini-like top glowing light bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .alpha(if (isListening) glowAlpha else 0.75f)
                        .background(
                            Brush.horizontalGradient(
                                listOf(CyanGlow, ElectricBlue, VioletAura, CyanGlow)
                            )
                        )
                )

                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = CyanGlow, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("JARVIS", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(status, style = MaterialTheme.typography.bodyMedium, color = CyanGlow)
                        }
                        Row {
                            IconButton(onClick = onOpenFullApp, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Filled.OpenInNew, contentDescription = "Open JARVIS App", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Filled.Close, contentDescription = "Dismiss", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "Scroll Reels",
                            "Scroll Shorts",
                            "Previous",
                            "Click a photo",
                            "Take a selfie"
                        ).forEach { quick ->
                            AssistChip(
                                onClick = { onSubmitCommand(quick) },
                                label = { Text(quick, style = MaterialTheme.typography.labelSmall) },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = SurfaceNavy,
                                    labelColor = CyanGlow
                                )
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = inputDraft,
                            onValueChange = { inputDraft = it },
                            placeholder = { Text("Ask JARVIS...", color = TextSecondary) },
                            singleLine = true,
                            shape = RoundedCornerShape(24.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CyanGlow,
                                unfocusedBorderColor = BorderCyan.copy(alpha = 0.5f),
                                focusedContainerColor = SurfaceNavy,
                                unfocusedContainerColor = SurfaceNavy,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                if (inputDraft.isNotBlank()) onSubmitCommand(inputDraft)
                            }),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        if (inputDraft.isNotBlank()) {
                            Surface(
                                shape = CircleShape,
                                color = CyanGlow,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable { onSubmitCommand(inputDraft) }
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = ObsidianBlack, modifier = Modifier.padding(12.dp))
                            }
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = if (isListening) VioletAura else ElectricBlue,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable { onStartMic() }
                            ) {
                                Icon(Icons.Filled.Mic, contentDescription = "Speak", tint = TextPrimary, modifier = Modifier.padding(12.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
