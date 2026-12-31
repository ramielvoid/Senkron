package com.example.live

import java.text.Normalizer
import java.util.Locale

/** The fixed Live TV category order required by the Canlı TV tab. */
enum class LiveTvCategory(val label: String, val slug: String) {
    ALL("Tüm Kanallar", "tum"),
    ULUSAL("Ulusal", "ulusal"),
    YEREL("Yerel", "yerel"),
    SPOR("Spor", "spor"),
    BELGESEL("Belgesel", "belgesel"),
    HABER("Haber", "haber"),
    DINI("Dini", "dini"),
    COCUK("Çocuk", "cocuk"),
    MUZIK("Müzik", "muzik");

    companion object {
        val ordered: List<LiveTvCategory> = entries.toList()
    }
}

data class LiveChannel(
    val id: String,
    val name: String,
    val logoUrl: String? = null,
    val description: String = "",
    val genres: List<String> = emptyList()
)

data class LiveTvStream(
    val url: String,
    val title: String,
    val headers: Map<String, String> = emptyMap(),
    val isLive: Boolean = true
)

data class LiveTvResolver(
    val type: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val params: Map<String, String> = emptyMap(),
    val label: String = ""
)

/** Turkish-aware, case-insensitive text normalization for channel search and genre matching. */
object LiveTvText {
    fun normalize(raw: String): String {
        val lower = raw.trim().lowercase(Locale.forLanguageTag("tr-TR"))
            .replace('ı', 'i')
            .replace('İ', 'i')
        val decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        for (ch in decomposed) {
            when {
                Character.getType(ch) == Character.NON_SPACING_MARK.toInt() -> Unit
                ch == 'ç' -> sb.append('c')
                ch == 'ş' -> sb.append('s')
                ch == 'ğ' -> sb.append('g')
                ch == 'ö' -> sb.append('o')
                ch == 'ü' -> sb.append('u')
                else -> sb.append(ch)
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    /** True when every query token occurs in [text] after Turkish normalization. */
    fun matches(text: String, query: String): Boolean {
        val q = normalize(query)
        if (q.isEmpty()) return true
        val hay = normalize(text)
        return q.split(' ').filter { it.isNotEmpty() }.all { hay.contains(it) }
    }
}

object LiveTvCategories {
    private val aliases: Map<LiveTvCategory, Set<String>> = mapOf(
        LiveTvCategory.ULUSAL to setOf(
            "ulusal", "national", "genel"
        ),
        LiveTvCategory.YEREL to setOf(
            "yerel", "local", "bolgesel", "sehir", "il", "ilce"
        ),
        LiveTvCategory.SPOR to setOf(
            "spor", "sport", "sports", "futbol", "basketbol"
        ),
        LiveTvCategory.BELGESEL to setOf(
            "belgesel", "documentary", "belgesel & yasam", "yasam", "dogal yasam"
        ),
        LiveTvCategory.HABER to setOf(
            "haber", "news", "haberler", "guncel"
        ),
        LiveTvCategory.DINI to setOf(
            "dini", "din", "dini icerik", "islami", "religious", "kuran"
        ),
        LiveTvCategory.COCUK to setOf(
            "cocuk", "kids", "kid", "children", "cizgi film", "animasyon", "animation"
        ),
        LiveTvCategory.MUZIK to setOf(
            "muzik", "music", "klipler"
        )
    )

    /** Maps a raw genre (or a full channel) to one of the fixed categories, or null when unmatched. */
    fun categoryForGenre(rawGenre: String): LiveTvCategory? {
        val normalized = LiveTvText.normalize(rawGenre)
        if (normalized.isEmpty()) return null
        for (category in LiveTvCategory.ordered) {
            if (category == LiveTvCategory.ALL) continue
            val list = aliases[category] ?: continue
            if (list.any { it == normalized }) return category
        }
        return null
    }

    fun categoriesFor(channel: LiveChannel): Set<LiveTvCategory> {
        val out = linkedSetOf<LiveTvCategory>()
        for (genre in channel.genres) {
            categoryForGenre(genre)?.let { out.add(it) }
        }
        return out
    }

    /** A channel belongs to ALL always; otherwise only when its genres map to that category. */
    fun belongsTo(channel: LiveChannel, category: LiveTvCategory): Boolean {
        if (category == LiveTvCategory.ALL) return true
        return categoriesFor(channel).contains(category)
    }

    fun inCategory(channels: List<LiveChannel>, category: LiveTvCategory): List<LiveChannel> =
        channels.filter { belongsTo(it, category) }

    fun labelsFor(channel: LiveChannel): List<String> {
        val mapped = categoriesFor(channel).map { it.label }
        val unmatched = channel.genres.filter { raw ->
            categoryForGenre(raw) == null && LiveTvText.normalize(raw) !in setOf("undefined", "bilinmiyor")
        }
        return (mapped + unmatched).distinct()
    }

    fun search(channels: List<LiveChannel>, query: String): List<LiveChannel> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return channels
        return channels.filter { LiveTvText.matches(it.name, trimmed) }
    }
}

