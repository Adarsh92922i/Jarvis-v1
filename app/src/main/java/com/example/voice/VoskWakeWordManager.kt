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
        cachedModel?.let { return@withContext Result.success(it) }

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
            cachedModel = loaded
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
        if (jsonText.isBlank()) return null
        val text = runCatching {
            val obj = JSONObject(jsonText)
            if (isFinal) obj.optString("text") else obj.optString("partial")
        }.getOrDefault("")
        return matchWakePhraseText(text)
    }

    companion object {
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
            "hey jar was",
            "ok jar was",
            "hi jar was",
            "hey jar is",
            "ok jar is",
            "hi jar is",
            "hey jar wish",
            "hey jar this",
            "hey job is",
            "hey javis",
            "hey jarvish",
            "hey jarves",
            "hey jervis",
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
            "jarvus", "jarwis", "jarwas", "jaris", "jarwish", "jarthis"
        )

        fun matchWakePhraseText(rawText: String): String? {
            val text = rawText
                .lowercase()
                .replace(Regex("[^a-z\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (text.isBlank()) return null

            DIRECT_WAKE_PHRASES.firstOrNull { it in text }?.let { return it }

            val tokens = text.split(' ').filter { it.isNotBlank() }
            val tail = tokens.takeLast(4)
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
        runCatching { cachedModel?.close() }
        cachedModel = null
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
