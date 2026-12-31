package com.example.youtube

import java.util.Locale

object YouTubeSubtitleConverter {

    /** Picks Turkish subtitles first, then English, then nothing. */
    fun pickSubtitle(candidates: List<YouTubeSubtitleCandidate>): YouTubeSubtitleCandidate? {
        if (candidates.isEmpty()) return null
        fun langCode(c: YouTubeSubtitleCandidate): String =
            c.languageCode.trim().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
        return candidates.firstOrNull { langCode(it) == "tr" }
            ?: candidates.firstOrNull { langCode(it) == "en" }
    }

    /**
     * Converts YouTube subtitle payloads (WebVTT, SRT, timedtext XML / SRV3) to WebVTT.
     * Returns null when nothing usable can be produced.
     */
    fun convertToVtt(raw: String, formatHint: String? = null): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val hint = formatHint?.trim()?.lowercase(Locale.ROOT).orEmpty()

        if (text.startsWith("WEBVTT", ignoreCase = true)) {
            return if (text.endsWith("\n")) text else "$text\n"
        }

        if (text.contains("<transcript") || text.contains("<timedtext") ||
            text.contains("<p t=") || hint in setOf("srv3", "xml", "transcript1", "transcript2", "transcript3", "ttml")
        ) {
            parseXmlSubtitles(text)?.let { cues ->
                if (cues.isNotEmpty()) return renderVtt(cues)
            }
        }

        if (text.contains("-->")) {
            return convertSrtLike(text)
        }

        parseXmlSubtitles(text)?.let { cues ->
            if (cues.isNotEmpty()) return renderVtt(cues)
        }
        return null
    }

    private data class Cue(val startMs: Long, val endMs: Long, val text: String)

    private fun renderVtt(cues: List<Cue>): String = buildString {
        append("WEBVTT\n\n")
        cues.forEach { cue ->
            append(formatVttTime(cue.startMs))
            append(" --> ")
            append(formatVttTime(cue.endMs))
            append('\n')
            append(cue.text)
            append("\n\n")
        }
    }

    private fun convertSrtLike(text: String): String {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.split('\n')
        val out = StringBuilder("WEBVTT\n\n")
        var wroteCue = false
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            val arrowIdx = line.indexOf("-->")
            if (arrowIdx >= 0) {
                val start = normalizeTimeToken(line.substring(0, arrowIdx))
                val endRaw = line.substring(arrowIdx + 3).trim().split(Regex("\\s+")).firstOrNull().orEmpty()
                val end = normalizeTimeToken(endRaw)
                if (start != null && end != null) {
                    out.append(start).append(" --> ").append(end).append('\n')
                    var j = i + 1
                    while (j < lines.size) {
                        val body = lines[j]
                        if (body.trim().isEmpty()) {
                            j++
                            break
                        }
                        if (body.contains("-->")) break
                        out.append(stripTags(decodeEntities(body))).append('\n')
                        j++
                    }
                    out.append('\n')
                    wroteCue = true
                    i = j
                    continue
                }
            }
            i++
        }
        return if (wroteCue) out.toString() else "WEBVTT\n\n"
    }

    private fun normalizeTimeToken(token: String): String? {
        val cleaned = token.trim().replace(',', '.')
        val match = Regex("^(\\d{1,2}):(\\d{2}):(\\d{2})\\.(\\d{1,3})$").find(cleaned)
        if (match != null) {
            val h = match.groupValues[1].toInt()
            val m = match.groupValues[2].toInt()
            val s = match.groupValues[3].toInt()
            val frac = match.groupValues[4].padEnd(3, '0')
            return String.format(Locale.ROOT, "%02d:%02d:%02d.%s", h, m, s, frac)
        }
        val shortMatch = Regex("^(\\d{1,2}):(\\d{2})\\.(\\d{1,3})$").find(cleaned)
        if (shortMatch != null) {
            val h = shortMatch.groupValues[1].toInt()
            val m = shortMatch.groupValues[2].toInt()
            val frac = shortMatch.groupValues[3].padEnd(3, '0')
            return String.format(Locale.ROOT, "%02d:%02d:%02d.%s", h, m, 0, frac)
        }
        return null
    }

    private fun parseXmlSubtitles(xml: String): List<Cue>? {
        val cues = mutableListOf<Cue>()
        // SRV3: <p t="12345" d="2500">text<br/>line</p>
        val srv3Regex = Regex("<p\\s+[^>]*?t=\"(\\d+)\"[^>]*?d=\"(\\d+)\"[^>]*>(.*?)</p>", setOf(RegexOption.DOT_MATCHES_ALL))
        srv3Regex.findAll(xml).forEach { m ->
            val start = m.groupValues[1].toLongOrNull() ?: return@forEach
            val dur = m.groupValues[2].toLongOrNull() ?: 0L
            val body = cleanCueText(m.groupValues[3])
            if (body.isNotEmpty()) cues.add(Cue(start, start + dur.coerceAtLeast(1L), body))
        }
        if (cues.isNotEmpty()) return cues

        // timedtext XML: <text start="12.345" dur="2.5">text</text>
        val textRegex = Regex("<text\\s+[^>]*?start=\"([\\d.]+)\"[^>]*?(?:dur=\"([\\d.]+)\")?[^>]*>(.*?)</text>", setOf(RegexOption.DOT_MATCHES_ALL))
        textRegex.findAll(xml).forEach { m ->
            val startSec = m.groupValues[1].toDoubleOrNull() ?: return@forEach
            val durSec = m.groupValues[2].toDoubleOrNull() ?: 2.0
            val body = cleanCueText(m.groupValues[3])
            if (body.isNotEmpty()) {
                cues.add(Cue((startSec * 1000).toLong(), ((startSec + durSec) * 1000).toLong(), body))
            }
        }
        if (cues.isNotEmpty()) return cues

        // TTML: <p begin="00:00:01.000" end="00:00:03.000">text</p>
        val ttmlRegex = Regex("<p\\s+[^>]*?begin=\"([^\"]+)\"[^>]*?end=\"([^\"]+)\"[^>]*>(.*?)</p>", setOf(RegexOption.DOT_MATCHES_ALL))
        ttmlRegex.findAll(xml).forEach { m ->
            val start = parseTtmlTime(m.groupValues[1]) ?: return@forEach
            val end = parseTtmlTime(m.groupValues[2]) ?: return@forEach
            val body = cleanCueText(m.groupValues[3])
            if (body.isNotEmpty()) cues.add(Cue(start, end, body))
        }
        return cues
    }

    private fun parseTtmlTime(raw: String): Long? {
        val t = raw.trim().replace(',', '.')
        val parts = t.split(':')
        return runCatching {
            when (parts.size) {
                3 -> {
                    val h = parts[0].toLong()
                    val m = parts[1].toLong()
                    val s = parts[2].toDouble()
                    ((h * 3600 + m * 60) * 1000 + (s * 1000).toLong())
                }
                2 -> {
                    val m = parts[0].toLong()
                    val s = parts[1].toDouble()
                    (m * 60 * 1000 + (s * 1000).toLong())
                }
                else -> (parts[0].toDouble() * 1000).toLong()
            }
        }.getOrNull()
    }

    private fun cleanCueText(raw: String): String {
        val withBreaks = raw.replace(Regex("(?i)<br\\s*/?>"), "\n").replace(Regex("(?i)</p>|<p[^>]*>"), "\n")
        return decodeEntities(stripTags(withBreaks))
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun stripTags(raw: String): String = raw.replace(Regex("<[^>]+>"), "")

    private fun decodeEntities(raw: String): String = raw
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")

    fun formatVttTime(ms: Long): String {
        val total = ms.coerceAtLeast(0L)
        val hours = total / 3_600_000L
        val minutes = (total % 3_600_000L) / 60_000L
        val seconds = (total % 60_000L) / 1000L
        val millis = total % 1000L
        return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", hours, minutes, seconds, millis)
    }
}
