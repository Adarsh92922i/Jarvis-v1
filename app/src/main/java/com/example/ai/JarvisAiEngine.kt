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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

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
                    "take_photo",
                    "open_dialer",
                    "open_settings",
                    "generate_image",
                    "generate_video",
                    "live_weather",
                    "live_search",
                    "deep_research",
                    "start_live",
                    "system_datetime",
                    "save_memory",
                    "switch_language",
                    "open_game",
                    "stop_speaking"
                ),
                description = "The primary intent of the user command."
            ),
            "target" to Schema.string(
                description = "Target entity: app name (e.g. Instagram, WhatsApp), 'front'/'back' for take_photo, city for weather, search query, image prompt, language (English/Hindi/Hinglish), game name (chess/connect4/tictactoe/cybergrid/reversi/game2048/minesweeper/memory), or memory key."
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
                    - open_instagram_reels: user wants to open Instagram Reels (not scroll existing reels).
                    - open_youtube_shorts: user wants to open YouTube Shorts (not scroll YouTube).
                    - open_app: user wants to open an Android app (set target to the app name like Instagram, YouTube, WhatsApp, Chrome, Calculator, Gallery, Maps, Spotify).
                    - media_next: user says scroll reels, scroll YouTube, scroll YT, scroll shorts, swipe up, scroll down, next reel, next short, agla video, next video.
                    - media_previous: user says scroll up, swipe down, previous reel, previous short, pichla video.
                    - media_pause_resume: user says pause, resume, play, roko video.
                    - media_like: user explicitly asks to like the current reel/short/video.
                    - take_photo: user wants JARVIS to click/take/capture a real photo or selfie right now (set target to "front" for selfie/front camera, otherwise "back").
                    - open_camera: user just wants to open the camera app without clicking.
                    - open_dialer: user wants to open phone/dialer or call someone (put number in target if given).
                    - open_settings: user wants to open Android settings.
                    - generate_image: user asks to generate, draw, create, or imagine AI artwork/picture (put full clean visual prompt in target).
                    - generate_video: user asks to generate/create a video or animation (put prompt in target).
                    - system_datetime: user asks for today's date, current time, day of the week, or current year (e.g. "what is the date", "time kya hua", "aaj kaun sa din hai").
                    - live_weather: user asks for current weather/temperature/mausam (put city name in target, or empty if unspecified).
                    - live_search: user asks for ANY current news, headlines, live sports/cricket scores, live prices (gold, crypto, stocks), recent events, current leaders/winners, URLs, or explicitly asks to search/check the internet (put concise web search query in target).
                    - deep_research: user asks for deep research, comprehensive report, or multi-source detailed investigation on a topic (put topic in target).
                    - start_live: user asks to open JARVIS Live, start live voice chat, or have a continuous back-and-forth spoken conversation.
                    - save_memory: user asks JARVIS to remember a preference or personal fact (put short key in target and fact in detail).
                    - switch_language: user asks to speak/switch to Hindi, English, or Hinglish (put English, Hindi, or Hinglish in target).
                    - open_game: user wants to play chess, connect4, tic tac toe, cyber grid, reversi/othello, 2048, minesweeper, or memory matrix with JARVIS (put game name in target).
                    - stop_speaking: user says stop, stop speaking, quiet, chup, ruko.
                    - chat: general conversation, coding, reasoning, knowledge questions, greetings, or explanations that do not require real-time web lookup.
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

            isPreviousMediaScrollCommand(lower) ->
                JarvisIntentDecision("media_previous", "", "")

            isNextMediaScrollCommand(lower) ->
                JarvisIntentDecision("media_next", "", "")

            lower in setOf("pause", "pause video", "resume", "resume video", "play video", "roko video") ->
                JarvisIntentDecision("media_pause_resume", "", "")

            lower in setOf("like reel", "like short", "like this video", "like this reel", "like video", "video like karo") ->
                JarvisIntentDecision("media_like", "", "")

            isTakePhotoCommand(lower) ->
                JarvisIntentDecision("take_photo", if ("selfie" in lower || "front" in lower) "front" else "back", "")

            ("instagram reel" in lower || lower == "open reels" || lower == "reels") &&
                "scroll" !in lower && "swipe" !in lower && "next" !in lower ->
                JarvisIntentDecision("open_instagram_reels", "", "")

            ("youtube short" in lower || lower == "open shorts" || lower == "shorts") &&
                "scroll" !in lower && "swipe" !in lower && "next" !in lower ->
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

            "reversi" in lower || "othello" in lower ->
                JarvisIntentDecision("open_game", "reversi", "")

            "2048" in lower ->
                JarvisIntentDecision("open_game", "game2048", "")

            "minesweeper" in lower || "mine sweeper" in lower ->
                JarvisIntentDecision("open_game", "minesweeper", "")

            "memory matrix" in lower || "memory game" in lower || lower == "play memory" ->
                JarvisIntentDecision("open_game", "memory", "")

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

            "weather" in lower || "mausam" in lower || "temperature" in lower -> {
                val cityMatch = Regex("(?i)(?:weather|mausam|temperature)\\s+(?:in|at|for|of|mein|me)\\s+([a-zA-Z\\s]+)").find(trimmed)
                val city = cityMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
                JarvisIntentDecision("live_weather", city, "")
            }

            isSystemDateTimeQuery(lower) -> {
                JarvisIntentDecision("system_datetime", lower, "")
            }

            "http://" in lower || "https://" in lower -> {
                JarvisIntentDecision("live_search", trimmed, "")
            }

            lower.startsWith("search ") || lower.startsWith("google ") || lower.startsWith("look up ") ||
                "search the internet" in lower || "search online" in lower || "search on google" in lower -> {
                val q = trimmed.replaceFirst(
                    Regex("^(?i)(?:search(?:\\s+the\\s+internet|\\s+online|\\s+on\\s+google)?(?:\\s+for)?|google|look\\s+up)\\s+"),
                    ""
                ).trim().ifBlank { trimmed }
                JarvisIntentDecision("live_search", q, "")
            }

            "latest news" in lower || "today's news" in lower || "today news" in lower ||
                "aaj ki news" in lower || "taaza khabar" in lower || "breaking news" in lower ||
                "live score" in lower || "cricket score" in lower || "ipl score" in lower ||
                "bitcoin price" in lower || "btc price" in lower || "gold price" in lower -> {
                JarvisIntentDecision("live_search", trimmed, "")
            }

            lower in setOf("jarvis live", "start jarvis live", "open jarvis live", "live mode", "talk live", "gemini live", "start live chat") ->
                JarvisIntentDecision("start_live", "", "")

            lower.startsWith("deep research ") || lower.startsWith("research on ") || lower.startsWith("detailed report on ") -> {
                val topic = trimmed.replaceFirst(Regex("^(?i)(?:deep\\s+research(?:\\s+on)?|research\\s+on|detailed\\s+report\\s+on)\\s+"), "").trim()
                if (topic.isNotBlank()) JarvisIntentDecision("deep_research", topic, "") else null
            }

            lower.startsWith("remember that ") || lower.startsWith("remember ") -> {
                val fact = trimmed.replaceFirst(Regex("^(?i)remember(?:\\s+that)?\\s+"), "").trim()
                if (fact.isNotBlank()) JarvisIntentDecision("save_memory", "Note", fact) else null
            }

            else -> null
        }
    }

    private fun isSystemDateTimeQuery(lower: String): Boolean {
        val normalized = lower.replace("?", "").trim()
        val exactDateTimeQueries = setOf(
            "date",
            "today date",
            "today's date",
            "what is the date",
            "what's the date",
            "whats the date",
            "what is today's date",
            "what is todays date",
            "aaj ki date",
            "aaj ki tarikh",
            "aaj kya tarikh hai",
            "tarikh kya hai",
            "time",
            "current time",
            "what is the time",
            "what's the time",
            "whats the time",
            "what time is it",
            "time kya hua",
            "time kya hua hai",
            "kitne baje hain",
            "kitne baje hai",
            "samay kya hua hai",
            "what day is it",
            "what day is today",
            "today day",
            "aaj kaun sa din hai",
            "aaj kya din hai",
            "date and time",
            "time and date"
        )
        if (normalized in exactDateTimeQueries) return true
        return Regex("^(?:tell me |check |show )?(?:the )?(?:current )?(?:date|time|day|date and time)(?: right now| today)?$").matches(normalized)
    }

    private fun isNextMediaScrollCommand(lower: String): Boolean {
        val exact = setOf(
            "next", "agla", "scroll", "next reel", "next short", "next video", "scroll down",
            "swipe up", "scroll reel", "scroll reels", "reel scroll", "reels scroll",
            "scroll yt", "yt scroll", "scroll youtube", "youtube scroll",
            "scroll short", "scroll shorts", "shorts scroll", "short scroll",
            "agla reel", "agla short", "agla video", "reel badlo", "short badlo", "video badlo",
            "scroll reels down", "scroll youtube down", "youtube scroll karo",
            "reels scroll karo", "shorts scroll karo", "reel scroll karo", "short scroll karo"
        )
        if (lower in exact) return true
        val hasScrollVerb = "scroll" in lower || "swipe" in lower || "next" in lower || "agla" in lower || "badlo" in lower
        val hasTarget = "reel" in lower || "short" in lower || "youtube" in lower || "yt" in lower ||
            "video" in lower || "feed" in lower || "down" in lower || "up" in lower
        val isPrev = isPreviousMediaScrollCommand(lower)
        return hasScrollVerb && hasTarget && !isPrev && "open " !in lower
    }

    private fun isPreviousMediaScrollCommand(lower: String): Boolean {
        val exact = setOf(
            "previous", "prev", "pichla",
            "previous reel", "previous short", "prev reel", "prev short", "previous video",
            "scroll up", "swipe down", "pichla reel", "pichla short", "pichla video", "upar scroll"
        )
        if (lower in exact) return true
        return ("previous" in lower || "prev " in lower || "pichla" in lower || "scroll up" in lower || "swipe down" in lower) &&
            ("reel" in lower || "short" in lower || "youtube" in lower || "yt" in lower || "video" in lower || "up" in lower || "down" in lower)
    }

    private fun isTakePhotoCommand(lower: String): Boolean {
        if ("generate" in lower || "draw" in lower || "create" in lower || "ai image" in lower) return false
        val triggers = listOf(
            "click photo", "click a photo", "click my photo", "click picture", "click a picture",
            "take photo", "take a photo", "take my photo", "take picture", "take a picture",
            "capture photo", "capture a photo", "snap photo", "snap a photo",
            "take selfie", "take a selfie", "click selfie", "click a selfie", "selfie",
            "photo click", "photo khicho", "selfie lo", "photo le lo", "click one photo"
        )
        return triggers.any { it in lower }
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

    fun streamLiveConversationTurn(
        userPrompt: String,
        history: List<ChatMessage>,
        memories: List<UserMemory>,
        userName: String,
        languageMode: LanguageMode
    ): Flow<StreamChunkEvent> = flow {
        val basePrompt = buildSystemPrompt(
            userName = userName,
            languageMode = languageMode,
            memories = memories,
            liveContext = null
        )
        val liveInstruction = """
            $basePrompt

            LIVE VOICE CONVERSATION MODE:
            - You are in a live real-time voice call with $userName (similar to Gemini Live).
            - Keep answers natural, warm, concise (2-4 spoken sentences max unless asked for depth), and directly conversational.
            - Avoid markdown symbols (*, #, ```, bullet lists) so speech synthesis reads effortlessly like natural human dialogue.
        """.trimIndent()

        val primary = buildChatModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, liveInstruction)
        val fallback = buildChatModel("gemini-4-hydrogen", ThinkingLevel.LOW, liveInstruction)

        val recentHistory = history
            .filter { it.role == "user" || it.role == "model" }
            .takeLast(12)
            .map { content(role = it.role) { text(it.content) } }

        val fullText = runWithFallback(primary, fallback) { model ->
            val chat = model.startChat(history = recentHistory)
            val accumulated = StringBuilder()
            chat.sendMessageStream(userPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    emit(StreamChunkEvent.Delta(accumulated.toString()))
                }
            }
            accumulated.toString()
        }
        if (fullText.isBlank()) {
            throw IllegalStateException("Live link returned an empty response.")
        }
        emit(StreamChunkEvent.Completed(fullText))
    }

    fun streamCanvasRefinement(
        currentDocument: String,
        instruction: String,
        userName: String,
        languageMode: LanguageMode
    ): Flow<StreamChunkEvent> = flow {
        val systemInstruction = """
            ${buildSystemPrompt(userName, languageMode, emptyList(), null)}
            CANVAS WORKSPACE MODE:
            - Return ONLY the updated/refined document or code artifact without conversational filler before or after it.
            - Preserve clean formatting, headings, and fenced code blocks where appropriate.
        """.trimIndent()

        val primary = buildChatModel("gemini-4-hydrogen", ThinkingLevel.LOW, systemInstruction)
        val fallback = buildChatModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, systemInstruction)
        val prompt = """
            USER REFINEMENT INSTRUCTION:
            $instruction

            CURRENT CANVAS CONTENT:
            $currentDocument
        """.trimIndent()

        val fullText = runWithFallback(primary, fallback) { model ->
            val accumulated = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    emit(StreamChunkEvent.Delta(accumulated.toString()))
                }
            }
            accumulated.toString()
        }
        if (fullText.isBlank()) {
            throw IllegalStateException("Canvas refinement returned an empty response.")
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

    fun formatCurrentSystemClockContext(now: Date = Date()): String {
        val tz = TimeZone.getDefault()
        val dateFmt = SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.ENGLISH).apply { timeZone = tz }
        val timeFmt = SimpleDateFormat("h:mm a (HH:mm)", Locale.ENGLISH).apply { timeZone = tz }
        return "${dateFmt.format(now)} at ${timeFmt.format(now)} [${tz.id}]"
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
        val systemClock = formatCurrentSystemClockContext()
        return buildString {
            appendLine("You are JARVIS, an advanced futuristic personal AI operating system inside the user's Android smartphone, inspired by Tony Stark's JARVIS.")
            appendLine("User's preferred name: $userName.")
            appendLine("Current Device System Clock: $systemClock")
            appendLine("Personality: Intelligent, calm, composed, subtly witty, loyal, conversational, and crisp — never robotic or generic.")
            appendLine("Language preference: $langDirective (Also seamlessly adapt if the user writes in Hindi, English, or Hinglish.)")
            appendLine("Capabilities & Honesty rule: You DO have real-time access to the Android device's System Clock above and live web/weather tools when supplied in context. Never claim you cannot check today's date or time. Never claim to have performed a device action or video synthesis unless confirmed. Clearly distinguish live web/weather results from general knowledge.")
            appendLine("Stored User Memories & Approved Preferences:")
            appendLine(memoryBlock)
            if (!liveContext.isNullOrBlank()) {
                appendLine("Live Context Provided: Cite relevant sources cleanly when answering.")
            }
        }
    }
}
