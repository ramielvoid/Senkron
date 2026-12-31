package com.example.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SabrSegmentBufferTest {
    @Test
    fun staleAppendIsIgnoredAfterReset() {
        val buffer = SabrSegmentBuffer()
        val oldGeneration = buffer.currentGeneration()
        buffer.appendSegment(byteArrayOf(1, 2), oldGeneration)

        buffer.reset()
        buffer.appendSegment(byteArrayOf(3, 4), oldGeneration)
        buffer.signalEndOfStream()

        val target = ByteArray(4)
        assertEquals(-1, buffer.read(target, 0, target.size))
    }

    @Test
    fun freshAppendIsReadableAfterReset() {
        val buffer = SabrSegmentBuffer()
        buffer.reset()
        val generation = buffer.currentGeneration()
        buffer.appendSegment(byteArrayOf(5, 6, 7), generation)
        buffer.signalEndOfStream()

        val target = ByteArray(3)
        assertEquals(3, buffer.read(target, 0, target.size))
        assertEquals(5, target[0].toInt())
    }
}