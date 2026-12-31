package com.example.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveTvTest {

    @Test
    fun categoriesHaveExactRequiredOrder() {
        assertEquals(
            listOf("Tüm Kanallar", "Ulusal", "Yerel", "Spor", "Belgesel", "Haber", "Dini", "Çocuk", "Müzik"),
            LiveTvCategory.ordered.map { it.label }
        )
    }

    @Test
    fun genreMappingUsesMetaGenresAndLeavesUnknownOnlyInAll() {
        val ulusal = LiveChannel("1", "TRT 1", genres = listOf("Ulusal"))
        val dini = LiveChannel("2", "Diyanet TV", genres = listOf("Dini"))
        val belgesel = LiveChannel("3", "Belgesel Kanalı", genres = listOf("Belgesel & Yaşam"))
        val yerel = LiveChannel("4", "Yerel Kanal", genres = listOf("Yerel"))
        val sinema = LiveChannel("5", "Sinema Kanalı", genres = listOf("Sinema"))
        val undefined = LiveChannel("6", "Bilinmeyen", genres = listOf("Undefined"))
        val channels = listOf(ulusal, dini, belgesel, yerel, sinema, undefined)

        assertEquals(listOf("1", "2", "3", "4", "5", "6"), LiveTvCategories.inCategory(channels, LiveTvCategory.ALL).map { it.id })
        assertEquals(listOf("1"), LiveTvCategories.inCategory(channels, LiveTvCategory.ULUSAL).map { it.id })
        assertEquals(listOf("2"), LiveTvCategories.inCategory(channels, LiveTvCategory.DINI).map { it.id })
        assertEquals(listOf("3"), LiveTvCategories.inCategory(channels, LiveTvCategory.BELGESEL).map { it.id })
        assertEquals(listOf("4"), LiveTvCategories.inCategory(channels, LiveTvCategory.YEREL).map { it.id })
        assertTrue(LiveTvCategories.inCategory(channels, LiveTvCategory.SPOR).isEmpty())
        assertTrue(LiveTvCategories.inCategory(channels, LiveTvCategory.YEREL).none { it.id == "5" || it.id == "6" })
        assertEquals(listOf("Ulusal"), LiveTvCategories.labelsFor(ulusal))
        assertTrue(LiveTvCategories.labelsFor(sinema).contains("Sinema"))
    }

    @Test
    fun searchNormalizesTurkishCharactersAndCase() {
        val channels = listOf(
            LiveChannel("1", "TRT 1"),
            LiveChannel("2", "TRT Çocuk"),
            LiveChannel("3", "Şehir Kanalı"),
            LiveChannel("4", "İstanbul TV"),
            LiveChannel("5", "Diyanet TV")
        )
        assertEquals(listOf("1", "2"), LiveTvCategories.search(channels, "trt").map { it.id })
        assertEquals(listOf("2"), LiveTvCategories.search(channels, "cocuk").map { it.id })
        assertEquals(listOf("2"), LiveTvCategories.search(channels, "ÇOCUK").map { it.id })
        assertEquals(listOf("3"), LiveTvCategories.search(channels, "sehir").map { it.id })
        assertEquals(listOf("4"), LiveTvCategories.search(channels, "istanbul").map { it.id })
        assertEquals(listOf("1", "2"), LiveTvCategories.search(channels, "  TRT  ").map { it.id })
        assertTrue(LiveTvCategories.search(channels, "yok").isEmpty())
    }

    @Test
    fun parseCatalogReadsPosterAsLogoAndGenres() {
        val raw = """
            {"metas":[
              {"id":"bb-trt-1","type":"tv","name":"TRT 1","poster":"https://bigbullapp.github.io/assets/tv-logos/trt-1.png","background":"https://x/bg.png","description":"TRT 1 canlı yayın","genres":["Ulusal"]},
              {"id":"bb-no-poster","type":"tv","name":"Test TV","background":"https://x/bg2.png","genres":[]}
            ]}
        """.trimIndent()
        val channels = LiveTvClient.parseCatalog(raw)
        assertEquals(2, channels.size)
        assertEquals("bb-trt-1", channels[0].id)
        assertEquals("TRT 1", channels[0].name)
        assertEquals("https://bigbullapp.github.io/assets/tv-logos/trt-1.png", channels[0].logoUrl)
        assertEquals(listOf("Ulusal"), channels[0].genres)
        assertEquals("TRT 1 canlı yayın", channels[0].description)
        assertEquals("https://x/bg2.png", channels[1].logoUrl)
    }

    @Test
    fun parseStreamResponseKeepsHeadersAndLiveFlag() {
        val raw = """
            {"streams":[{"name":"BigBull Canlı TV • 1080p","title":"24 TV [Canlı] • 1080p • HLS","url":"https://kanal24-live.lg.mncdn.com/kanal24_turkmedya/live.m3u8","headers":{"User-Agent":"UA-Test","Referer":"https://www.tabii.com/"},"behaviorHints":{"isLive":true}}]}
        """.trimIndent()
        val stream = LiveTvClient.parseStreamResponse(raw, "bb-24-tv")
        assertTrue(stream != null)
        assertEquals("https://kanal24-live.lg.mncdn.com/kanal24_turkmedya/live.m3u8", stream!!.url)
        assertEquals("UA-Test", stream.headers["User-Agent"])
        assertEquals("https://www.tabii.com/", stream.headers["Referer"])
        assertTrue(stream.isLive)

        assertNull(LiveTvClient.parseStreamResponse("""{"streams":[]}""", "bb-empty"))
        assertNull(LiveTvClient.parseStreamResponse("""not-json""", "bb-empty"))
    }

    @Test
    fun resolverRegexExtractsAndUnescapesM3u8Url() {
        val resolverJson = org.json.JSONObject().put(
            "bb-disney-jr",
            org.json.JSONObject()
                .put("name", "Disney Jr.")
                .put(
                    "resolvers",
                    org.json.JSONArray().put(
                        org.json.JSONObject()
                            .put("type", "tekli_regex_mode")
                            .put("url", "https://kool.ws/live/resolve?x=1")
                            .put(
                                "headers",
                                org.json.JSONObject()
                                    .put("user-agent", "UA")
                                    .put("referer", "https://kool.ws/")
                            )
                            .put(
                                "params",
                                org.json.JSONObject().put("Regex1", "\"url\":\"([^\"]+)\"")
                            )
                            .put("label", "Disney Jr. | Kool")
                    )
                )
        )
        val resolvers = LiveTvClient.parseResolvers(resolverJson.toString())
        val resolver = resolvers["bb-disney-jr"]!!.single()
        assertEquals("tekli_regex_mode", resolver.type)
        assertEquals("UA", resolver.headers["user-agent"])
        assertEquals("https://kool.ws/", resolver.headers["referer"])

        val body = """{"url":"http:\/\/37.49.229.166:8008\/sunshine\/hls\/index.m3u8","live":true,"format":"hls"}"""
        val url = LiveTvClient.extractResolverUrl(resolver, body)
        assertEquals("http://37.49.229.166:8008/sunshine/hls/index.m3u8", url)
    }

    @Test
    fun regexReplaceResolverExtractsEscapedHtmlUrl() {
        val resolver = LiveTvResolver(
            type = "tekli_regex_replace_mode",
            url = "https://www.showmax.com.tr/canliyayin",
            params = mapOf("Regex1" to "\"src\":\"(https:\\\\/\\\\/[^\"]+?\\.m3u8[^\"]*)\"")
        )
        val body = """<script>"src":"https:\/\/cdn.example.com\/live\/showmax\/index.m3u8?token=abc"</script>"""
        assertEquals(
            "https://cdn.example.com/live/showmax/index.m3u8?token=abc",
            LiveTvClient.extractResolverUrl(resolver, body)
        )
        val resolverObject = LiveTvResolver(type = "web_mode", url = "https://www.youtube.com/embed/x")
        assertNull(LiveTvClient.extractResolverUrl(resolverObject, "<html>no stream</html>"))
    }
}
