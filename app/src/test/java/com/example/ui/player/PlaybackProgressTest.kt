package com.example.ui.player

import com.example.data.Room
import com.example.data.VideoSourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PlaybackProgressTest {

    private fun room(
        sourceType: VideoSourceType,
        mediaUrl: String,
        mediaTitle: String = "",
        youtubeId: String? = null,
        positionMs: Long = 0L
    ) = Room(
        sourceType = sourceType.name,
        mediaUrl = mediaUrl,
        mediaTitle = mediaTitle,
        youtubeId = youtubeId,
        positionMs = positionMs
    )

    @Test
    fun youtubeKeyUsesVideoIdNotTitleOrUrlParameters() {
        val a = room(
            VideoSourceType.YOUTUBE,
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42s",
            "Never Gonna Give You Up"
        )
        val b = room(
            VideoSourceType.YOUTUBE,
            "https://youtu.be/dQw4w9WgXcQ?si=abc",
            "Different title"
        )
        assertEquals("yt:dQw4w9WgXcQ", PlaybackProgressStore.keyFor(a))
        assertEquals(PlaybackProgressStore.keyFor(a), PlaybackProgressStore.keyFor(b))
    }

    @Test
    fun differentYoutubeVideosGetDifferentKeys() {
        val a = room(VideoSourceType.YOUTUBE, "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "A")
        val b = room(VideoSourceType.YOUTUBE, "https://www.youtube.com/watch?v=oHg5SJYRHA0", "B")
        assertNotEquals(PlaybackProgressStore.keyFor(a), PlaybackProgressStore.keyFor(b))
    }

    @Test
    fun filmAndSeriesEpisodesAndLinksGetSeparateKeys() {
        val movie = room(VideoSourceType.DIRECT, "https://cdn.example/film.m3u8", "Film Adı")
        val ep1 = room(VideoSourceType.DIRECT, "https://cdn.example/ep1.m3u8", "Dizi S1B1")
        val ep2 = room(VideoSourceType.DIRECT, "https://cdn.example/ep2.m3u8", "Dizi S1B2")
        val link = room(VideoSourceType.DIRECT, "https://example.com/video.mp4", "Özel Link")
        assertNotEquals(PlaybackProgressStore.keyFor(movie), PlaybackProgressStore.keyFor(ep1))
        assertNotEquals(PlaybackProgressStore.keyFor(ep1), PlaybackProgressStore.keyFor(ep2))
        assertNotEquals(PlaybackProgressStore.keyFor(ep1), PlaybackProgressStore.keyFor(link))
        assertEquals(
            "media:DIRECT:Dizi S1B1",
            PlaybackProgressStore.keyFor(ep1)
        )
    }

    @Test
    fun emptyTitleFallsBackToUrl() {
        val link = room(VideoSourceType.DIRECT, "https://example.com/video.mp4", "")
        assertEquals("url:https://example.com/video.mp4", PlaybackProgressStore.keyFor(link))
    }
}
