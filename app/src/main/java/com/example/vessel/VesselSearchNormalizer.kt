package com.example.vessel

import java.util.Locale

/**
 * Turkish-aware, punctuation/hyphen/whitespace-insensitive search normalization.
 *
 * "örümcek adam", "Örümcek-Adam" and "orumcek adam" all normalize to "orumcek adam".
 */
object VesselSearchNormalizer {
    private val turkishLowerLocale = Locale("tr", "TR")

    /** Trims, collapses punctuation/whitespace, and folds Turkish letters to ASCII for matching. */
    fun normalize(text: String): String {
        val folded = text.lowercase(turkishLowerLocale)
            .replace('ı', 'i')
            .replace('İ', 'i')
            .replace('ö', 'o')
            .replace('ü', 'u')
            .replace('ş', 's')
            .replace('ç', 'c')
            .replace('ğ', 'g')
        val sb = StringBuilder(folded.length)
        var lastWasSpace = true
        for (ch in folded) {
            val isAllowed = ch.isLetterOrDigit()
            if (isAllowed) {
                sb.append(ch)
                lastWasSpace = false
            } else if (!lastWasSpace) {
                sb.append(' ')
                lastWasSpace = true
            }
        }
        return sb.toString().trim()
    }

    /** Returns true when every token of [query] appears in [title] after normalization. */
    fun matches(query: String, title: String): Boolean {
        val nq = normalize(query)
        if (nq.isEmpty()) return true
        val nt = normalize(title)
        if (nt.isEmpty()) return false
        if (nt.contains(nq)) return true
        val tokens = nq.split(' ').filter { it.isNotEmpty() }
        return tokens.isNotEmpty() && tokens.all { nt.contains(it) }
    }

    /**
     * Query sent to the native engine: Turkish-aware lowercase, punctuation and
     * hyphens replaced with spaces, whitespace collapsed. Turkish letters are kept
     * because the Rust engine matches titles with ASCII-only lowercase.
     */
    fun toEngineQuery(query: String): String {
        val lowered = query.trim().lowercase(turkishLowerLocale)
        val sb = StringBuilder(lowered.length)
        var lastWasSpace = true
        for (ch in lowered) {
            val isAllowed = ch.isLetterOrDigit()
            if (isAllowed) {
                sb.append(ch)
                lastWasSpace = false
            } else if (!lastWasSpace) {
                sb.append(' ')
                lastWasSpace = true
            }
        }
        return sb.toString().trim()
    }

    /**
     * Different query forms to try against the engine and the plugin search endpoints:
     * the exact input, the engine-normalized form, the ASCII-folded form, plus the
     * individual tokens and adjacent token pairs. The result is de-duplicated and
     * keeps the most specific query first.
     */
    fun buildQueryVariants(query: String): List<String> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val out = LinkedHashSet<String>()
        out.add(trimmed)
        val engineQuery = toEngineQuery(trimmed)
        if (engineQuery.isNotEmpty()) out.add(engineQuery)
        val folded = normalize(trimmed)
        if (folded.isNotEmpty()) out.add(folded)

        // Token variants help when a plugin or the engine cannot match the full phrase.
        val foldedTokens = folded.split(' ').filter { it.length >= 2 }
        val engineTokens = engineQuery.split(' ').filter { it.length >= 2 }
        val tokens = LinkedHashSet<String>().apply {
            addAll(engineTokens)
            addAll(foldedTokens)
        }
        tokens.forEach { out.add(it) }
        if (engineTokens.size >= 2) {
            for (i in 0 until engineTokens.size - 1) {
                out.add("${engineTokens[i]} ${engineTokens[i + 1]}")
            }
        }
        return out.toList()
    }

    /** True when [variant] is the exact user query (after normalization). */
    fun isExactQueryVariant(query: String, variant: String): Boolean {
        val nq = normalize(query)
        return nq.isNotEmpty() && nq == normalize(variant)
    }

    /** True when [variant] is one of the full-phrase variants (not a single token). */
    fun isFullQueryVariant(query: String, variant: String): Boolean {
        val nq = normalize(query)
        val nv = normalize(variant)
        if (nq.isEmpty() || nv.isEmpty()) return false
        return nq == nv || toEngineQuery(query) == toEngineQuery(variant)
    }
}

/**
 * Merges results returned for several query variants, filters noise and de-duplicates
 * items by plugin/native id. Results returned for the full query are trusted; results
 * from token variants must still match every query token to be kept.
 */
object VesselSearchMerger {
    fun merge(
        query: String,
        candidates: List<Pair<String, VesselMediaItem>>
    ): List<VesselMediaItem> {
        val nq = VesselSearchNormalizer.normalize(query)
        if (nq.isEmpty()) return emptyList()
        val accepted = mutableListOf<Pair<Int, VesselMediaItem>>()
        val seen = mutableSetOf<String>()
        candidates.forEachIndexed { index, (variant, item) ->
            if (item.title.isBlank()) return@forEachIndexed
            val trusted = VesselSearchNormalizer.isExactQueryVariant(query, variant)
            val matches = trusted || VesselSearchNormalizer.matches(query, item.title)
            if (!matches) return@forEachIndexed
            val key = if (item.pluginId.isNotBlank() && item.id.isNotBlank()) {
                "${item.pluginId}:${item.id}"
            } else {
                "${item.pluginId}:${VesselSearchNormalizer.normalize(item.title)}:${item.year ?: 0}"
            }
            if (!seen.add(key)) return@forEachIndexed
            val nt = VesselSearchNormalizer.normalize(item.title)
            val score = when {
                nt.startsWith(nq) -> 0
                nt.contains(nq) -> 1
                else -> 2
            }
            accepted.add(score * 1_000_000 + index to item)
        }
        return accepted.sortedBy { it.first }.map { it.second }
    }
}
