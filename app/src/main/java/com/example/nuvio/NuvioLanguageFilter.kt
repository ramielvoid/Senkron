package com.example.nuvio

import java.util.Locale

enum class NuvioLanguageTier(val label: String) {
    TURKCE_DUBLAJ("Türkçe Dublaj"),
    CIFT_SES("Çift Ses"),
    TURKCE_ALTYAZI("Türkçe Altyazı")
}

/**
 * Classifies a stream into one of the three accepted Turkish language tiers
 * (Türkçe Dublaj > Çift Ses > Türkçe Altyazı). Returns null for every other
 * language/option ("auto", "original", "multi", English, ambiguous labels, ...).
 */
object NuvioLanguageFilter {

    private val QUALITY_REGEX = Regex("""(?<!\d)(2160|1440|1080|720|576|480|360)(?!\d)""")

    fun normalize(text: String): String {
        val lower = text.lowercase(Locale.ROOT)
        val sb = StringBuilder(lower.length)
        for (ch in lower) {
            sb.append(
                when (ch) {
                    'ı', 'İ', 'i' -> 'i'
                    'ç' -> 'c'
                    'ş' -> 's'
                    'ğ' -> 'g'
                    'ö' -> 'o'
                    'ü' -> 'u'
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    fun classify(stream: NuvioStream): NuvioLanguageTier? {
        val subtitleText = stream.subtitles.joinToString(" ") { s ->
            listOfNotNull(s.language, s.name).joinToString(" ")
        }
        val hay = normalize(
            listOfNotNull(
                stream.title,
                stream.name,
                stream.description,
                stream.quality,
                stream.language,
                stream.provider,
                stream.type,
                subtitleText
            ).joinToString(" ")
        )
        val tokens = hay.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.toSet()

        // "Çoklu Altyazı" / "multi sub" / "multi" options are not Turkish-only entries.
        if (hay.contains("coklu") || tokens.contains("multi")) return null

        val hasTurkish = tokens.any { it == "tr" || it == "turk" || it == "turkish" || it == "turkce" } ||
            hay.contains("turkce") || hay.contains("turkish")

        val hasCiftSes = hay.contains("cift ses") || hay.contains("cift-ses") || hay.contains("cift sesli")
        val hasDual = tokens.contains("dual") || hay.contains("dual audio") || hay.contains("dual-audio")
        val hasDub = hay.contains("dublaj") || tokens.contains("dub") || tokens.contains("dubbed")
        val hasSub = hay.contains("altyazi") || tokens.contains("subtitle") || tokens.contains("subtitles") || tokens.contains("sub")

        val isDual = hasCiftSes || (hasDual && hasTurkish) || (hasDub && hasSub && hasTurkish)
        if (isDual) return NuvioLanguageTier.CIFT_SES
        if (hasDub && hasTurkish) return NuvioLanguageTier.TURKCE_DUBLAJ
        if (hasSub && hasTurkish) return NuvioLanguageTier.TURKCE_ALTYAZI
        return null
    }

    /** Which Turkish options the provider streams actually advertise. */
    data class TurkishAvailability(
        val hasTurkishDub: Boolean = false,
        val hasTurkishSubtitle: Boolean = false
    ) {
        val hasAny: Boolean get() = hasTurkishDub || hasTurkishSubtitle
    }

    /**
     * Derives the poster/detail tags from real provider stream metadata.
     * Never invents a tag when no stream advertises it.
     */
    fun availability(streams: List<NuvioStream>): TurkishAvailability {
        var dub = false
        var subtitle = false
        for (stream in streams) {
            when (classify(stream)) {
                NuvioLanguageTier.TURKCE_DUBLAJ -> dub = true
                NuvioLanguageTier.CIFT_SES -> {
                    dub = true
                    val hay = normalize(
                        listOfNotNull(
                            stream.title,
                            stream.name,
                            stream.description,
                            stream.quality,
                            stream.language
                        ).joinToString(" ")
                    )
                    if (hay.contains("altyazi")) subtitle = true
                }
                NuvioLanguageTier.TURKCE_ALTYAZI -> subtitle = true
                null -> Unit
            }
        }
        return TurkishAvailability(dub, subtitle)
    }

    /**
     * Quality score extracted from the plugin's quality, title and description fields.
     * Returns 0 when no resolution number is found (unknown quality, sorted last).
     */
    fun qualityScore(stream: NuvioStream): Int {
        val sources = listOf(stream.quality, stream.title, stream.description)
        for (source in sources) {
            if (source.isNullOrBlank()) continue
            val text = normalize(source)
            if (text.contains("4k") || text.contains("uhd")) return 2160
            val match = QUALITY_REGEX.find(text) ?: continue
            return match.groupValues[1].toInt()
        }
        return 0
    }

    /**
     * Picks the single best stream for automatic playback:
     * category first (Türkçe Dublaj > Çift Ses > Türkçe Altyazı), then quality
     * (2160 > 1440 > 1080 > 720 > 576 > 480 > 360 > unknown), then original order.
     */
    fun pickBest(entries: List<Pair<NuvioScraper, NuvioStream>>): Pair<NuvioScraper, NuvioStream>? {
        data class Candidate(
            val index: Int,
            val entry: Pair<NuvioScraper, NuvioStream>,
            val tier: NuvioLanguageTier,
            val quality: Int
        )
        val candidates = entries.mapIndexedNotNull { index, entry ->
            val tier = classify(entry.second) ?: return@mapIndexedNotNull null
            Candidate(index, entry, tier, qualityScore(entry.second))
        }
        return candidates.minWithOrNull(
            compareBy<Candidate>(
                { it.tier.ordinal },
                { -it.quality },
                { it.index }
            )
        )?.entry
    }

    /**
     * Keeps only the best available Turkish tier for this selection:
     * if any Türkçe Dublaj exists, show only those; otherwise only Çift Ses;
     * otherwise only Türkçe Altyazı. Sorted by tier, then source name, then quality.
     */
    fun filterAndSort(entries: List<Pair<NuvioScraper, NuvioStream>>): List<Pair<NuvioScraper, NuvioStream>> {
        data class Classified(
            val entry: Pair<NuvioScraper, NuvioStream>,
            val tier: NuvioLanguageTier,
            val qualityRank: Int
        )

        val classified = entries.mapNotNull { entry ->
            val tier = classify(entry.second) ?: return@mapNotNull null
            Classified(entry, tier, qualityRank(entry.second.quality))
        }
        if (classified.isEmpty()) return emptyList()
        val bestTier = classified.minOf { it.tier.ordinal }
        return classified
            .filter { it.tier.ordinal == bestTier }
            .sortedWith(
                compareBy<Classified>(
                    { it.entry.first.name.lowercase(Locale.ROOT) },
                    { it.entry.first.id },
                    { -it.qualityRank },
                    { it.entry.second.quality.orEmpty() }
                )
            )
            .map { it.entry }
    }

    private fun qualityRank(quality: String?): Int {
        val q = normalize(quality ?: return 0)
        return when {
            q.contains("2160") || q.contains("4k") || q.contains("uhd") -> 2160
            q.contains("1440") -> 1440
            q.contains("1080") || q.contains("fhd") || q.contains("fullhd") -> 1080
            q.contains("720") -> 720
            q.contains("480") -> 480
            q.contains("360") -> 360
            else -> 0
        }
    }
}
