package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.AiModelMode
import com.example.data.model.ChatMessage
import com.example.data.model.ImageArtStyle
import com.example.data.model.LanguageMode
import com.example.data.model.UserMemory
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "JarvisAiEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_GEN_TIMEOUT_MS = 60_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

data class JarvisIntentDecision(
    val intent: String,
    val target: String,
    val detail: String
)

sealed interface StreamChunkEvent {
    data class Delta(val accumulatedText: String) : StreamChunkEvent
    data class Completed(val fullText: String) : StreamChunkEvent
}

class JarvisAiEngine {

    private val intentSchema = Schema.obj(
        properties = mapOf(
            "intent" to Schema.enumeration(
                values = listOf(
                    "chat",
                    "open_app",
                    "open_instagram_reels",
                    "open_youtube_shorts",
                    "media_next",
                    "media_previous",
                    "media_pause_resume",
                    "media_like",
                    "open_camera",
                    "open_dialer",
                    "open_settings",
                    "generate_image",
                    "generate_video",
                    "live_weather",
                    "live_search",
                    "save_memory",
                    "switch_language",
                    "open_game",
                    "stop_speaking"
                ),
                description = "The primary intent of the user command."
            ),
            "target" to Schema.string(
                description = "Target entity: app name (e.g. Instagram, WhatsApp), city for weather, search query, image prompt, language (English/Hindi/Hinglish), game name (chess/connect4/tictactoe/cybergrid), or memory key."
            ),
            "detail" to Schema.string(
                description = "Optional extra detail such as memory value, artistic style, or phone number."
            )
        ),
        optionalProperties = listOf("target", "detail")
    )

    private val routerModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = intentSchema
                maxOutputTokens = 512
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = content {
                text(
                    """
                    You are JARVIS's fast command intent classifier. Classify the user's English, Hindi, or Hinglish message into the most accurate intent:
                    - open_instagram_reels: user wants to open Instagram Reels.
                    - open_youtube_shorts: user wants to open YouTube Shorts.
                    - open_app: user wants to open an Android app (set target to the app name like Instagram, YouTube, WhatsApp, Chrome, Calculator, Gallery, Maps, Spotify).
                    - media_next: user says next reel, next short, scroll down, agla video, next video.
                    - media_previous: user says previous reel, previous short, scroll up, pichla video.
                    - media_pause_resume: user says pause, resume, play, roko video.
                    - media_like: user explicitly asks to like the current reel/short/video.
                    - open_camera: user wants to open camera / take photo.
                    - open_dialer: user wants to open phone/dialer or call someone (put number in target if given).
                    - open_settings: user wants to open Android settings.
                    - generate_image: user asks to generate, draw, create, or imagine an image/picture/artwork (put full clean visual prompt in target).
                    - generate_video: user asks to generate/create a video or animation (put prompt in target).
                    - live_weather: user asks for current weather/temperature (put city name in target, or empty if unspecified).
                    - live_search: user asks for current news, live scores, recent events, real-time web lookup, or explicitly asks to search the internet (put search query in target).
                    - save_memory: user asks JARVIS to remember a preference or personal fact (put short key in target and fact in detail).
                    - switch_language: user asks to speak/switch to Hindi, English, or Hinglish (put English, Hindi, or Hinglish in target).
                    - open_game: user wants to play chess, connect4, tic tac toe, or cyber grid with JARVIS (put game name in target).
                    - stop_speaking: user says stop, stop speaking, quiet, chup, ruko.
                    - chat: general conversation, coding, reasoning, knowledge questions, greetings, or explanations.
                    """.trimIndent()
                )
            }
        )
    }

    private val imageModelDefault by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
        )
    }

    private val imageModelWidescreen by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(AspectRatio.LANDSCAPE_16x9)
                    .build()
            }
        )
    }

    private fun buildChatModel(
        modelName: String,
        level: ThinkingLevel,
        systemPrompt: String
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = content { text(systemPrompt) }
    )

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun classifyIntent(userMessage: String): JarvisIntentDecision {
        val fastPath = tryFastDeterministicIntent(userMessage)
        if (fastPath != null) return fastPath

        return try {
            val jsonString = withTimeout(12_000L) {
                val buffer = StringBuilder()
                routerModel.generateContentStream(userMessage).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
            if (jsonString.isBlank()) {
                JarvisIntentDecision("chat", "", "")
            } else {
                val obj = JSONObject(jsonString)
                JarvisIntentDecision(
                    intent = obj.optString("intent", "chat"),
                    target = obj.optString("target", ""),
                    detail = obj.optString("detail", "")
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Intent router fell back to chat", e)
            JarvisIntentDecision("chat", "", "")
        }
    }

    private fun tryFastDeterministicIntent(input: String): JarvisIntentDecision? {
        val trimmed = input.trim()
        val lower = trimmed.lowercase().trimEnd('.', '!', '?')

        return when {
            lower in setOf("stop", "stop speaking", "jarvis stop", "be quiet", "रुको", "चुप") ->
                JarvisIntentDecision("stop_speaking", "", "")

            lower in setOf("next reel", "next short", "next video", "scroll down", "agla reel", "agla short", "agla video") ->
                JarvisIntentDecision("media_next", "", "")

            lower in setOf("previous reel", "previous short", "prev reel", "scroll up", "pichla reel", "pichla video") ->
                JarvisIntentDecision("media_previous", "", "")

            lower in setOf("pause", "pause video", "resume", "resume video", "play video", "roko video") ->
                JarvisIntentDecision("media_pause_resume", "", "")

            lower in setOf("like reel", "like short", "like this video", "like this reel") ->
                JarvisIntentDecision("media_like", "", "")

            "instagram reel" in lower || lower == "open reels" || lower == "reels" ->
                JarvisIntentDecision("open_instagram_reels", "", "")

            "youtube short" in lower || lower == "open shorts" || lower == "shorts" ->
                JarvisIntentDecision("open_youtube_shorts", "", "")

            lower in setOf("open camera", "launch camera", "camera", "camera kholo", "open the camera") ->
                JarvisIntentDecision("open_camera", "", "")

            lower in setOf("open settings", "open setting", "settings", "settings kholo", "open android settings") ->
                JarvisIntentDecision("open_settings", "", "")

            lower in setOf("open dialer", "open phone", "dialer", "phone kholo") ->
                JarvisIntentDecision("open_dialer", "", "")

            lower.startsWith("call ") || lower.startsWith("dial ") -> {
                val digits = trimmed.substringAfter(" ").filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
                if (digits.length >= 3) JarvisIntentDecision("open_dialer", digits, "")
                else null
            }

            lower in setOf("switch to hindi", "speak in hindi", "hindi mein baat karo", "hindi me baat karo") ->
                JarvisIntentDecision("switch_language", "Hindi", "")

            lower in setOf("switch to english", "speak in english", "english mein baat karo") ->
                JarvisIntentDecision("switch_language", "English", "")

            lower in setOf("switch to hinglish", "speak in hinglish", "hinglish mein baat karo") ->
                JarvisIntentDecision("switch_language", "Hinglish", "")

            lower == "play chess" || lower == "open chess" ->
                JarvisIntentDecision("open_game", "chess", "")

            lower == "play connect 4" || lower == "play connect four" || lower == "open connect 4" ->
                JarvisIntentDecision("open_game", "connect4", "")

            lower == "play tic tac toe" || lower == "play tictactoe" || lower == "open tic tac toe" ->
                JarvisIntentDecision("open_game", "tictactoe", "")

            lower == "play cyber grid" || lower == "open cyber grid" ->
                JarvisIntentDecision("open_game", "cybergrid", "")

            Regex("^(?:open|launch|start)\\s+(.+)$").matches(lower) -> {
                val target = trimmed.replaceFirst(Regex("^(?i)(open|launch|start)\\s+"), "").trim()
                val targetLower = target.lowercase()
                when {
                    "chat" in targetLower || "conversation" in targetLower || "file" in targetLower -> null
                    else -> JarvisIntentDecision("open_app", target, "")
                }
            }

            Regex("^(.+?)\\s+(?:kholo|open karo|chalao)$").matches(lower) -> {
                val target = trimmed.replace(Regex("(?i)\\s+(kholo|open karo|chalao)$"), "").trim()
                if (target.isNotBlank()) JarvisIntentDecision("open_app", target, "") else null
            }

            lower.startsWith("generate an image of ") || lower.startsWith("generate image of ") ||
                lower.startsWith("create an image of ") || lower.startsWith("draw ") -> {
                val prompt = trimmed.replaceFirst(
                    Regex("^(?i)(generate an image of|generate image of|create an image of|draw)\\s+"),
                    ""
                ).trim()
                if (prompt.isNotBlank()) JarvisIntentDecision("generate_image", prompt, "") else null
            }

            lower.startsWith("generate a video") || lower.startsWith("generate video") ||
                lower.startsWith("create a video") -> {
                JarvisIntentDecision("generate_video", trimmed, "")
            }

            "weather" in lower -> {
                val cityMatch = Regex("(?i)weather\\s+(?:in|at|for|of)\\s+([a-zA-Z\\s]+)").find(trimmed)
                val city = cityMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
                JarvisIntentDecision("live_weather", city, "")
            }

            lower.startsWith("remember that ") || lower.startsWith("remember ") -> {
                val fact = trimmed.replaceFirst(Regex("^(?i)remember(?:\\s+that)?\\s+"), "").trim()
                if (fact.isNotBlank()) JarvisIntentDecision("save_memory", "Note", fact) else null
            }

            else -> null
        }
    }

    fun streamChatReply(
        userPrompt: String,
        history: List<ChatMessage>,
        memories: List<UserMemory>,
        userName: String,
        languageMode: LanguageMode,
        modelMode: AiModelMode,
        liveContext: String? = null
    ): Flow<StreamChunkEvent> = flow {
        val systemInstruction = buildSystemPrompt(
            userName = userName,
            languageMode = languageMode,
            memories = memories,
            liveContext = liveContext
        )

        val (primaryName, primaryLevel) = when (modelMode) {
            AiModelMode.BALANCED -> "gemini-4-hydrogen" to ThinkingLevel.LOW
            AiModelMode.FAST -> "gemini-3.5-flash-lite" to ThinkingLevel.MINIMAL
            AiModelMode.DEEP -> "gemini-4-hydrogen" to ThinkingLevel.MEDIUM
        }

        val primary = buildChatModel(primaryName, primaryLevel, systemInstruction)
        val fallback = buildChatModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, systemInstruction)

        val recentHistory = history
            .filter { it.role == "user" || it.role == "model" }
            .takeLast(14)
            .map { msg ->
                content(role = msg.role) { text(msg.content) }
            }

        val finalPrompt = if (!liveContext.isNullOrBlank()) {
            "$userPrompt\n\n[VERIFIED LIVE DATA CONTEXT — clearly label live findings vs general knowledge]:\n$liveContext"
        } else {
            userPrompt
        }

        val fullText = runWithFallback(primary, fallback) { model ->
            val chat = model.startChat(history = recentHistory)
            val accumulated = StringBuilder()
            chat.sendMessageStream(finalPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    emit(StreamChunkEvent.Delta(accumulated.toString()))
                }
            }
            accumulated.toString()
        }

        if (fullText.isBlank()) {
            throw IllegalStateException("JARVIS returned an empty response.")
        }
        emit(StreamChunkEvent.Completed(fullText))
    }

    fun streamVisionAnalysis(
        bitmaps: List<Bitmap>,
        userPrompt: String,
        userName: String,
        languageMode: LanguageMode,
        memories: List<UserMemory>
    ): Flow<StreamChunkEvent> = flow {
        val systemInstruction = buildSystemPrompt(
            userName = userName,
            languageMode = languageMode,
            memories = memories,
            liveContext = null
        )
        val primary = buildChatModel("gemini-4-hydrogen", ThinkingLevel.LOW, systemInstruction)
        val fallback = buildChatModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, systemInstruction)

        val multimodalContent: Content = content {
            bitmaps.forEach { bmp -> image(bmp) }
            text(userPrompt.ifBlank { "Analyze what is shown in this image in detail." })
        }

        val fullText = runWithFallback(primary, fallback) { model ->
            val accumulated = StringBuilder()
            model.generateContentStream(multimodalContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    emit(StreamChunkEvent.Delta(accumulated.toString()))
                }
            }
            accumulated.toString()
        }

        if (fullText.isBlank()) {
            throw IllegalStateException("Vision analysis returned an empty response.")
        }
        emit(StreamChunkEvent.Completed(fullText))
    }

    suspend fun generateImage(
        prompt: String,
        style: ImageArtStyle,
        widescreen: Boolean = false,
        referenceBitmap: Bitmap? = null
    ): Bitmap {
        val styledPrompt = "$prompt, ${style.promptSuffix}"
        val model = if (widescreen) imageModelWidescreen else imageModelDefault
        return withTimeout(IMAGE_GEN_TIMEOUT_MS) {
            val response = if (referenceBitmap != null) {
                model.generateContent(
                    content {
                        image(referenceBitmap)
                        text(styledPrompt)
                    }
                )
            } else {
                model.generateContent(styledPrompt)
            }
            val imagePart = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()
            imagePart?.image
                ?: throw IllegalStateException("No image was generated. Note: Gemini image generation requires a Firebase Blaze plan or valid prompt.")
        }
    }

    private fun buildSystemPrompt(
        userName: String,
        languageMode: LanguageMode,
        memories: List<UserMemory>,
        liveContext: String?
    ): String {
        val memoryBlock = if (memories.isNotEmpty()) {
            memories.take(20).joinToString("\n") { "- ${it.key}: ${it.value}" }
        } else {
            "None saved yet."
        }
        val langDirective = when (languageMode) {
            LanguageMode.ENGLISH -> "Respond in articulate, composed British-inspired English."
            LanguageMode.HINDI -> "Respond naturally in conversational Hindi (Devanagari script), keeping technical terms clear."
            LanguageMode.HINGLISH -> "Respond naturally in smooth Hinglish (conversational Hindi + English mix in Latin script) just like a smart modern Indian AI assistant."
        }
        return buildString {
            appendLine("You are JARVIS, an advanced futuristic personal AI operating system inside the user's Android smartphone, inspired by Tony Stark's JARVIS.")
            appendLine("User's preferred name: $userName.")
            appendLine("Personality: Intelligent, calm, composed, subtly witty, loyal, conversational, and crisp — never robotic or generic.")
            appendLine("Language preference: $langDirective (Also seamlessly adapt if the user writes in Hindi, English, or Hinglish.)")
            appendLine("Honesty rule: Never claim to have performed a device action or video synthesis unless confirmed. Clearly distinguish live web/weather data from general knowledge.")
            appendLine("Stored User Memories & Approved Preferences:")
            appendLine(memoryBlock)
            if (!liveContext.isNullOrBlank()) {
                appendLine("Live Context Provided: Cite relevant sources cleanly when answering.")
            }
        }
    }
}
