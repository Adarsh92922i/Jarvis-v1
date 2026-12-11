package com.example

import com.example.ai.JarvisAiEngine
import com.example.ai.WebToolsService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class JarvisWebAndClockUnitTest {

    @Test
    fun parseGoogleNewsRss_extractsHeadlinesAndLinks() {
        val xml = """
            <rss><channel>
              <item>
                <title>India launches AI mission - Example News</title>
                <link>https://news.example.com/ai-mission</link>
                <pubDate>Fri, 11 Dec 2026 06:30:00 GMT</pubDate>
              </item>
            </channel></rss>
        """.trimIndent()

        val result = WebToolsService().parseGoogleNewsRss(xml)
        assertNotNull(result)
        assertTrue(result!!.summaryContext.contains("India launches AI mission"))
        assertEquals(listOf("https://news.example.com/ai-mission"), result.sourceLinks)
    }

    @Test
    fun parseDuckDuckGoHtml_unwrapsRedirectLinksAndSnippets() {
        val html = """
            <div class="result">
              <a rel="nofollow" class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.org%2Flive">Live Cricket Score</a>
              <a class="result__snippet" href="#">India leads by 45 runs in the second innings.</a>
            </div>
        """.trimIndent()

        val result = WebToolsService().parseDuckDuckGoHtml(html)
        assertNotNull(result)
        assertTrue(result!!.summaryContext.contains("Live Cricket Score"))
        assertTrue(result.summaryContext.contains("India leads by 45 runs"))
        assertEquals(listOf("https://example.org/live"), result.sourceLinks)
    }

    @Test
    fun systemClockContext_containsYearAndTimezone() {
        val formatted = JarvisAiEngine().formatCurrentSystemClockContext(Date(1797000000000L))
        assertTrue(formatted.contains("2026"))
        assertTrue(formatted.contains("["))
    }
}
