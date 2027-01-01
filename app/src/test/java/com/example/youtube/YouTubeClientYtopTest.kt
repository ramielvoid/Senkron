package com.example.youtube

import com.example.data.MediaUrlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeClientYtopTest {
    @Test
    fun parseYtopTrendingKeepsValidIdsAndBuildsYouTubeUrl() {
        val html = """
            <h3>Most Popular Gaming</h3>
            <a class="yt-video" href="https://www.youtube.com/watch?v=dQw4w9WgXcQ"><strong>Channel One</strong></a><br/>
            <a class="yt-video" href="https://www.youtube.com/watch?v=dQw4w9WgXcQ">Title One</a>
            <a class="yt-video" href="https://www.youtube.com/watch?v=short"><strong>Bad</strong></a><br/>
            <a class="yt-video" href="https://www.youtube.com/watch?v=short">Bad Title</a>
        """.trimIndent()

        val results = YouTubeClient.parseYtopTrending(html)

        assertEquals(1, results.size)
        assertEquals("dQw4w9WgXcQ", results[0].videoId)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", results[0].url)
        assertEquals("Title One", results[0].title)
        assertEquals("Channel One", results[0].channel)
        assertTrue(MediaUrlParser.isSafeYouTubeId(results[0].videoId))
    }
}