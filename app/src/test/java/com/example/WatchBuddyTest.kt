package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.MediaUrlParser
import com.example.data.VideoSourceType
import com.example.data.WatchBuddyClient
import com.example.data.WatchBuddyPlugin
import com.example.data.WatchBuddyPrefs
import com.example.data.WatchBuddyStreamResolver
import com.example.data.WatchBuddySubtitle
import com.example.data.WatchBuddyVideoLink
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WatchBuddyTest {

    @Test
    fun deletedPluginsStayDeletedAcrossRemoteUpdatesAndAppearInSilinenler() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sharedPrefs = context.getSharedPreferences("test_wb_prefs", Context.MODE_PRIVATE)
        sharedPrefs.edit().clear().commit()

        val prefs = WatchBuddyPrefs(sharedPrefs)
        val unwanted = WatchBuddyPlugin("4KHDHub", "EN", "4K movies", null, null)
        val wanted = WatchBuddyPlugin("HDFilmCehennemi", "TR", "Türkçe filmler", null, null)

        prefs.deletePlugin(unwanted)
        assertTrue(prefs.isDeleted("4khdhub"))

        // Simulate a future remote catalog update adding a brand new plugin and updating existing ones
        val updatedRemote = listOf(
            WatchBuddyPlugin("4KHDHub", "EN", "Updated 4K movies", "https://example.com/icon.png", null),
            WatchBuddyPlugin("HDFilmCehennemi", "TR", "Güncel filmler", null, null),
            WatchBuddyPlugin("YeniEklenti", "TR", "Yeni eklendi", null, null)
        )

        val active = prefs.filterActivePlugins(updatedRemote)
        assertEquals(listOf("HDFilmCehennemi", "YeniEklenti"), active.map { it.name })

        val deletedList = prefs.buildDeletedListWithRemoteMetadata(updatedRemote)
        assertEquals(1, deletedList.size)
        assertEquals("4KHDHub", deletedList.first().name)
        assertEquals("Updated 4K movies", deletedList.first().description)

        prefs.restorePlugin("4KHDHub")
        assertFalse(prefs.isDeleted("4KHDHub"))
        assertEquals(3, prefs.filterActivePlugins(updatedRemote).size)
    }

    @Test
    fun streamResolverBuildsProxyWithHeadersAndValidRoomUrl() {
        val link = WatchBuddyVideoLink(
            name = "VidMoly 1080p",
            url = "https://cdn.example.com/stream/master.m3u8",
            referer = "https://vidmoly.to/",
            userAgent = "Mozilla/5.0",
            subtitles = listOf(
                WatchBuddySubtitle("English", "https://subs.example.com/en.srt"),
                WatchBuddySubtitle("Türkçe", "https://subs.example.com/tr.srt")
            )
        )

        val roomUrl = WatchBuddyStreamResolver.buildPlayableRoomUrl(link)
        assertTrue(roomUrl.startsWith("https://stream.watchbuddy.tv/proxy/video?"))
        assertTrue(roomUrl.contains("referer=https%3A%2F%2Fvidmoly.to%2F"))
        assertTrue(roomUrl.contains("#${WatchBuddyStreamResolver.SUBTITLE_FRAGMENT_KEY}"))
        assertTrue(roomUrl.length <= 2000)

        val parsed = MediaUrlParser.parse(roomUrl, "Örnek Film").getOrThrow()
        assertEquals(VideoSourceType.DIRECT, parsed.sourceType)
        assertEquals("Örnek Film", parsed.title)
    }

    @Test
    fun streamResolverKeepsIpPinnedUrlsDirect() {
        val link = WatchBuddyVideoLink(
            name = "Direct",
            url = "https://edge1.vmnow.online/video.m3u8?asn=12735&token=abc"
        )
        val roomUrl = WatchBuddyStreamResolver.buildPlayableRoomUrl(link)
        assertEquals("https://edge1.vmnow.online/video.m3u8?asn=12735&token=abc", roomUrl)
    }

    @Test
    fun clientParsesPluginCategoriesAndSeriesDetail() {
        val client = WatchBuddyClient()
        val pluginJson = JSONObject(
            """
            {
              "name": "DiziPal",
              "language": "tr",
              "description": "Yerli ve yabancı diziler",
              "favicon": "https://dizipal.example/favicon.ico",
              "main_page": {
                "https%3A%2F%2Fdizipal.example%2Fson-bolumler": "Son+B%C3%B6l%C3%BCmler"
              }
            }
            """.trimIndent()
        )
        val plugin = client.parsePlugin(pluginJson)
        assertNotNull(plugin)
        assertEquals("DiziPal", plugin!!.name)
        assertEquals("TR", plugin.language)
        assertEquals(1, plugin.mainPage.size)
        assertEquals("Son Bölümler", plugin.mainPage.first().displayName)

        val detailJson = JSONObject(
            """
            {
              "title": "Örnek Dizi",
              "url": "https://dizipal.example/dizi/ornek",
              "year": 2024,
              "rating": 8.6,
              "tags": ["Bilim Kurgu", "Dram"],
              "episodes": [
                {"season": 1, "episode": 2, "title": "İkinci Bölüm", "url": "https://ep2"},
                {"season": 1, "episode": 1, "title": "Başlangıç", "url": "https://ep1"}
              ]
            }
            """.trimIndent()
        )
        val detail = client.parseContentDetail(detailJson, "https://fallback")
        assertEquals("Örnek Dizi", detail.title)
        assertEquals("2024", detail.year)
        assertEquals(2, detail.episodes.size)
        assertEquals(1, detail.episodes.first().episode)
        assertEquals("Başlangıç", detail.episodes.first().title)
    }

    @Test
    fun clientDoesNotSendManualAcceptEncodingAndFallsBackToPluginNames() {
        val capturedRequests = mutableListOf<okhttp3.Request>()
        val fakeClient = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                capturedRequests.add(req)
                val bodyJson = when {
                    req.url.encodedPath.endsWith("/get_all_plugins") -> """{"result": []}"""
                    req.url.encodedPath.endsWith("/get_plugin_names") -> """{"result": ["HDFilmCehennemi", "DiziPal"]}"""
                    else -> """{"result": []}"""
                }
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(bodyJson.toResponseBody(null))
                    .build()
            }
            .build()

        val client = WatchBuddyClient(baseUrl = "https://stream.watchbuddy.tv", httpClient = fakeClient)
        val result = kotlinx.coroutines.runBlocking { client.getAllPlugins(forceRefresh = true) }
        assertTrue(result.isSuccess)
        val names = result.getOrThrow().map { it.name }
        assertEquals(listOf(com.example.data.HdFilmCehennemiDirectClient.PLUGIN_NAME, "DiziPal", "HDFilmCehennemi"), names)
        assertTrue(capturedRequests.isNotEmpty())
        capturedRequests.forEach { req ->
            assertEquals(null, req.header("Accept-Encoding"))
            assertTrue(req.header("Accept")?.contains("application/json") == true)
            assertEquals(null, req.header("Sec-Ch-Ua"))
        }
    }

    @Test
    fun clientSurfacesCloudflare403ChallengeInsteadOfEmptyList() {
        val fakeClient = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(403)
                    .header("cf-mitigated", "challenge")
                    .message("Forbidden")
                    .body("<html><title>Just a moment...</title></html>".toResponseBody(null))
                    .build()
            }
            .build()

        val client = WatchBuddyClient(baseUrl = "https://stream.watchbuddy.tv", httpClient = fakeClient)
        val result = kotlinx.coroutines.runBlocking { client.getAllPlugins(forceRefresh = true) }
        assertTrue(result.isFailure)
        val ex = result.exceptionOrNull() as? com.example.data.WatchBuddyRateLimitException
        assertNotNull(ex)
        assertEquals(403, ex!!.statusCode)
        assertTrue(ex.requiresVerification)
    }

    @Test
    fun streamResolverExtractsHeadersForExoPlayerDirectFallback() {
        val link = WatchBuddyVideoLink(
            name = "1080p",
            url = "https://cdn.example.org/hls/index.m3u8",
            referer = "https://player.example.org/embed/1",
            userAgent = "CustomUA/1.0",
            extraHeaders = mapOf("X-Custom" to "val123")
        )
        val proxied = WatchBuddyStreamResolver.buildPlayableRoomUrl(link)
        val extracted = WatchBuddyStreamResolver.extractStreamHeaders(proxied)
        assertEquals("https://cdn.example.org/hls/index.m3u8", extracted.targetUrl)
        assertEquals("https://player.example.org/embed/1", extracted.referer)
        assertEquals("https://player.example.org", extracted.origin)
        assertEquals("CustomUA/1.0", extracted.userAgent)
        assertEquals("val123", extracted.extraHeaders["X-Custom"])
    }

    @Test
    fun cloudflareChallengeDetectionAndAlternatePluginShape() {
        assertTrue(com.example.data.WatchBuddyWebBridge.isCloudflareChallengeBody("<html><head><title>Just a moment...</title></head></html>"))
        assertFalse(com.example.data.WatchBuddyWebBridge.isCloudflareChallengeBody("""{"result":[{"name":"HDFilmCehennemi"}]}"""))

        val client = WatchBuddyClient()
        val altJson = JSONObject(
            """
            {
              "name": "AltPlugin",
              "language": "tr",
              "icon": "//cdn.example.com/logo.png",
              "url": "https://alt.example.com",
              "main_page": [
                {"url": "https://alt.example.com/filmler", "name": "Son+Filmler"}
              ]
            }
            """.trimIndent()
        )
        val parsed = client.parsePlugin(altJson)
        assertNotNull(parsed)
        assertEquals("https://cdn.example.com/logo.png", parsed!!.favicon)
        assertEquals("https://alt.example.com", parsed.mainUrl)
        assertEquals("Son Filmler", parsed.mainPage.first().displayName)
    }

    @Test
    fun directFallbackParsesFilmMirasimCardsAndVideoStreams() {
        val sampleHtml = """
            <html><body>
              <div class="card">
                <a href="/tr/film/canakkale-muharebeleri">
                  <img src="/WebTV_Contents/Publish/1/640x360/thumb1.jpg" alt="Çanakkale Muharebeleri" />
                  <h5>Çanakkale Muharebeleri</h5>
                  <span>OYNAT</span>
                </a>
              </div>
              <video>
                <source src="/WebTV_Contents/Publish/1/master.m3u8" type="application/x-mpegURL" />
              </video>
            </body></html>
        """.trimIndent()

        val items = com.example.data.DirectSiteFallback.parseCatalogItems(
            html = sampleHtml,
            baseUrl = "https://filmmirasim.ktb.gov.tr/tr/donem/1895-1918",
            pluginName = "FilmMirasim"
        )
        assertEquals(1, items.size)
        assertEquals("Çanakkale Muharebeleri", items.first().title)
        assertEquals("https://filmmirasim.ktb.gov.tr/tr/film/canakkale-muharebeleri", items.first().url)
        assertEquals("https://filmmirasim.ktb.gov.tr/WebTV_Contents/Publish/1/640x360/thumb1.jpg", items.first().poster)

        val links = com.example.data.DirectSiteFallback.parseVideoLinks(
            html = sampleHtml,
            pageUrl = "https://filmmirasim.ktb.gov.tr/tr/film/canakkale-muharebeleri"
        )
        assertEquals(1, links.size)
        assertEquals("https://filmmirasim.ktb.gov.tr/WebTV_Contents/Publish/1/master.m3u8", links.first().url)
    }

    @Test
    fun clientAutomaticallyRecoversFromProviderError403ViaDirectFallback() {
        val fakeClient = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val body = when {
                    req.url.host == "stream.watchbuddy.tv" ->
                        """{"result":[],"provider_error":{"status_code":403,"detail":"Upstream blocked"}}"""
                    req.url.host == "filmmirasim.ktb.gov.tr" ->
                        """
                        <html><body>
                          <a href="/tr/film/anitkabir-yapimi">
                            <img src="/WebTV_Contents/thumb2.jpg" alt="Anıtkabir'in Yapımı" />
                            <h4>Anıtkabir'in Yapımı</h4>
                          </a>
                        </body></html>
                        """.trimIndent()
                    else -> ""
                }
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(null))
                    .build()
            }
            .build()

        val fallback = com.example.data.DirectSiteFallback(context = null, httpClient = fakeClient)
        val client = WatchBuddyClient(
            baseUrl = "https://stream.watchbuddy.tv",
            httpClient = fakeClient,
            directFallback = fallback
        )

        val res = kotlinx.coroutines.runBlocking {
            client.getMainPage(
                pluginName = "FilmMirasim",
                encodedUrl = "https%3A%2F%2Ffilmmirasim.ktb.gov.tr%2Ftr%2Fdonem%2F1950-1960",
                encodedCategory = "1950-1960",
                page = 1
            )
        }
        assertTrue(res.isSuccess)
        val items = res.getOrThrow()
        assertEquals(1, items.size)
        assertEquals("Anıtkabir'in Yapımı", items.first().title)
        assertEquals("https://filmmirasim.ktb.gov.tr/tr/film/anitkabir-yapimi", items.first().url)
    }

    @Test
    fun playbackPlanPrioritizesDirectThenProxyThenNoSubtitleThenHls() {
        val link = WatchBuddyVideoLink(
            name = "1080p",
            url = "https://cdn.example.net/stream/master.m3u8",
            referer = "https://setfilmizle.example/",
            userAgent = "CustomUA/2.0",
            extraHeaders = mapOf(
                "Host" to "bad-host.example",
                "Accept-Encoding" to "br",
                "X-Token" to "ok"
            )
        )
        val proxied = WatchBuddyStreamResolver.buildPlayableRoomUrl(link)
        val extracted = WatchBuddyStreamResolver.extractStreamHeaders(proxied)
        val reqProps = extracted.toRequestPropertyMap()
        assertFalse(reqProps.containsKey("Host"))
        assertFalse(reqProps.containsKey("Accept-Encoding"))
        assertEquals("ok", reqProps["X-Token"])

        val plan = WatchBuddyStreamResolver.buildPlaybackPlan(proxied, hasSubtitle = true)
        assertEquals(5, plan.size)
        // Step 0: Direct from user IP with full headers
        assertEquals("https://cdn.example.net/stream/master.m3u8", plan[0].url)
        assertTrue(plan[0].useDirectHeaders)
        assertTrue(plan[0].includeSubtitle)
        // Step 1: Fallback to WatchBuddy proxy
        assertTrue(plan[1].url.contains("/proxy/video"))
        assertFalse(plan[1].useDirectHeaders)
        // Step 2: Direct without subtitle (prevents /proxy/subtitle 404 killing video)
        assertTrue(plan[2].useDirectHeaders)
        assertFalse(plan[2].includeSubtitle)
        // Step 3: Proxy without subtitle
        assertTrue(plan[3].url.contains("/proxy/video"))
        assertFalse(plan[3].includeSubtitle)
        // Step 4: Forced HLS MIME
        assertTrue(plan[4].forceHlsMime)
    }

    @Test
    fun searchRetriesWithAsciiFoldedTurkishQueryWhenOriginalIsEmpty() {
        val seenQueries = mutableListOf<String?>()
        val fakeClient = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val q = req.url.queryParameter("query")
                seenQueries.add(q)
                val body = if (q == "orumcek adam") {
                    """{"result":[{"title":"Örümcek Adam: Örümcek Evreninde","url":"https://setfilmizle.example/spiderman"}]}"""
                } else {
                    """{"result":[]}"""
                }
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(null))
                    .build()
            }
            .build()

        val client = WatchBuddyClient(baseUrl = "https://stream.watchbuddy.tv", httpClient = fakeClient)
        val res = kotlinx.coroutines.runBlocking { client.searchInPlugin("SetFilmIzle", "örümcek adam") }
        assertTrue(res.isSuccess)
        assertEquals(listOf("örümcek adam", "orumcek adam"), seenQueries)
        assertEquals(1, res.getOrThrow().size)
    }

    @Test
    fun mainPageRecoversFromTransientBurst403ViaPacedRetry() {
        var calls = 0
        val fakeClient = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                calls++
                val body = if (calls == 1) {
                    """{"result":[],"provider_error":{"status_code":403,"detail":"Too fast"}}"""
                } else {
                    """{"result":[{"title":"Vahşi Gece 2","url":"https://fullhd.example/vahsi-gece-2"}]}"""
                }
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(null))
                    .build()
            }
            .build()

        val client = WatchBuddyClient(baseUrl = "https://stream.watchbuddy.tv", httpClient = fakeClient)
        val res = kotlinx.coroutines.runBlocking {
            client.getMainPage(
                pluginName = "FullHDFilmizlesene",
                encodedUrl = "https%3A%2F%2Ffullhd.example%2Fen-cok-izlenenler",
                encodedCategory = "En+%C3%87ok+%C4%B0zlenenler",
                page = 1
            )
        }
        assertTrue(res.isSuccess)
        assertEquals(2, calls)
        assertEquals("Vahşi Gece 2", res.getOrThrow().first().title)
    }

    @Test
    fun hdFilmCehennemiDirectClientBypassesWatchBuddyAndParsesIframeStream() {
        val requestedHosts = mutableListOf<String>()
        val fakeHttp = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                requestedHosts.add(req.url.host)
                val body = when {
                    req.url.encodedPath.startsWith("/search") ->
                        """{"results":[{"title":"Örümcek Adam","slug":"orumcek-adam-izle","poster":"/uploads/spider.jpg"}]}"""
                    req.url.host == "player.example.com" ->
                        """<html><script>var file = "https:\/\/cdn.example.com\/hls\/master.m3u8";</script></html>"""
                    req.url.encodedPath.contains("orumcek-adam-izle") ->
                        """
                        <html><head>
                          <meta property="og:title" content="Örümcek Adam izle | HDFilmCehennemi" />
                          <meta property="og:image" content="/uploads/spider.jpg" />
                          <meta property="og:description" content="Süper kahraman filmi." />
                        </head><body>
                          <iframe data-src="https://player.example.com/embed/99"></iframe>
                        </body></html>
                        """.trimIndent()
                    else ->
                        """
                        <html><body>
                          <a class="poster" href="/orumcek-adam-izle/">
                            <img data-src="/uploads/spider.jpg" alt="Örümcek Adam" />
                            <strong class="poster-title">Örümcek Adam</strong>
                          </a>
                        </body></html>
                        """.trimIndent()
                }
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(null))
                    .build()
            }
            .build()

        val fallback = com.example.data.DirectSiteFallback(context = null, httpClient = fakeHttp)
        val client = WatchBuddyClient(
            baseUrl = "https://stream.watchbuddy.tv",
            httpClient = fakeHttp,
            directFallback = fallback
        )

        val directName = com.example.data.HdFilmCehennemiDirectClient.PLUGIN_NAME
        val searchRes = kotlinx.coroutines.runBlocking { client.searchInPlugin(directName, "örümcek adam") }
        assertTrue(searchRes.isSuccess)
        assertEquals("Örümcek Adam", searchRes.getOrThrow().first().title)
        assertEquals("https://www.hdfilmcehennemi.nl/orumcek-adam-izle/", searchRes.getOrThrow().first().url)

        val detailRes = kotlinx.coroutines.runBlocking {
            client.loadItem(directName, "https://www.hdfilmcehennemi.nl/orumcek-adam-izle/")
        }
        assertTrue(detailRes.isSuccess)
        assertEquals("Örümcek Adam", detailRes.getOrThrow().title)

        val linksRes = kotlinx.coroutines.runBlocking {
            client.loadLinks(directName, "https://www.hdfilmcehennemi.nl/orumcek-adam-izle/")
        }
        assertTrue(linksRes.isSuccess)
        assertEquals(1, linksRes.getOrThrow().size)
        assertEquals("https://cdn.example.com/hls/master.m3u8", linksRes.getOrThrow().first().url)
        assertEquals("https://player.example.com/embed/99", linksRes.getOrThrow().first().referer)

        // Confirm WatchBuddy API was never called
        assertFalse(requestedHosts.contains("stream.watchbuddy.tv"))
    }
}


