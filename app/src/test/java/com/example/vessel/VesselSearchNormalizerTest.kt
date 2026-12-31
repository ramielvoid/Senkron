package com.example.vessel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VesselSearchNormalizerTest {
    @Test
    fun turkishHyphenAndAsciiVariantsNormalizeToSameText() {
        assertEquals("orumcek adam", VesselSearchNormalizer.normalize("örümcek adam"))
        assertEquals("orumcek adam", VesselSearchNormalizer.normalize("Örümcek-Adam"))
        assertEquals("orumcek adam", VesselSearchNormalizer.normalize("orumcek adam"))
        assertEquals("kis uykusu", VesselSearchNormalizer.normalize("Kış Uykusu!"))
        assertEquals("sahsiyet", VesselSearchNormalizer.normalize("Şahsiyet"))
    }

    @Test
    fun matchesFindsAllTurkishVariantsButNotUnrelatedTitles() {
        assertTrue(VesselSearchNormalizer.matches("örümcek adam", "Örümcek-Adam"))
        assertTrue(VesselSearchNormalizer.matches("örümcek adam", "orumcek adam"))
        assertTrue(VesselSearchNormalizer.matches("Örümcek-Adam", "örümcek adam"))
        assertTrue(VesselSearchNormalizer.matches("orumcek adam", "Örümcek Adam"))
        assertTrue(VesselSearchNormalizer.matches("sahsiyet", "Şahsiyet"))
        assertTrue(VesselSearchNormalizer.matches("kış uykusu", "Kis Uykusu"))
        assertFalse(VesselSearchNormalizer.matches("örümcek adam", "Başlangıç"))
    }

    @Test
    fun engineQueryKeepsTurkishLettersAndDropsPunctuation() {
        assertEquals("örümcek adam", VesselSearchNormalizer.toEngineQuery("  Örümcek-Adam  "))
        assertEquals("kış uykusu", VesselSearchNormalizer.toEngineQuery("Kış  Uykusu"))
    }

    @Test
    fun queryVariantsIncludeExactNormalizedFoldedAndTokenForms() {
        val variants = VesselSearchNormalizer.buildQueryVariants("Örümcek-Adam")
        assertTrue(variants.contains("Örümcek-Adam"))
        assertTrue(variants.contains("örümcek adam"))
        assertTrue(variants.contains("orumcek adam"))
        assertTrue(variants.contains("örümcek"))
        assertTrue(variants.contains("adam"))
        assertTrue(variants.contains("orumcek"))
        assertEquals(variants.size, variants.distinct().size)
        assertTrue(VesselSearchNormalizer.isExactQueryVariant("örümcek adam", "orumcek adam"))
        assertFalse(VesselSearchNormalizer.isExactQueryVariant("örümcek adam", "örümcek"))
    }

    @Test
    fun mergeOfShortQueryReturnsWholeSpiderManFamilyAndFiltersNoise() {
        val items = listOf(
            VesselMediaItem("1", "Örümcek Adam", pluginId = "hdfilmcehennemi", pluginName = "HDFilmCehennemi"),
            VesselMediaItem("2", "Örümcek Adam 2", pluginId = "hdfilmcehennemi", pluginName = "HDFilmCehennemi"),
            VesselMediaItem("3", "Örümcek Adam 3", pluginId = "hdfilmcehennemi", pluginName = "HDFilmCehennemi"),
            VesselMediaItem("nwh", "Örümcek Adam: No Way Home", pluginId = "hdfilmcehennemi", pluginName = "HDFilmCehennemi"),
            VesselMediaItem("x", "Başlangıç", pluginId = "hdfilmcehennemi", pluginName = "HDFilmCehennemi")
        )
        val candidates = listOf(
            "örümcek adam" to items[0],
            "orumcek adam" to items[1],
            "örümcek" to items[2],
            "orumcek adam" to items[3],
            "adam" to items[4],
            "örümcek" to items[2]
        )
        val shortQuery = VesselSearchMerger.merge("örümcek adam", candidates)
        assertEquals(4, shortQuery.size)
        assertTrue(shortQuery.any { it.title == "Örümcek Adam 2" })
        assertTrue(shortQuery.any { it.title == "Örümcek Adam: No Way Home" })
        assertFalse(shortQuery.any { it.title == "Başlangıç" })

        val numberedQuery = VesselSearchMerger.merge(
            "örümcek adam 2",
            listOf(
                "örümcek adam 2" to items[1],
                "örümcek" to items[0],
                "örümcek" to items[1],
                "2" to items[2]
            )
        )
        assertEquals(listOf("Örümcek Adam 2"), numberedQuery.map { it.title })
        // Every result of the numbered query belongs to the family returned by the short query.
        assertTrue(shortQuery.map { it.title }.containsAll(numberedQuery.map { it.title }))
    }
}
