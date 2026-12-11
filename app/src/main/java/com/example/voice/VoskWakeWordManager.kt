package com.example.voice

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

private const val TAG = "VoskWakeWord"

class VoskWakeWordManager(context: Context) {

    private val appContext = context.applicationContext
    private val modelDir = File(appContext.filesDir, "vosk_wake_model")
    private val readyMarker = File(modelDir, ".ready")

    @Volatile
    private var cachedModel: Model? = null

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun isModelReady(): Boolean {
        return readyMarker.exists() &&
            File(modelDir, "am/final.mdl").exists() &&
            File(modelDir, "conf/mfcc.conf").exists()
    }

    suspend fun ensureModelLoaded(onProgress: (Int) -> Unit): Result<Model> = withContext(Dispatchers.IO) {
        sharedCachedModel?.let { return@withContext Result.success(it) }

        if (!isModelReady()) {
            val downloadRes = downloadAndExtractFirstAvailableModel(onProgress)
            if (downloadRes.isFailure) {
                return@withContext Result.failure(
                    downloadRes.exceptionOrNull()
                        ?: IllegalStateException("Could not download offline wake-word core.")
                )
            }
        }

        runCatching {
            val loaded = Model(modelDir.absolutePath)
            sharedCachedModel = loaded
            loaded
        }.onFailure { err ->
            Log.e(TAG, "Failed to load Vosk model; clearing corrupted cache", err)
            readyMarker.delete()
        }
    }

    fun createWakeRecognizer(model: Model): Recognizer {
        // Use the model's full decoder graph instead of a narrow grammar so OOV proper-noun
        // pronunciation variants ("hey jarvis", "hey jar vis", "hey javis", "hey jarvish")
        // are recognized reliably even over background YouTube/Instagram audio.
        return Recognizer(model, 16000.0f)
    }

    fun extractWakePhrase(jsonText: String, isFinal: Boolean): String? {
        val text = extractSpokenCommandText(jsonText, isFinal)
        return matchWakePhraseText(text)
    }

    fun evaluateBargeIn(
        jsonText: String,
        spokenReplyLower: String,
        isFinal: Boolean,
        hasAecOrHeadset: Boolean,
        speechEnergyRms: Double
    ): BargeInMatch? {
        val text = extractSpokenCommandText(jsonText, isFinal)
        return evaluateBargeInText(
            rawText = text,
            spokenReplyLower = spokenReplyLower,
            isFinal = isFinal,
            hasAecOrHeadset = hasAecOrHeadset,
            speechEnergyRms = speechEnergyRms
        )
    }

    enum class BargeInAction {
        WAKE_AND_LISTEN,
        STOP_SPEECH_ONLY,
        NEW_COMMAND_BARGE_IN
    }

    data class BargeInMatch(
        val action: BargeInAction,
        val commandRemainder: String = ""
    )

    class AudioPreprocessState {
        var prevIn: Float = 0f
        var prevOut: Float = 0f
    }

    companion object {
        @Volatile
        private var sharedCachedModel: Model? = null

        fun getCachedModelOrNull(): Model? = sharedCachedModel

        private val GREETING_PREFIXES = setOf(
            "hey", "ok", "okay", "hi", "hello", "yo", "a", "o", "suno", "listen"
        )

        private val DIRECT_WAKE_PHRASES = listOf(
            "hey jarvis",
            "ok jarvis",
            "okay jarvis",
            "hi jarvis",
            "hello jarvis",
            "hey jar vis",
            "ok jar vis",
            "hi jar vis",
            "a jar vis",
            "hey jar was",
            "ok jar was",
            "hi jar was",
            "hey jar is",
            "ok jar is",
            "hi jar is",
            "a jar is",
            "hey jar us",
            "ok jar us",
            "hey jar voice",
            "hey jar face",
            "hey jar wish",
            "hey jar this",
            "hey job is",
            "hey javis",
            "hey jarvish",
            "hey jarves",
            "hey jervis",
            "hey jarvid",
            "hey garvis",
            "hey charvis",
            "hey chavis",
            "hey darvis",
            "hey tarvis",
            "hey harvis",
            "hey jarvus",
            "hey jarwis",
            "hey javed",
            "hey drivers",
            "hey harvest",
            "hey service",
            "ok service",
            "hey travis",
            "hey charles",
            "hey gemini",
            "ok gemini",
            "okay gemini",
            "hi gemini",
            "hello gemini"
        )

        private val JARVIS_VARIANTS = setOf(
            "jarvis", "jarvish", "jarves", "javis", "jervis", "garvis", "charvis",
            "chavis", "darvis", "tarvis", "harvis", "sarvis", "marvis", "parvis",
            "jarvus", "jarwis", "jarwas", "jaris", "jarwish", "jarthis", "jarvid"
        )

        private val LISTEN_INTERRUPT_PHRASES = listOf(
            "wait a second",
            "wait a minute",
            "hold on",
            "hang on",
            "ruk jao",
            "ruko jara",
            "ek minute",
            "ek second",
            "listen to me",
            "excuse me",
            "ruko",
            "suno",
            "wait",
            "listen"
        )

        private val STOP_ONLY_PHRASES = listOf(
            "stop speaking",
            "stop talking",
            "chup ho jao",
            "band karo",
            "bas karo",
            "be quiet",
            "shut up",
            "chup",
            "quiet",
            "cancel",
            "mute"
        )

        private val COMMON_STOP_WORDS = setOf(
            "the", "and", "for", "are", "was", "were", "you", "your", "that", "this",
            "with", "from", "have", "has", "will", "can", "not", "but", "what", "how",
            "hai", "hain", "mein", "kar", "karo", "ke", "ki", "ko", "ka", "se", "aur",
            "nahi", "kya", "hum", "tum", "woh", "yeh", "sir", "yes", "now"
        )

        fun normalizeSpeechText(rawText: String): String {
            return rawText
                .lowercase()
                .replace(Regex("[^a-z\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        fun matchWakePhraseText(rawText: String): String? {
            val text = normalizeSpeechText(rawText)
            if (text.isBlank()) return null

            DIRECT_WAKE_PHRASES.firstOrNull { it in text }?.let { return it }

            val tokens = text.split(' ').filter { it.isNotBlank() }
            val tail = tokens.takeLast(5)
            if (tail.any { it in JARVIS_VARIANTS }) {
                return "jarvis"
            }
            for (i in 0 until tail.size - 1) {
                val joined = tail[i] + tail[i + 1]
                if (joined in JARVIS_VARIANTS || isPhoneticJarvisMatch(joined)) {
                    return joined
                }
            }
            // Match single-token phonetic near-miss to "jarvis" (edit distance <= 2, len >= 5)
            for (token in tail) {
                if (isPhoneticJarvisMatch(token)) {
                    return token
                }
            }
            // Match "<greeting> <near-miss>" including Gemini or soft Vosk substitutions
            for (i in 0 until tail.size - 1) {
                if (tail[i] in GREETING_PREFIXES) {
                    val next = tail[i + 1]
                    if (editDistance(next, "gemini") <= 1 && next.length >= 5) {
                        return "hey gemini"
                    }
                    if (editDistance(next, "jarvis") <= 2 && next.length >= 4) {
                        return "hey $next"
                    }
                }
            }
            return null
        }

        fun evaluateBargeInText(
            rawText: String,
            spokenReplyLower: String,
            isFinal: Boolean,
            hasAecOrHeadset: Boolean,
            speechEnergyRms: Double
        ): BargeInMatch? {
            val text = normalizeSpeechText(rawText)
            if (text.isBlank()) return null
            val ttsNormalized = normalizeSpeechText(spokenReplyLower)
            val tokens = text.split(' ').filter { it.isNotBlank() }

            // 1. Explicit wake phrase ("hey jarvis", "jarvis", "hey gemini")
            val wakeHit = matchWakePhraseText(text)
            if (wakeHit != null) {
                val isBareSingleWord = !wakeHit.contains(' ')
                val echoedInTts = ttsNormalized.isNotBlank() && wakeHit in ttsNormalized
                if (!echoedInTts || (!isBareSingleWord && hasAecOrHeadset) || speechEnergyRms >= 1300.0) {
                    val remainder = text.substringAfter(wakeHit, missingDelimiterValue = "").trim()
                    val meaningfulRemainder = if (remainder.split(' ').count { it.isNotBlank() } >= 2) remainder else ""
                    return BargeInMatch(BargeInAction.WAKE_AND_LISTEN, meaningfulRemainder)
                }
            }

            // 2. Explicit interrupt-and-listen words ("wait", "ruko", "suno", "listen", "hold on")
            val tailText = tokens.takeLast(5).joinToString(" ")
            for (phrase in LISTEN_INTERRUPT_PHRASES) {
                if (containsWholePhrase(tailText, phrase)) {
                    val echoed = ttsNormalized.isNotBlank() && containsWholePhrase(ttsNormalized, phrase)
                    if (!echoed || hasAecOrHeadset || speechEnergyRms >= 1250.0) {
                        val remainder = text.substringAfter(phrase, missingDelimiterValue = "").trim()
                        val meaningfulRemainder = if (remainder.split(' ').count { it.isNotBlank() } >= 2) remainder else ""
                        return BargeInMatch(BargeInAction.WAKE_AND_LISTEN, meaningfulRemainder)
                    }
                }
            }

            // 3. Explicit stop phrases ("stop", "stop speaking", "chup", "band karo", "cancel")
            for (phrase in STOP_ONLY_PHRASES) {
                if (containsWholePhrase(tailText, phrase)) {
                    val echoed = ttsNormalized.isNotBlank() && containsWholePhrase(ttsNormalized, phrase)
                    if (!echoed || hasAecOrHeadset || speechEnergyRms >= 1250.0) {
                        return BargeInMatch(BargeInAction.STOP_SPEECH_ONLY)
                    }
                }
            }
            if (containsWholePhrase(tokens.takeLast(3).joinToString(" "), "stop")) {
                val echoed = ttsNormalized.isNotBlank() && containsWholePhrase(ttsNormalized, "stop")
                if (!echoed || hasAecOrHeadset || speechEnergyRms >= 1250.0) {
                    val remainder = text.substringAfter("stop", missingDelimiterValue = "").trim()
                    return if (remainder.split(' ').count { it.isNotBlank() } >= 2) {
                        BargeInMatch(BargeInAction.WAKE_AND_LISTEN, remainder)
                    } else {
                        BargeInMatch(BargeInAction.STOP_SPEECH_ONLY)
                    }
                }
            }

            // 4. Direct conversational interruption (user asks/speaks a new non-echo command mid-answer)
            if (isEchoOfTts(tokens, ttsNormalized)) return null

            val contentTokens = tokens.filter { it.length >= 3 && it !in COMMON_STOP_WORDS }
            val ttsWordSet = ttsNormalized.split(' ').filter { it.isNotBlank() }.toSet()
            val nonEchoContentCount = contentTokens.count { it !in ttsWordSet }
            val minTokensMet = tokens.size >= 3 || (isFinal && tokens.size >= 2 && contentTokens.size >= 2)

            if (minTokensMet && contentTokens.size >= 2) {
                val ratio = nonEchoContentCount.toDouble() / contentTokens.size.toDouble()
                val strongEnoughSignal = hasAecOrHeadset || (speechEnergyRms >= 1150.0 && nonEchoContentCount == contentTokens.size)
                if (ratio >= 0.75 && strongEnoughSignal) {
                    return BargeInMatch(BargeInAction.NEW_COMMAND_BARGE_IN, text)
                }
            }

            return null
        }

        fun isEchoOfTts(spokenTokens: List<String>, ttsNormalized: String): Boolean {
            if (ttsNormalized.isBlank() || spokenTokens.isEmpty()) return false
            // If any 2-word phrase from decoded audio appears directly inside TTS output, it is speaker echo
            for (i in 0 until spokenTokens.size - 1) {
                val bigram = "${spokenTokens[i]} ${spokenTokens[i + 1]}"
                if (bigram in ttsNormalized) return true
            }
            val ttsWords = ttsNormalized.split(' ').filter { it.isNotBlank() }.toSet()
            val meaningful = spokenTokens.filter { it.length >= 3 && it !in COMMON_STOP_WORDS }
            if (meaningful.isEmpty()) return true
            val overlap = meaningful.count { it in ttsWords }
            return overlap.toDouble() / meaningful.size.toDouble() > 0.35
        }

        private fun containsWholePhrase(haystack: String, phrase: String): Boolean {
            if (haystack.isBlank() || phrase.isBlank()) return false
            return " $haystack ".contains(" $phrase ")
        }

        /**
         * Cuts low-frequency loudspeaker rumble (<270Hz) during Reels/Shorts or TTS playback
         * and boosts near-field voice cleanly based on filtered vocal energy.
         */
        fun preprocessPcmForWake(
            source: ShortArray,
            dest: ShortArray,
            length: Int,
            suppressSpeakerBass: Boolean,
            state: AudioPreprocessState
        ): Double {
            if (length <= 0) return 0.0
            val alpha = if (suppressSpeakerBass) 0.90f else 0.985f
            var sumSq = 0.0
            var prevIn = state.prevIn
            var prevOut = state.prevOut

            for (i in 0 until length) {
                val x = source[i].toFloat()
                val y = alpha * (prevOut + x - prevIn)
                prevIn = x
                prevOut = y
                val clamped = y.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                dest[i] = clamped.toShort()
                sumSq += clamped.toDouble() * clamped.toDouble()
            }
            state.prevIn = prevIn
            state.prevOut = prevOut

            val filteredRms = kotlin.math.sqrt(sumSq / length)
            if (filteredRms in 20.0..1500.0) {
                val gain = (2100.0 / filteredRms).coerceIn(1.2, 4.0)
                for (i in 0 until length) {
                    val boosted = (dest[i] * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    dest[i] = boosted.toShort()
                }
            }
            return filteredRms
        }

        private fun isPhoneticJarvisMatch(token: String): Boolean {
            if (token.length < 5 || token.length > 9) return false
            if (token == "service" || token == "services" || token == "canvas" || token == "nervous") return false
            val first = token.first()
            if (first !in charArrayOf('j', 'g', 'c', 'd', 't', 'h')) return false
            return editDistance(token, "jarvis") <= 2 || editDistance(token, "jervis") <= 1
        }

        private fun editDistance(a: String, b: String): Int {
            val dp = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                var prev = dp[0]
                dp[0] = i
                for (j in 1..b.length) {
                    val temp = dp[j]
                    dp[j] = if (a[i - 1] == b[j - 1]) {
                        prev
                    } else {
                        1 + minOf(prev, dp[j], dp[j - 1])
                    }
                    prev = temp
                }
            }
            return dp[b.length]
        }
    }

    fun extractSpokenCommandText(jsonText: String, isFinal: Boolean): String {
        if (jsonText.isBlank()) return ""
        return runCatching {
            val obj = JSONObject(jsonText)
            if (isFinal) obj.optString("text") else obj.optString("partial")
        }.getOrDefault("").trim()
    }

    fun releaseModel() {
        // Keep sharedCachedModel alive across service restarts unless process shuts down
    }

    private fun downloadAndExtractFirstAvailableModel(onProgress: (Int) -> Unit): Result<Unit> {
        val candidates = listOf(
            "vosk-model-small-en-in-0.4" to "https://alphacephei.com/vosk/models/vosk-model-small-en-in-0.4.zip",
            "vosk-model-small-en-us-0.15" to "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
        )
        var lastError: Throwable? = null
        for ((modelName, url) in candidates) {
            val res = downloadAndExtractModel(modelName, url, onProgress)
            if (res.isSuccess) return res
            lastError = res.exceptionOrNull()
        }
        return Result.failure(lastError ?: IllegalStateException("Offline wake-word model download failed."))
    }

    private fun downloadAndExtractModel(
        modelName: String,
        url: String,
        onProgress: (Int) -> Unit
    ): Result<Unit> {
        val tempZip = File(appContext.cacheDir, "$modelName.zip")
        return try {
            if (modelDir.exists()) modelDir.deleteRecursively()
            modelDir.mkdirs()

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "JarvisAndroidAssistant/1.0")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException("HTTP ${response.code} downloading wake-word model"))
                }
                val body = response.body
                    ?: return Result.failure(IllegalStateException("Empty wake-word model response"))
                val totalBytes = body.contentLength().coerceAtLeast(1L)

                body.byteStream().use { input ->
                    FileOutputStream(tempZip).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var copied = 0L
                        var lastPct = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            val pct = ((copied * 100L) / totalBytes).toInt().coerceIn(0, 99)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }

            unzipStrippingRoot(tempZip, modelDir)
            if (!File(modelDir, "am/final.mdl").exists()) {
                return Result.failure(IllegalStateException("Extracted wake-word model is incomplete."))
            }
            readyMarker.writeText(modelName)
            onProgress(100)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed downloading/extracting $modelName", e)
            modelDir.deleteRecursively()
            Result.failure(e)
        } finally {
            tempZip.delete()
        }
    }

    private fun unzipStrippingRoot(zipFile: File, targetDir: File) {
        val targetCanonical = targetDir.canonicalPath + File.separator
        ZipInputStream(BufferedInputStream(zipFile.inputStream())).use { zis ->
            var entry = zis.nextEntry
            val buf = ByteArray(16 * 1024)
            while (entry != null) {
                val cleanName = entry.name.substringAfter('/', missingDelimiterValue = entry.name)
                if (cleanName.isNotBlank()) {
                    val outFile = File(targetDir, cleanName)
                    val outCanonical = outFile.canonicalPath
                    if (!outCanonical.startsWith(targetCanonical)) {
                        throw SecurityException("Blocked unsafe zip entry: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            while (true) {
                                val read = zis.read(buf)
                                if (read <= 0) break
                                fos.write(buf, 0, read)
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }
}
