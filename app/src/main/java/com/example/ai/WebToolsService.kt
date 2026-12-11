package com.example.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class LiveSearchResult(
    val summaryContext: String,
    val sourceLinks: List<String>
)

class WebToolsService {

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    suspend fun fetchLiveWeather(locationQuery: String): Result<LiveSearchResult> =
        withContext(Dispatchers.IO) {
            try {
                val query = locationQuery.trim().ifBlank { "New Delhi" }
                val encoded = URLEncoder.encode(query, "UTF-8")
                val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=en&format=json"
                val geoBody = executeGet(geoUrl)
                    ?: return@withContext Result.failure(IllegalStateException("Weather geocoding service unreachable."))

                val geoJson = JSONObject(geoBody)
                val results = geoJson.optJSONArray("results")
                if (results == null || results.length() == 0) {
                    return@withContext Result.failure(IllegalStateException("Could not find location '$query' for live weather."))
                }

                val place = results.getJSONObject(0)
                val lat = place.getDouble("latitude")
                val lon = place.getDouble("longitude")
                val resolvedName = listOfNotNull(
                    place.optString("name").takeIf { it.isNotBlank() },
                    place.optString("admin1").takeIf { it.isNotBlank() },
                    place.optString("country").takeIf { it.isNotBlank() }
                ).joinToString(", ")

                val forecastUrl =
                    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m&timezone=auto"
                val weatherBody = executeGet(forecastUrl)
                    ?: return@withContext Result.failure(IllegalStateException("Weather forecast API unreachable."))

                val weatherJson = JSONObject(weatherBody)
                val current = weatherJson.getJSONObject("current")
                val temp = current.optDouble("temperature_2m")
                val feelsLike = current.optDouble("apparent_temperature")
                val humidity = current.optInt("relative_humidity_2m")
                val wind = current.optDouble("wind_speed_10m")
                val code = current.optInt("weather_code")
                val condition = decodeWmoWeatherCode(code)

                val summary = buildString {
                    appendLine("LIVE WEATHER DATA (Open-Meteo API):")
                    appendLine("Location: $resolvedName")
                    appendLine("Condition: $condition")
                    appendLine("Temperature: ${temp}°C (Feels like ${feelsLike}°C)")
                    appendLine("Humidity: ${humidity}%")
                    appendLine("Wind Speed: ${wind} km/h")
                }

                Result.success(
                    LiveSearchResult(
                        summaryContext = summary,
                        sourceLinks = listOf("https://open-meteo.com/en/docs")
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun searchWeb(query: String): Result<LiveSearchResult> =
        withContext(Dispatchers.IO) {
            try {
                val trimmed = query.trim()
                val encoded = URLEncoder.encode(trimmed, "UTF-8")
                val sources = mutableListOf<String>()
                val snippets = StringBuilder()

                // 1. DuckDuckGo Instant Answer API
                val ddgUrl = "https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1"
                executeGet(ddgUrl)?.let { body ->
                    val json = JSONObject(body)
                    val abstractText = json.optString("AbstractText")
                    val abstractUrl = json.optString("AbstractURL")
                    val answer = json.optString("Answer")
                    if (answer.isNotBlank()) {
                        snippets.appendLine("DuckDuckGo Direct Answer: $answer")
                    }
                    if (abstractText.isNotBlank()) {
                        snippets.appendLine("DuckDuckGo Summary: $abstractText")
                    }
                    if (abstractUrl.isNotBlank()) {
                        sources.add(abstractUrl)
                    }
                    val related = json.optJSONArray("RelatedTopics")
                    if (related != null) {
                        for (i in 0 until minOf(3, related.length())) {
                            val item = related.optJSONObject(i) ?: continue
                            val text = item.optString("Text")
                            val firstUrl = item.optString("FirstURL")
                            if (text.isNotBlank()) {
                                snippets.appendLine("- $text")
                            }
                            if (firstUrl.isNotBlank() && firstUrl !in sources) {
                                sources.add(firstUrl)
                            }
                        }
                    }
                }

                // 2. Wikipedia Search API
                val wikiUrl =
                    "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&utf8=&format=json&srlimit=4"
                executeGet(wikiUrl)?.let { body ->
                    val json = JSONObject(body)
                    val searchArray = json.optJSONObject("query")?.optJSONArray("search")
                    if (searchArray != null && searchArray.length() > 0) {
                        snippets.appendLine("Wikipedia Live Results:")
                        for (i in 0 until searchArray.length()) {
                            val item = searchArray.getJSONObject(i)
                            val title = item.optString("title")
                            val rawSnippet = item.optString("snippet")
                                .replace(Regex("<[^>]*>"), "")
                                .replace("&quot;", "\"")
                                .replace("&amp;", "&")
                            if (title.isNotBlank()) {
                                snippets.appendLine("• $title: $rawSnippet")
                                val pageUrl = "https://en.wikipedia.org/wiki/${URLEncoder.encode(title.replace(" ", "_"), "UTF-8")}"
                                if (pageUrl !in sources) sources.add(pageUrl)
                            }
                        }
                    }
                }

                if (snippets.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("No live online snippets were returned for '$trimmed'.")
                    )
                }

                Result.success(
                    LiveSearchResult(
                        summaryContext = snippets.toString().trim(),
                        sourceLinks = sources.take(5)
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun executeGet(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "JarvisAndroidAssistant/1.0")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            return response.body?.string()
        }
    }

    private fun decodeWmoWeatherCode(code: Int): String = when (code) {
        0 -> "Clear sky"
        1, 2, 3 -> "Partly cloudy"
        45, 48 -> "Foggy"
        51, 53, 55 -> "Light drizzle"
        61, 63, 65 -> "Rain"
        71, 73, 75 -> "Snowfall"
        80, 81, 82 -> "Rain showers"
        95, 96, 99 -> "Thunderstorm"
        else -> "Variable conditions (WMO $code)"
    }
}
