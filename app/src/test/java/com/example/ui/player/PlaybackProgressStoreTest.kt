package com.example.ui.player

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.Room
import com.example.data.VideoSourceType
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlaybackProgressStoreTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        val roomA = Room(VideoSourceType.YOUTUBE.name, "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "A", youtubeId = "dQw4w9WgXcQ")
        val roomB = Room(VideoSourceType.YOUTUBE.name, "https://www.youtube.com/watch?v=oHg5SJYRHA0", "B", youtubeId = "oHg5SJYRHA0")
        PlaybackProgressStore.clear(context, PlaybackProgressStore.keyFor(roomA))
        PlaybackProgressStore.clear(context, PlaybackProgressStore.keyFor(roomB))
    }

    @Test
    fun savedPositionIsPerKeyAndNewKeyStartsAtZero() {
        val roomA = Room(VideoSourceType.YOUTUBE.name, "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "A", youtubeId = "dQw4w9WgXcQ")
        val roomB = Room(VideoSourceType.YOUTUBE.name, "https://www.youtube.com/watch?v=oHg5SJYRHA0", "B", youtubeId = "oHg5SJYRHA0")
        val keyA = PlaybackProgressStore.keyFor(roomA)
        val keyB = PlaybackProgressStore.keyFor(roomB)

        PlaybackProgressStore.savePosition(context, keyA, 720_000L, 1_000_000L)

        assertEquals(720_000L, PlaybackProgressStore.savedPositionMs(context, keyA))
        assertEquals(0L, PlaybackProgressStore.savedPositionMs(context, keyB))
        assertEquals(720_000L, PlaybackProgressStore.resumePositionMs(context, roomA, keyA))
        assertEquals(0L, PlaybackProgressStore.resumePositionMs(context, roomB, keyB))
    }
}