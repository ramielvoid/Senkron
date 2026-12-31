package com.example.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.ServiceList

class YouTubeTrendingKioskTest {

    @Test
    fun trendingKioskIsExplicitBecauseNewPipeDefaultIsLive() {
        val kioskList = ServiceList.YouTube.kioskList
        assertEquals("live", kioskList.defaultKioskId)
        assertTrue(kioskList.availableKiosks.contains(YouTubeClient.TRENDING_KIOSK_ID))
        assertNotEquals(kioskList.defaultKioskId, YouTubeClient.TRENDING_KIOSK_ID)
    }
}
