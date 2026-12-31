package com.example.nuvio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun pickBestOrdersCategoryThenQuality() {
        val sub1080 = scraper("sub1080") to stream(quality = "1080p • Türkçe Altyazı")
        val sub720 = scraper("sub720") to stream(quality = "720p • Türkçe Altyazı")
        val dual1080 = scraper("dual1080") to stream(quality = "1080p • Çift Ses")
        val dual720 = scraper("dual720") to stream(quality = "720p • Çift Ses")
        val dub1080 = scraper("dub1080") to stream(quality = "1080p • Türkçe Dublaj")
        val dub720 = scraper("dub720") to stream(quality = "720p • Türkçe Dublaj")
        val dub480 = scraper("dub480") to stream(quality = "480p • Türkçe Dublaj")

        // Category is checked before quality: low-quality dublaj beats 1080p altyazı.
        assertEquals(
            "dub1080",
            NuvioLanguageFilter.pickBest(listOf(sub1080, sub720, dual1080, dual720, dub1080, dub720, dub480))?.first?.id
        )
        assertEquals(
            "dub720",
            NuvioLanguageFilter.pickBest(listOf(sub1080, sub720, dual1080, dual720, dub720, dub480))?.first?.id
        )
        assertEquals(
            "dub480",
            NuvioLanguageFilter.pickBest(listOf(sub1080, sub720, dual1080, dual720, dub480))?.first?.id
        )
        assertEquals(
            "dual1080",
            NuvioLanguageFilter.pickBest(listOf(sub1080, sub720, dual1080, dual720))?.first?.id
        )
        assertEquals(
            "dual720",
            NuvioLanguageFilter.pickBest(listOf(sub1080, sub720, dual720))?.first?.id
        )
        assertEquals(
            "sub1080",
            NuvioLanguageFilter.pickBest(listOf(sub720, sub1080))?.first?.id
        )
        assertEquals("sub720", NuvioLanguageFilter.pickBest(listOf(sub720))?.first?.id)
    }

    @Test
    fun pickBestReadsQualityFromTitleAndDescription() {
        val byTitle = scraper("title1080") to stream(title = "Film • 1080p • Türkçe Dublaj", quality = "auto")
        val byDescription = scraper("desc2160") to stream(description = "4K 2160p • Türkçe Dublaj", quality = "auto")
        val byQuality = scraper("q720") to stream(quality = "720p • Türkçe Dublaj")

        assertEquals("title1080", NuvioLanguageFilter.pickBest(listOf(byQuality, byTitle))?.first?.id)
        assertEquals("desc2160", NuvioLanguageFilter.pickBest(listOf(byTitle, byDescription))?.first?.id)
        assertEquals(2160, NuvioLanguageFilter.qualityScore(byDescription.second))
        assertEquals(1080, NuvioLanguageFilter.qualityScore(byTitle.second))
    }

    @Test
    fun pickBestPutsUnknownQualityLastWithinCategory() {
        val unknown = scraper("unknown") to stream(title = "Provider • Türkçe Dublaj", quality = "auto")
        val low = scraper("low") to stream(quality = "360p • Türkçe Dublaj")
        assertEquals("low", NuvioLanguageFilter.pickBest(listOf(unknown, low))?.first?.id)
        assertEquals(0, NuvioLanguageFilter.qualityScore(unknown.second))
        assertEquals("unknown", NuvioLanguageFilter.pickBest(listOf(unknown))?.first?.id)
    }

    @Test
    fun pickBestKeepsFirstOnEqualCategoryAndQuality() {
        val first = scraper("first", "Alpha") to stream(quality = "1080p • Türkçe Dublaj")
        val second = scraper("second", "Beta") to stream(quality = "1080p • Türkçe Dublaj")
        assertEquals("first", NuvioLanguageFilter.pickBest(listOf(first, second))?.first?.id)
        assertEquals("second", NuvioLanguageFilter.pickBest(listOf(second, first))?.first?.id)
    }

    @Test
    fun pickBestReturnsNullWhenNoEligibleStream() {
        val entries = listOf(
            scraper("a") to stream(title = "Provider • auto"),
            scraper("b") to stream(title = "Provider • English"),
            scraper("c") to stream(title = "Provider • Çoklu Altyazı")
        )
        assertNull(NuvioLanguageFilter.pickBest(entries))
    }

    @Test
    fun availabilityReportsTagsOnlyFromRealProviderStreams() {
        val dub = stream(title = "Film • 1080p • Türkçe Dublaj")
        val sub = stream(title = "Film • 720p • Türkçe Altyazı")
        val other = stream(title = "Film • English")
        val none = NuvioLanguageFilter.availability(listOf(other))
        assertFalse(none.hasAny)
        assertFalse(none.hasTurkishDub)
        assertFalse(none.hasTurkishSubtitle)

        val onlyDub = NuvioLanguageFilter.availability(listOf(dub, other))
        assertTrue(onlyDub.hasTurkishDub)
        assertFalse(onlyDub.hasTurkishSubtitle)

        val onlySub = NuvioLanguageFilter.availability(listOf(sub))
        assertFalse(onlySub.hasTurkishDub)
        assertTrue(onlySub.hasTurkishSubtitle)

        val both = NuvioLanguageFilter.availability(listOf(dub, sub, other))
        assertTrue(both.hasTurkishDub)
        assertTrue(both.hasTurkishSubtitle)
    }

    @Test
    fun availabilityHandlesDualAudioStreams() {
        val dualWithSub = stream(title = "Provider • 1080p • Türkçe Dublaj & Altyazı")
        val av = NuvioLanguageFilter.availability(listOf(dualWithSub))
        assertTrue(av.hasTurkishDub)
        assertTrue(av.hasTurkishSubtitle)

        val ciftSesOnly = stream(title = "Provider • 1080p • Çift Ses")
        val av2 = NuvioLanguageFilter.availability(listOf(ciftSesOnly))
        assertTrue(av2.hasTurkishDub)
        assertFalse(av2.hasTurkishSubtitle)
    }
}
