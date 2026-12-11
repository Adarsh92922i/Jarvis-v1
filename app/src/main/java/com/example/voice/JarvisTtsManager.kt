package com.example.voice

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.example.data.model.LanguageMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import kotlin.math.sin

private const val TAG = "JarvisTts"

class JarvisTtsManager(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tts: TextToSpeech? = null
    private var isReady = false
    private var energyJob: Job? = null

    private var pitch: Float = 0.90f
    private var speechRate: Float = 1.02f
    private var preferredLanguage: LanguageMode = LanguageMode.ENGLISH

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _speakingEnergy = MutableStateFlow(0f)
    val speakingEnergy: StateFlow<Float> = _speakingEnergy.asStateFlow()

    var onSpeechFinished: (() -> Unit)? = null

    init {
        scope.launch {
            delay(350L)
            initTtsEngine()
        }
    }

    private fun initTtsEngine() {
        if (tts != null) return
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                isReady = true
                applyVoiceProfile(preferredLanguage, pitch, speechRate)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        JarvisVoiceService.isAssistantSpeaking = true
                        _isSpeaking.value = true
                        startEnergyModulation()
                    }

                    override fun onDone(utteranceId: String?) {
                        JarvisVoiceService.isAssistantSpeaking = false
                        JarvisVoiceService.currentSpokenReplyNormalized = ""
                        stopEnergyModulation()
                        _isSpeaking.value = false
                        onSpeechFinished?.invoke()
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        JarvisVoiceService.isAssistantSpeaking = false
                        JarvisVoiceService.currentSpokenReplyNormalized = ""
                        stopEnergyModulation()
                        _isSpeaking.value = false
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        JarvisVoiceService.isAssistantSpeaking = false
                        JarvisVoiceService.currentSpokenReplyNormalized = ""
                        stopEnergyModulation()
                        _isSpeaking.value = false
                    }
                })
                Log.d(TAG, "TTS initialized successfully.")
            } else {
                Log.e(TAG, "TTS initialization failed with status: $status")
            }
        }
    }

    fun updateSettings(language: LanguageMode, newPitch: Float, newRate: Float) {
        preferredLanguage = language
        pitch = newPitch.coerceIn(0.5f, 1.5f)
        speechRate = newRate.coerceIn(0.5f, 2.0f)
        if (isReady) {
            applyVoiceProfile(language, pitch, speechRate)
        }
    }

    fun speak(rawText: String, queueMode: Int = TextToSpeech.QUEUE_FLUSH) {
        if (!isReady || rawText.isBlank()) return
        val cleaned = sanitizeForSpeech(rawText)
        if (cleaned.isBlank()) return

        val hasDevanagari = cleaned.any { it in '\u0900'..'\u097F' }
        val targetLang = if (hasDevanagari) LanguageMode.HINDI else preferredLanguage
        applyVoiceProfile(targetLang, pitch, speechRate)

        val utteranceId = UUID.randomUUID().toString()
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
        }
        JarvisVoiceService.currentSpokenReplyNormalized = cleaned.lowercase()
        JarvisVoiceService.lastSpeechStartedElapsed = SystemClock.elapsedRealtime()
        JarvisVoiceService.isAssistantSpeaking = true
        _isSpeaking.value = true
        startEnergyModulation()

        val result = tts?.speak(cleaned, queueMode, params, utteranceId)
        if (result != TextToSpeech.SUCCESS) {
            JarvisVoiceService.isAssistantSpeaking = false
            JarvisVoiceService.currentSpokenReplyNormalized = ""
            stopEnergyModulation()
            _isSpeaking.value = false
        }
    }

    fun stop() {
        JarvisVoiceService.isAssistantSpeaking = false
        JarvisVoiceService.currentSpokenReplyNormalized = ""
        stopEnergyModulation()
        _isSpeaking.value = false
        tts?.stop()
    }

    fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
        isReady = false
    }

    private fun applyVoiceProfile(language: LanguageMode, targetPitch: Float, targetRate: Float) {
        val engine = tts ?: return
        val locale = when (language) {
            LanguageMode.HINDI -> Locale("hi", "IN")
            LanguageMode.HINGLISH -> Locale("en", "IN")
            LanguageMode.ENGLISH -> Locale("en", "GB")
        }
        val avail = engine.isLanguageAvailable(locale)
        if (avail >= TextToSpeech.LANG_AVAILABLE) {
            engine.language = locale
        } else {
            engine.language = Locale.US
        }

        // Select a natural masculine-sounding voice when available on the device TTS engine
        val voices = runCatching { engine.voices }.getOrNull().orEmpty()
        val selectedVoice = selectMasculineVoice(voices, locale)
        if (selectedVoice != null) {
            engine.voice = selectedVoice
        }

        engine.setPitch(targetPitch)
        engine.setSpeechRate(targetRate)
    }

    private fun selectMasculineVoice(voices: Set<Voice>, targetLocale: Locale): Voice? {
        val matching = voices.filter {
            it.locale.language == targetLocale.language && !it.isNetworkConnectionRequired
        }.ifEmpty {
            voices.filter { it.locale.language == targetLocale.language }
        }
        if (matching.isEmpty()) return null

        val maleHints = listOf("male", "iom", "iom", "iom", "rjs", "tpd", "en-gb-x-gbd", "en-in-x-ene", "hi-in-x-hid", "daniel", "arthur", "oliver", "ryan")
        val femaleHints = listOf("female", "sfg", "fis", "tpf", "gba", "gbb", "gbc", "ena", "enb")

        return matching.firstOrNull { v ->
            val n = v.name.lowercase()
            maleHints.any { it in n } && femaleHints.none { it in n }
        } ?: matching.firstOrNull { v ->
            val n = v.name.lowercase()
            femaleHints.none { it in n }
        } ?: matching.firstOrNull()
    }

    private fun sanitizeForSpeech(text: String): String {
        return text
            .replace(Regex("```[\\s\\S]*?```"), "Code snippet provided on screen.")
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("[*_#`~>|]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(1800)
    }

    private fun startEnergyModulation() {
        energyJob?.cancel()
        energyJob = scope.launch {
            var tick = 0f
            while (_isSpeaking.value) {
                tick += 0.35f
                val wave = 0.45f + 0.35f * sin(tick) + 0.20f * sin(tick * 2.3f)
                _speakingEnergy.value = wave.coerceIn(0.15f, 1.0f)
                delay(50L)
            }
            _speakingEnergy.value = 0f
        }
    }

    private fun stopEnergyModulation() {
        energyJob?.cancel()
        energyJob = null
        _speakingEnergy.value = 0f
    }
}
