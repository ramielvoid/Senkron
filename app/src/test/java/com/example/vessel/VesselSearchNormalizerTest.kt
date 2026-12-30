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
}
