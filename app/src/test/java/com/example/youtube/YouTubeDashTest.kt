package com.example.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class YouTubeDashTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun video(
        height: Int,
        family: YouTubeCodecFamily,
        mime: String = if (family == YouTubeCodecFamily.AVC) "video/mp4" else "video/webm",
        codecs: String = when (family) {
            YouTubeCodecFamily.AVC -> "avc1.640028"
            YouTubeCodecFamily.VP9 -> "vp09.00.40.08"
            YouTubeCodecFamily.AV1 -> "av01.0.08M.08"
            YouTubeCodecFamily.OTHER -> "other"
        },
        bitrate: Int = 2_000_000,
        url: String = "https://rr1.googlevideo.com/videoplayback?id=v&expire=1900000000",
        initStart: Int = 0,
        initEnd: Int = 0,
        indexStart: Int = 0,
        indexEnd: Int = 0
    ) = YouTubeVideoCandidate(
        url = url,
        width = Math.round(height * 16.0 / 9.0).toInt(),
        height = height,
        bitrate = bitrate,
        mimeType = mime,
        codecs = codecs,
        codecFamily = family,
        initStart = initStart,
        initEnd = initEnd,
        indexStart = indexStart,
        indexEnd = indexEnd
    )

    private fun audio(
        bitrate: Int,
        mime: String = "audio/mp4",
        codecs: String = "mp4a.40.2",
        url: String = "https://rr1.googlevideo.com/videoplayback?id=a&expire=1900000000",
        initStart: Int = 0,
        initEnd: Int = 0,
        indexStart: Int = 0,
        indexEnd: Int = 0
    ) = YouTubeAudioCandidate(
        url = url,
        bitrate = bitrate,
        mimeType = mime,
        codecs = codecs,
        initStart = initStart,
        initEnd = initEnd,
        indexStart = indexStart,
        indexEnd = indexEnd
    )

    @Test
    fun selectVideoCapsAt1080AndPrefersAvcThenHighestBitrate() {
        val picked = YouTubeDashManifest.selectVideo(
            listOf(
                video(2160, YouTubeCodecFamily.AVC),
                video(1080, YouTubeCodecFamily.VP9, bitrate = 4_000_000),
                video(1080, YouTubeCodecFamily.AVC, bitrate = 3_000_000),
                video(1080, YouTubeCodecFamily.AVC, bitrate = 3_500_000),
                video(720, YouTubeCodecFamily.AVC, bitrate = 9_000_000)
            )
        )
        assertNotNull(picked)
        assertEquals(1080, picked!!.height)
        assertEquals(YouTubeCodecFamily.AVC, picked.codecFamily)
        assertEquals(3_500_000, picked.bitrate)
    }

    @Test
    fun selectVideoPrefersAvcOverVp9AndAv1AtSameResolution() {
        val vp9First = YouTubeDashManifest.selectVideo(
            listOf(
                video(1080, YouTubeCodecFamily.AV1, bitrate = 5_000_000),
                video(1080, YouTubeCodecFamily.VP9, bitrate = 4_000_000),
                video(1080, YouTubeCodecFamily.AVC, bitrate = 2_500_000)
            )
        )
        assertEquals(YouTubeCodecFamily.AVC, vp9First!!.codecFamily)

        val vp9OverAv1 = YouTubeDashManifest.selectVideo(
            listOf(
                video(1080, YouTubeCodecFamily.AV1, bitrate = 5_000_000),
                video(1080, YouTubeCodecFamily.VP9, bitrate = 4_000_000)
            )
        )
        assertEquals(YouTubeCodecFamily.VP9, vp9OverAv1!!.codecFamily)
    }

    @Test
    fun selectVideoFallsBackToLowestAvailableAbove1080() {
        val picked = YouTubeDashManifest.selectVideo(
            listOf(
                video(2160, YouTubeCodecFamily.VP9),
                video(1440, YouTubeCodecFamily.VP9)
            )
        )
        assertEquals(1440, picked!!.height)
    }

    @Test
    fun selectVideoReturnsNullForEmptyList() {
        assertNull(YouTubeDashManifest.selectVideo(emptyList()))
    }

    @Test
    fun selectAudioUsesHighestBitrateAndMp4OnTie() {
        val highest = YouTubeDashManifest.selectAudio(
            listOf(
                audio(128_000, "audio/mp4"),
                audio(160_000, "audio/webm", "opus"),
                audio(48_000, "audio/mp4")
            )
        )
        assertEquals(160_000, highest!!.bitrate)

        val tie = YouTubeDashManifest.selectAudio(
            listOf(
                audio(128_000, "audio/webm", "opus"),
                audio(128_000, "audio/mp4")
            )
        )
        assertEquals("audio/mp4", tie!!.mimeType)
    }

    @Test
    fun selectMuxedPicksHighestUnderCapAndKeepsFallback() {
        val selection = YouTubeDashManifest.selectStreams(
            videos = emptyList(),
            audios = emptyList(),
            muxed = listOf(
                YouTubeMuxedCandidate("https://x/1", "video/mp4", 360),
                YouTubeMuxedCandidate("https://x/2", "video/mp4", 720),
                YouTubeMuxedCandidate("https://x/3", "video/mp4", 1440)
            )
        )
        assertNull(selection.video)
        assertFalse(selection.hasDashPair)
        assertEquals(720, selection.muxed!!.height)
    }

    @Test
    fun buildDashMpdProducesValidStaticManifestWithTwoAdaptationSets() {
        val selection = YouTubeStreamSelection(
            video = video(1080, YouTubeCodecFamily.AVC, url = "https://rr1.googlevideo.com/videoplayback?id=vid&expire=1900000000"),
            audio = audio(128_000, url = "https://rr1.googlevideo.com/videoplayback?id=aud&expire=1900000000"),
            muxed = null
        )
        val mpd = YouTubeDashManifest.buildDashMpd(selection, 125_500L)
        assertNotNull(mpd)
        val xml = mpd!!
        assertTrue(xml.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"))
        assertTrue(xml.contains("type=\"static\""))
        assertTrue(xml.contains("mediaPresentationDuration=\"PT2M5.500S\""))
        assertEquals(2, Regex("<AdaptationSet ").findAll(xml).count())
        assertTrue(xml.contains("contentType=\"video\""))
        assertTrue(xml.contains("contentType=\"audio\""))
        assertTrue(xml.contains("mimeType=\"video/mp4\""))
        assertTrue(xml.contains("mimeType=\"audio/mp4\""))
        assertTrue(xml.contains("codecs=\"avc1.640028\""))
        assertTrue(xml.contains("height=\"1080\""))
        assertTrue(xml.contains("<BaseURL>https://rr1.googlevideo.com/videoplayback?id=vid&amp;expire=1900000000</BaseURL>"))
        assertTrue(xml.contains("<SegmentBase timescale=\"1000\" duration=\"125500\"/>"))
    }

    @Test
    fun buildDashMpdReturnsNullWithoutVideoOrAudioPair() {
        val onlyVideo = YouTubeStreamSelection(video = video(1080, YouTubeCodecFamily.AVC), audio = null, muxed = null)
        val onlyAudio = YouTubeStreamSelection(video = null, audio = audio(128_000), muxed = null)
        assertNull(YouTubeDashManifest.buildDashMpd(onlyVideo, 10_000L))
        assertNull(YouTubeDashManifest.buildDashMpd(onlyAudio, 10_000L))
    }

    @Test
    fun buildDashMpdStripsRangeParameterFromStreamUrls() {
        val selection = YouTubeStreamSelection(
            video = video(1080, YouTubeCodecFamily.AVC, url = "https://rr1.googlevideo.com/videoplayback?id=v&range=0-999&expire=1900000000"),
            audio = audio(128_000, url = "https://rr1.googlevideo.com/videoplayback?id=a&range=0-100&expire=1900000000"),
            muxed = null
        )
        val mpd = YouTubeDashManifest.buildDashMpd(selection, 5_000L)!!
        assertFalse(mpd.contains("range="))
        assertTrue(mpd.contains("id=v&amp;expire=1900000000"))
        assertTrue(mpd.contains("id=a&amp;expire=1900000000"))
    }

    @Test
    fun buildDashMpdEmitsSeekableSegmentBaseIndexAndInitializationRanges() {
        val video = video(
            1080, YouTubeCodecFamily.AVC,
            initStart = 0, initEnd = 747, indexStart = 748, indexEnd = 1150
        )
        val audio = audio(
            128_000,
            initStart = 0, initEnd = 700, indexStart = 701, indexEnd = 900
        )
        val mpd = YouTubeDashManifest.buildDashMpd(
            YouTubeStreamSelection(video = video, audio = audio, muxed = null),
            1_800_000L
        )!!
        assertTrue(mpd.contains("<SegmentBase indexRange=\"748-1150\" timescale=\"1000\">"))
        assertTrue(mpd.contains("<Initialization range=\"0-747\"/>"))
        assertTrue(mpd.contains("<SegmentBase indexRange=\"701-900\" timescale=\"1000\">"))
        assertTrue(mpd.contains("<Initialization range=\"0-700\"/>"))
        assertFalse(mpd.contains("duration=\"1800000\""))
        assertTrue(mpd.contains("profiles=\"urn:mpeg:dash:profile:isoff-on-demand:2011\""))
    }

    @Test
    fun buildDashMpdKeepsSingleSegmentFallbackWhenRangesAreMissing() {
        val mpd = YouTubeDashManifest.buildDashMpd(
            YouTubeStreamSelection(
                video = video(720, YouTubeCodecFamily.AVC),
                audio = audio(128_000),
                muxed = null
            ),
            500_000L
        )!!
        assertTrue(mpd.contains("<SegmentBase timescale=\"1000\" duration=\"500000\"/>"))
        assertFalse(mpd.contains("indexRange"))
        assertFalse(mpd.contains("<Initialization"))
    }

    @Test
    fun selectVideoPrefersStreamWithByteIndexOverNonIndexedOne() {
        val picked = YouTubeDashManifest.selectVideo(
            listOf(
                video(1080, YouTubeCodecFamily.AVC, bitrate = 5_000_000),
                video(
                    1080, YouTubeCodecFamily.VP9, bitrate = 3_000_000,
                    initStart = 0, initEnd = 700, indexStart = 701, indexEnd = 1100
                )
            )
        )
        assertEquals(YouTubeCodecFamily.VP9, picked!!.codecFamily)
        assertTrue(picked.hasByteIndex)
    }

    @Test
    fun selectAudioPrefersStreamWithByteIndexOverNonIndexedOne() {
        val picked = YouTubeDashManifest.selectAudio(
            listOf(
                audio(192_000),
                audio(
                    128_000,
                    initStart = 0, initEnd = 600, indexStart = 601, indexEnd = 900
                )
            )
        )
        assertEquals(128_000, picked!!.bitrate)
        assertTrue(picked.hasByteIndex)
    }

    @Test
    fun byteIndexValidityRejectsMalformedRanges() {
        val noIndex = video(720, YouTubeCodecFamily.AVC)
        assertFalse(noIndex.hasByteIndex)
        val badIndex = video(
            720, YouTubeCodecFamily.AVC,
            initStart = 0, initEnd = 700, indexStart = 800, indexEnd = 800
        )
        assertFalse(badIndex.hasByteIndex)
    }

    @Test
    fun formatIsoDurationHandlesHoursMinutesSecondsAndMillis() {
        assertEquals("PT0.000S", YouTubeDashManifest.formatIsoDuration(0L))
        assertEquals("PT1.250S", YouTubeDashManifest.formatIsoDuration(1_250L))
        assertEquals("PT2M5.500S", YouTubeDashManifest.formatIsoDuration(125_500L))
        assertEquals("PT1H3.000S", YouTubeDashManifest.formatIsoDuration(3_603_000L))
    }

    @Test
    fun extractExpiresAtUsesEarliestExpireParameter() {
        val urls = listOf(
            "https://rr1.googlevideo.com/videoplayback?id=1&expire=2000000000",
            "https://rr1.googlevideo.com/videoplayback?id=2&expire=1900000000"
        )
        assertEquals(1_900_000_000_000L, YouTubeDashManifest.extractExpiresAtMs(urls, 1_000L))
    }

    @Test
    fun extractExpiresAtFallsBackToDefaultTtlWhenNoExpireParam() {
        val now = 5_000_000L
        val result = YouTubeDashManifest.extractExpiresAtMs(listOf("https://example.com/video.mp4"), now)
        assertEquals(now + YouTubeDashManifest.DEFAULT_TTL_MS, result)
    }

    @Test
    fun expiryHelpersDetectExpiredLinks() {
        assertFalse(YouTubeDashManifest.isExpired(2_000L, 1_999L))
        assertTrue(YouTubeDashManifest.isExpired(2_000L, 2_000L))
        assertTrue(YouTubeDashManifest.isExpired(2_000L, 2_001L))
        assertEquals(1900000000000L, YouTubeDashManifest.parseExpireEpochMs("https://x/y?expire=1900000000&itag=137"))
        assertNull(YouTubeDashManifest.parseExpireEpochMs("https://x/y?itag=137"))
    }

    @Test
    fun qualityLabelReturnsResolution() {
        assertEquals("1080p", YouTubeDashManifest.qualityLabel(1080))
        assertEquals("720p", YouTubeDashManifest.qualityLabel(720))
        assertNull(YouTubeDashManifest.qualityLabel(0))
    }

    @Test
    fun subtitlePickPrefersTurkishThenEnglish() {
        val candidates = listOf(
            YouTubeSubtitleCandidate("de", "Deutsch", "https://x/de"),
            YouTubeSubtitleCandidate("en", "English", "https://x/en"),
            YouTubeSubtitleCandidate("tr", "Türkçe", "https://x/tr")
        )
        assertEquals("tr", YouTubeSubtitleConverter.pickSubtitle(candidates)!!.languageCode)
        val noTr = listOf(
            YouTubeSubtitleCandidate("de", "Deutsch", "https://x/de"),
            YouTubeSubtitleCandidate("en-US", "English", "https://x/en")
        )
        assertEquals("en-US", YouTubeSubtitleConverter.pickSubtitle(noTr)!!.languageCode)
        assertNull(YouTubeSubtitleConverter.pickSubtitle(listOf(YouTubeSubtitleCandidate("de", "Deutsch", "https://x/de"))))
        assertNull(YouTubeSubtitleConverter.pickSubtitle(emptyList()))
    }

    @Test
    fun subtitleConverterKeepsWebVttAsIs() {
        val raw = "WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nMerhaba"
        val vtt = YouTubeSubtitleConverter.convertToVtt(raw)
        assertNotNull(vtt)
        assertTrue(vtt!!.startsWith("WEBVTT"))
        assertTrue(vtt.contains("Merhaba"))
    }

    @Test
    fun subtitleConverterConvertsSrtToVtt() {
        val srt = "1\n00:00:01,500 --> 00:00:03,000\nMerhaba &amp; hoş geldin\n\n2\n00:00:04,000 --> 00:00:05,250\nİkinci satır\n"
        val vtt = YouTubeSubtitleConverter.convertToVtt(srt, "SRT")
        assertNotNull(vtt)
        assertTrue(vtt!!.startsWith("WEBVTT"))
        assertTrue(vtt.contains("00:00:01.500 --> 00:00:03.000"))
        assertTrue(vtt.contains("Merhaba & hoş geldin"))
        assertTrue(vtt.contains("00:00:04.000 --> 00:00:05.250"))
        assertFalse(vtt.contains("--> 00:00:03,000"))
    }

    @Test
    fun subtitleConverterConvertsSrv3XmlToVtt() {
        val srv3 = """<?xml version="1.0" encoding="utf-8"?><timedtext format="3"><body><p t="1500" d="2500">Merhaba<br/>dünya</p><p t="5000" d="1000">İkinci</p></body></timedtext>"""
        val vtt = YouTubeSubtitleConverter.convertToVtt(srv3, "SRV3")
        assertNotNull(vtt)
        assertTrue(vtt!!.startsWith("WEBVTT"))
        assertTrue(vtt.contains("00:00:01.500 --> 00:00:04.000"))
        assertTrue(vtt.contains("Merhaba\ndünya"))
        assertTrue(vtt.contains("00:00:05.000 --> 00:00:06.000"))
    }

    @Test
    fun subtitleConverterReturnsNullForUnusableInput() {
        assertNull(YouTubeSubtitleConverter.convertToVtt(""))
        assertNull(YouTubeSubtitleConverter.convertToVtt("   "))
    }

    @Test
    fun cacheStoreHitsBeforeExpiryAndMissesAfterExpiry() {
        var now = 1_000_000L
        val dir = tempFolder.newFolder("cache")
        val mpd = File(dir, "abc12345678.mpd").apply { writeText("<MPD/>") }
        val store = YouTubeCacheStore(dir) { now }
        val playback = YouTubePlayback(
            videoId = "abc12345678",
            title = "Test",
            durationMs = 60_000L,
            expiresAtMs = 2_000_000L,
            userAgent = "ua",
            height = 1080,
            mpdPath = mpd.absolutePath,
            fallbackUrl = null,
            fallbackMime = null,
            subtitlePath = null,
            subtitleLanguage = null,
            subtitleLabel = null
        )
        store.put(playback)

        val hit = store.get("abc12345678")
        assertNotNull(hit)
        assertEquals(1080, hit!!.height)
        assertEquals("Test", hit.title)

        now = 2_000_000L
        assertNull(store.get("abc12345678"))
        assertFalse(File(dir, "abc12345678.meta").isFile)
        assertFalse(File(dir, "abc12345678.mpd").isFile)
    }

    @Test
    fun cacheStoreReadsDiskEntryAfterMemoryClearAndSupportsForceRemove() {
        var now = 1_000_000L
        val dir = tempFolder.newFolder("cache2")
        val store = YouTubeCacheStore(dir) { now }
        val playback = YouTubePlayback(
            videoId = "vid12345678",
            title = "Disk",
            durationMs = 5_000L,
            expiresAtMs = 9_000_000L,
            userAgent = "ua",
            height = 720,
            mpdPath = null,
            fallbackUrl = "https://example.com/v.mp4",
            fallbackMime = "video/mp4",
            subtitlePath = null,
            subtitleLanguage = null,
            subtitleLabel = null
        )
        store.put(playback)
        store.clearMemory()

        val fromDisk = store.get("vid12345678")
        assertNotNull(fromDisk)
        assertEquals("Disk", fromDisk!!.title)
        assertEquals("https://example.com/v.mp4", fromDisk.fallbackUrl)

        store.remove("vid12345678")
        assertNull(store.get("vid12345678"))
    }

    @Test
    fun playbackExpiryUsesExpiresAt() {
        val playback = YouTubePlayback(
            videoId = "v",
            title = "t",
            durationMs = 0L,
            expiresAtMs = 5_000L,
            userAgent = "ua",
            height = 1080,
            mpdPath = null,
            fallbackUrl = "https://x",
            fallbackMime = "video/mp4",
            subtitlePath = null,
            subtitleLanguage = null,
            subtitleLabel = null
        )
        assertFalse(playback.isExpired(4_999L))
        assertTrue(playback.isExpired(5_000L))
    }
}
