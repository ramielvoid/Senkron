package com.example.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SabrSeekPositionTest {
    @Test
    fun roundTripsSeekTime() {
        assertEquals(12_345L, SabrSeekPosition.targetMs(SabrSeekPosition.of(12_345L)))
    }

    @Test
    fun startIsNotSeek() {
        assertNull(SabrSeekPosition.targetMs(0L))
    }
}