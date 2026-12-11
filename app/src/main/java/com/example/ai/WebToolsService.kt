package com.example.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLDecoder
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
            .followRedirects(true)
            .build()
    }

    suspend fun fetchLiveWeather(locationQuery: String): Result<LiveSearchResult> =
        withContext(Dispatchers.IO) {
            try {
                val resolvedInput = locationQuery.trim().ifBlank {
                    detectApproximateCity() ?: "New Delhi"
                }
                val encoded = URLEncoder.encode(resolvedInput, "UTF-8")
                val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=en&format=json"
                val geoBody = executeGet(geoUrl)
                    ?: return@withContext Result.failure(IllegalStateException("Weather geocoding service unreachable."))

                val geoJson = JSONObject(geoBody)
                val results = geoJson.optJSONArray("results")
                if (results == null || results.length() == 0) {
                    return@withContext Result.failure(IllegalStateException("Could not find location '$resolvedInput' for live weather."))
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
                    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1"
                val weatherBody = executeGet(forecastUrl)
                    ?: return@withContext Result.failure(IllegalStateException("Weather forecast API unreachable."))

                val weatherJson = JSONObject(weatherBody)
                val current = weatherJson.getJSONObject("current")
                val temp = current.optDouble("temperature_2m")
                val feelsLike = current.optDouble("apparent_temperature")
                val humidity = current.optInt("relative_humidity_2m")
                val wind = current.optDouble("wind_speed_10m")
                val code = current.optInt("weather_code")
                val obsTime = current.optString("time")
                val condition = decodeWmoWeatherCode(code)

                val daily = weatherJson.optJSONObject("daily")
                val maxTemp = daily?.optJSONArray("temperature_2m_max")?.optDouble(0)
                val minTemp = daily?.optJSONArray("temperature_2m_min")?.optDouble(0)

                val summary = buildString {
                    appendLine("LIVE WEATHER DATA (Open-Meteo API):")
                    appendLine("Location: $resolvedName")
                    if (obsTime.isNotBlank()) appendLine("Local Observation Time: $obsTime")
                    appendLine("Condition: $condition")
                    appendLine("Current Temperature: ${temp}°C (Feels like ${feelsLike}°C)")
                    if (maxTemp != null && !maxTemp.isNaN() && minTemp != null && !minTemp.isNaN()) {
                        appendLine("Today's Range: High ${maxTemp}°C / Low ${minTemp}°C")
                    }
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
                if (trimmed.isBlank()) {
                    return@withContext Result.failure(IllegalStateException("Empty web search query."))
                }

                // Direct URL inspection if the user provided a link
                val urlMatch = URL_REGEX.find(trimmed)?.value
                if (urlMatch != null) {
                    val pageRes = fetchUrlSummary(urlMatch)
                    if (pageRes.isSuccess) return@withContext pageRes
                }

                val encoded = URLEncoder.encode(trimmed, "UTF-8")
                val isGenericNews = GENERIC_NEWS_PATTERN.matches(trimmed.lowercase())

                coroutineScope {
                    val ddgHtmlDeferred = async {
                        runCatching { fetchDuckDuckGoHtml(encoded) }.getOrNull()
                    }
                    val newsRssDeferred = async {
                        runCatching { fetchGoogleNewsRss(encoded, isGenericNews) }.getOrNull()
                    }
                    val ddgInstantDeferred = async {
                        runCatching { fetchDuckDuckGoInstant(encoded) }.getOrNull()
                    }
                    val wikiDeferred = async {
                        runCatching { fetchWikipediaSearch(encoded) }.getOrNull()
                    }

                    val ddgHtml = ddgHtmlDeferred.await()
                    val newsRss = newsRssDeferred.await()
                    val ddgInstant = ddgInstantDeferred.await()
                    val wiki = wikiDeferred.await()

                    val snippets = StringBuilder()
                    val sources = mutableListOf<String>()

                    fun appendPart(part: LiveSearchResult?) {
                        if (part == null) return
                        if (part.summaryContext.isNotBlank()) {
                            snippets.appendLine(part.summaryContext)
                            snippets.appendLine()
                        }
                        part.sourceLinks.forEach { link ->
                            if (link.isNotBlank() && link !in sources) {
                                sources.add(link)
                            }
                        }
                    }

                    if (isGenericNews || "news" in trimmed.lowercase() || "headline" in trimmed.lowercase() || "khabar" in trimmed.lowercase()) {
                        appendPart(newsRss)
                        appendPart(ddgHtml)
                        appendPart(ddgInstant)
                        appendPart(wiki)
                    } else {
                        appendPart(ddgInstant)
                        appendPart(ddgHtml)
                        appendPart(newsRss)
                        appendPart(wiki)
                    }

                    if (snippets.isBlank()) {
                        return@coroutineScope Result.failure(
                            IllegalStateException("No live online results were returned for '$trimmed'.")
                        )
                    }

                    Result.success(
                        LiveSearchResult(
                            summaryContext = snippets.toString().trim(),
                            sourceLinks = sources.take(6)
                        )
                    )
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun deepResearch(topic: String): Result<LiveSearchResult> =
        withContext(Dispatchers.IO) {
            try {
                val clean = topic.trim()
                if (clean.isBlank()) {
                    return@withContext Result.failure(IllegalStateException("Empty research topic."))
                }
                val queries = listOf(
                    clean,
                    "$clean latest 2026 analysis facts",
                    "$clean key statistics comparison impact"
                )
                coroutineScope {
                    val results = queries.map { q ->
                        async { runCatching { searchWeb(q).getOrNull() }.getOrNull() }
                    }.mapNotNull { it.await() }

                    if (results.isEmpty()) {
                        return@coroutineScope Result.failure(
                            IllegalStateException("Deep Research could not reach live sources for '$clean'.")
                        )
                    }

                    val combinedSummary = StringBuilder("MULTI-SOURCE DEEP RESEARCH BRIEF FOR: $clean\n\n")
                    val allSources = mutableListOf<String>()
                    results.forEachIndexed { idx, res ->
                        combinedSummary.appendLine("=== Research Angle ${idx + 1}: ${queries[idx]} ===")
                        combinedSummary.appendLine(res.summaryContext)
                        combinedSummary.appendLine()
                        res.sourceLinks.forEach { link ->
                            if (link.isNotBlank() && link !in allSources) allSources.add(link)
                        }
                    }

                    Result.success(
                        LiveSearchResult(
                            summaryContext = combinedSummary.toString().trim(),
                            sourceLinks = allSources.take(10)
                        )
                    )
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun fetchUrlSummary(url: String): Result<LiveSearchResult> =
        withContext(Dispatchers.IO) {
            try {
                val html = executeGet(url, browserUa = true)
                    ?: return@withContext Result.failure(IllegalStateException("Could not reach $url"))

                val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.getOrNull(1)
                    ?.let(::cleanHtmlText)
                    .orEmpty()

                val cleanedBody = html
                    .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
                    .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
                    .replace(Regex("(?is)<noscript[^>]*>.*?</noscript>"), " ")
                    .let(::cleanHtmlText)
                    .take(3600)

                if (cleanedBody.isBlank()) {
                    return@withContext Result.failure(IllegalStateException("Webpage at $url had no readable text."))
                }

                val summary = buildString {
                    appendLine("LIVE WEBPAGE CONTENT ($url):")
                    if (title.isNotBlank()) appendLine("Title: $title")
                    appendLine(cleanedBody)
                }

                Result.success(LiveSearchResult(summaryContext = summary.trim(), sourceLinks = listOf(url)))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun detectApproximateCity(): String? = runCatching {
        val body = executeGet("https://ipwho.is/") ?: return@runCatching null
        val json = JSONObject(body)
        if (!json.optBoolean("success", true)) return@runCatching null
        json.optString("city").takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun fetchDuckDuckGoHtml(encodedQuery: String): LiveSearchResult? {
        val url = "https://html.duckduckgo.com/html/?q=$encodedQuery"
        val html = executeGet(url, browserUa = true) ?: return null
        return parseDuckDuckGoHtml(html)
    }

    private fun fetchGoogleNewsRss(encodedQuery: String, headlinesOnly: Boolean): LiveSearchResult? {
        val url = if (headlinesOnly) {
            "https://news.google.com/rss?hl=en-IN&gl=IN&ceid=IN:en"
        } else {
            "https://news.google.com/rss/search?q=$encodedQuery&hl=en-IN&gl=IN&ceid=IN:en"
        }
        val xml = executeGet(url, browserUa = false) ?: return null
        return parseGoogleNewsRss(xml)
    }

    private fun fetchDuckDuckGoInstant(encodedQuery: String): LiveSearchResult? {
        val ddgUrl = "https://api.duckduckgo.com/?q=$encodedQuery&format=json&no_html=1&skip_disambig=1"
        val body = executeGet(ddgUrl) ?: return null
        val json = JSONObject(body)
        val sb = StringBuilder()
        val links = mutableListOf<String>()

        val answer = json.optString("Answer")
        val abstractText = json.optString("AbstractText")
        val abstractUrl = json.optString("AbstractURL")
        if (answer.isNotBlank()) sb.appendLine("Direct Instant Answer: $answer")
        if (abstractText.isNotBlank()) sb.appendLine("Summary: $abstractText")
        if (abstractUrl.isNotBlank()) links.add(abstractUrl)

        val related = json.optJSONArray("RelatedTopics")
        if (related != null) {
            for (i in 0 until minOf(3, related.length())) {
                val item = related.optJSONObject(i) ?: continue
                val text = item.optString("Text")
                val firstUrl = item.optString("FirstURL")
                if (text.isNotBlank()) sb.appendLine("• $text")
                if (firstUrl.isNotBlank() && firstUrl !in links) links.add(firstUrl)
            }
        }
        return if (sb.isBlank()) null else LiveSearchResult(sb.toString().trim(), links)
    }

    private fun fetchWikipediaSearch(encodedQuery: String): LiveSearchResult? {
        val wikiUrl =
            "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encodedQuery&utf8=&format=json&srlimit=3"
        val body = executeGet(wikiUrl) ?: return null
        val json = JSONObject(body)
        val searchArray = json.optJSONObject("query")?.optJSONArray("search") ?: return null
        if (searchArray.length() == 0) return null

        val sb = StringBuilder("Wikipedia Live Results:\n")
        val links = mutableListOf<String>()
        for (i in 0 until searchArray.length()) {
            val item = searchArray.getJSONObject(i)
            val title = item.optString("title")
            val rawSnippet = cleanHtmlText(item.optString("snippet"))
            if (title.isNotBlank()) {
                sb.appendLine("• $title: $rawSnippet")
                val pageUrl = "https://en.wikipedia.org/wiki/${URLEncoder.encode(title.replace(" ", "_"), "UTF-8")}"
                links.add(pageUrl)
            }
        }
        return LiveSearchResult(sb.toString().trim(), links)
    }

    internal fun parseDuckDuckGoHtml(html: String): LiveSearchResult? {
        val titleMatches = DDG_TITLE_REGEX.findAll(html).toList()
        if (titleMatches.isEmpty()) return null
        val snippetMatches = DDG_SNIPPET_REGEX.findAll(html).toList()

        val sb = StringBuilder("Live Web Search Results:\n")
        val links = mutableListOf<String>()
        val count = minOf(5, titleMatches.size)
        for (i in 0 until count) {
            val rawHref = titleMatches[i].groupValues[1]
            val title = cleanHtmlText(titleMatches[i].groupValues[2])
            val snippet = snippetMatches.getOrNull(i)?.groupValues?.getOrNull(1)?.let(::cleanHtmlText).orEmpty()
            val cleanUrl = unwrapDuckDuckGoRedirect(rawHref)
            if (title.isNotBlank()) {
                sb.appendLine("• $title${if (snippet.isNotBlank()) " — $snippet" else ""}")
                if (cleanUrl.startsWith("http") && cleanUrl !in links) {
                    links.add(cleanUrl)
                }
            }
        }
        return if (links.isEmpty() && sb.lines().size <= 1) null else LiveSearchResult(sb.toString().trim(), links)
    }

    internal fun parseGoogleNewsRss(xml: String): LiveSearchResult? {
        val items = RSS_ITEM_REGEX.findAll(xml).take(5).toList()
        if (items.isEmpty()) return null

        val sb = StringBuilder("Live Google News Headlines:\n")
        val links = mutableListOf<String>()
        for (match in items) {
            val block = match.groupValues[1]
            val title = RSS_TITLE_REGEX.find(block)?.groupValues?.getOrNull(1)?.let(::cleanHtmlText).orEmpty()
            val pubDate = RSS_PUBDATE_REGEX.find(block)?.groupValues?.getOrNull(1)?.let(::cleanHtmlText).orEmpty()
            val link = RSS_LINK_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (title.isNotBlank()) {
                val datePart = if (pubDate.isNotBlank()) " ($pubDate)" else ""
                sb.appendLine("• $title$datePart")
                if (link.startsWith("http") && link !in links) {
                    links.add(link)
                }
            }
        }
        return if (sb.lines().size <= 1) null else LiveSearchResult(sb.toString().trim(), links)
    }

    private fun unwrapDuckDuckGoRedirect(rawHref: String): String {
        val normalized = if (rawHref.startsWith("//")) "https:$rawHref" else rawHref
        val uddgMatch = Regex("[?&]uddg=([^&]+)").find(normalized)?.groupValues?.getOrNull(1)
        return if (uddgMatch != null) {
            runCatching { URLDecoder.decode(uddgMatch, "UTF-8") }.getOrDefault(normalized)
        } else {
            normalized
        }
    }

    private fun cleanHtmlText(raw: String): String {
        return raw
            .replace(Regex("<![\\[CDATA\\[]*"), "")
            .replace("]]>", "")
            .replace(Regex("<[^>]*>"), " ")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun executeGet(url: String, browserUa: Boolean = false): String? {
        val ua = if (browserUa) {
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        } else {
            "JarvisAndroidAssistant/1.0"
        }
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Accept-Language", "en-IN,en;q=0.9")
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

    companion object {
        private val URL_REGEX = Regex("https?://\\S+")
        private val GENERIC_NEWS_PATTERN = Regex("^(?:latest|today'?s?|current|breaking|aaj ki)?\\s*(?:news|headlines|taaza khabar|khabar)$")
        private val DDG_TITLE_REGEX = Regex("(?is)<a[^>]*class=\"[^\"]*result__a[^\"]*\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>")
        private val DDG_SNIPPET_REGEX = Regex("(?is)<a[^>]*class=\"[^\"]*result__snippet[^\"]*\"[^>]*>(.*?)</a>")
        private val RSS_ITEM_REGEX = Regex("(?is)<item>(.*?)</item>")
        private val RSS_TITLE_REGEX = Regex("(?is)<title>(.*?)</title>")
        private val RSS_PUBDATE_REGEX = Regex("(?is)<pubDate>(.*?)</pubDate>")
        private val RSS_LINK_REGEX = Regex("(?is)<link>(.*?)</link>")
    }
}
