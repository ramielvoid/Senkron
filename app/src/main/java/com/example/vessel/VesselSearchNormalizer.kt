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
            .replace('i', 'i')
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
}
