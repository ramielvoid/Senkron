package com.example.nuvio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NuvioLanguageFilterTest {

    private fun scraper(id: String, name: String = id) = NuvioScraper(id = id, name = name, filename = "https://example.com/$id.js")

    private fun stream(
        title: String? = null,
        name: String? = null,
        quality: String? = null,
        language: String? = null,
        description: String? = null,
        subtitles: List<NuvioSubtitle> = emptyList()
    ) = NuvioStream(
        title = title,
        name = name,
        quality = quality,
        language = language,
        description = description,
        url = "https://example.com/stream.m3u8",
        subtitles = subtitles
    )

    @Test
    fun classifiesTurkishDublaj() {
        assertEquals(
            NuvioLanguageTier.TURKCE_DUBLAJ,
            NuvioLanguageFilter.classify(stream(title = "FilmDizi • 1080p • Türkçe Dublaj"))
        )
        assertEquals(
            NuvioLanguageTier.TURKCE_DUBLAJ,
            NuvioLanguageFilter.classify(stream(quality = "1080p • Türkçe Dublaj"))
        )
        assertEquals(
            NuvioLanguageTier.TURKCE_DUBLAJ,
            NuvioLanguageFilter.classify(stream(title = "Movie 720p", language = "Turkish Dublaj"))
        )
    }

    @Test
    fun classifiesCiftSesAndTurkishAltyazi() {
        assertEquals(
            NuvioLanguageTier.CIFT_SES,
            NuvioLanguageFilter.classify(stream(quality = "1080p • Çift Ses"))
        )
        assertEquals(
            NuvioLanguageTier.CIFT_SES,
            NuvioLanguageFilter.classify(stream(title = "Provider • 1080p • Türkçe Dual Audio"))
        )
        assertEquals(
            NuvioLanguageTier.CIFT_SES,
            NuvioLanguageFilter.classify(stream(title = "Provider • Türkçe Dublaj & Altyazı"))
        )
        assertEquals(
            NuvioLanguageTier.TURKCE_ALTYAZI,
            NuvioLanguageFilter.classify(stream(quality = "720p • Türkçe Altyazı"))
        )
        assertEquals(
            NuvioLanguageTier.TURKCE_ALTYAZI,
            NuvioLanguageFilter.classify(stream(title = "Provider", name = "Turkish Subtitles", quality = "auto"))
        )
    }

    @Test
    fun rejectsNonTurkishAndAmbiguousOptions() {
        assertNull(NuvioLanguageFilter.classify(stream(title = "Provider • auto")))
        assertNull(NuvioLanguageFilter.classify(stream(title = "Provider • Original")))
        assertNull(NuvioLanguageFilter.classify(stream(title = "Provider • Multi")))
        assertNull(NuvioLanguageFilter.classify(stream(title = "Provider • English")))
        assertNull(NuvioLanguageFilter.classify(stream(title = "Provider • Dublaj")))
        assertNull(NuvioLanguageFilter.classify(stream(title = "Provider • Altyazı")))
        assertNull(NuvioLanguageFilter.classify(stream(title = "Provider • Dual Audio")))
        assertNull(NuvioLanguageFilter.classify(stream(title = "Provider • Çoklu Altyazı")))
        // A Turkish subtitle track alone does not make a stream "Türkçe Altyazı" without a label.
        assertNull(
            NuvioLanguageFilter.classify(
                stream(
                    title = "Provider • 1080p",
                    subtitles = listOf(NuvioSubtitle(url = "https://example.com/tr.vtt", language = "Türkçe"))
                )
            )
        )
    }

    @Test
    fun keepsOnlyBestTierWithPriority() {
        val entries = listOf(
            scraper("b", "Beta") to stream(quality = "1080p • Türkçe Altyazı"),
            scraper("a", "Alpha") to stream(quality = "1080p • Çift Ses"),
            scraper("c", "Gamma") to stream(quality = "720p • Türkçe Dublaj"),
            scraper("d", "Delta") to stream(quality = "auto")
        )
        val result = NuvioLanguageFilter.filterAndSort(entries)
        assertEquals(1, result.size)
        assertEquals("c", result[0].first.id)
    }

    @Test
    fun fallsBackToCiftSesWhenNoDublaj() {
        val entries = listOf(
            scraper("a", "Alpha") to stream(quality = "1080p • Türkçe Altyazı"),
            scraper("b", "Beta") to stream(quality = "720p • Çift Ses"),
            scraper("c", "Gamma") to stream(quality = "1080p • Çift Ses"),
            scraper("d", "Delta") to stream(title = "Provider • auto")
        )
        val result = NuvioLanguageFilter.filterAndSort(entries)
        assertEquals(2, result.size)
        assertTrue(result.all { NuvioLanguageFilter.classify(it.second) == NuvioLanguageTier.CIFT_SES })
        // Same tier sorted by source name, then higher quality first.
        assertEquals("b", result[0].first.id)
        assertEquals("c", result[1].first.id)
    }

    @Test
    fun fallsBackToAltyaziWhenNoDublajOrCiftSes() {
        val entries = listOf(
            scraper("a", "Alpha") to stream(quality = "1080p • Türkçe Altyazı"),
            scraper("b", "Beta") to stream(quality = "720p • Türkçe Altyazı"),
            scraper("c", "Gamma") to stream(title = "Provider • English")
        )
        val result = NuvioLanguageFilter.filterAndSort(entries)
        assertEquals(2, result.size)
        assertTrue(result.all { NuvioLanguageFilter.classify(it.second) == NuvioLanguageTier.TURKCE_ALTYAZI })
    }

    @Test
    fun returnsEmptyWhenNoTurkishStreamExists() {
        val entries = listOf(
            scraper("a", "Alpha") to stream(title = "Provider • auto"),
            scraper("b", "Beta") to stream(title = "Provider • English")
        )
        assertTrue(NuvioLanguageFilter.filterAndSort(entries).isEmpty())
    }
}
