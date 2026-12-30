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
        assertEquals(
            listOf(
                com.example.data.HdFilmCehennemiDirectClient.PLUGIN_NAME,
                com.example.data.FullHdFilmizleseneDirectClient.PLUGIN_NAME,
                "DiziPal",
                "HDFilmCehennemi"
            ),
            names
        )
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
        assertEquals(7, plan.size)
        // Step 0: Direct from user IP with full headers
        assertEquals("https://cdn.example.net/stream/master.m3u8", plan[0].url)
        assertTrue(plan[0].useDirectHeaders)
        assertEquals(WatchBuddyStreamResolver.StreamHeaderMode.FULL, plan[0].headerMode)
        assertTrue(plan[0].includeSubtitle)
        // Step 1: Direct using stream's own origin as Referer
        assertEquals(WatchBuddyStreamResolver.StreamHeaderMode.STREAM_ORIGIN, plan[1].headerMode)
        // Step 2: Direct with no Referer/Origin
        assertEquals(WatchBuddyStreamResolver.StreamHeaderMode.NONE, plan[2].headerMode)
        // Step 3: Fallback to WatchBuddy proxy
        assertTrue(plan[3].url.contains("/proxy/video"))
        assertFalse(plan[3].useDirectHeaders)
        // Step 4: Direct without subtitle (prevents /proxy/subtitle 404 killing video)
        assertTrue(plan[4].useDirectHeaders)
        assertFalse(plan[4].includeSubtitle)
        // Step 5: Proxy without subtitle
        assertTrue(plan[5].url.contains("/proxy/video"))
        assertFalse(plan[5].includeSubtitle)
        // Step 6: Forced HLS MIME
        assertTrue(plan[6].forceHlsMime)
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

    @Test
    fun streamHeadersPreserveAndMergeCookiesAndRespectHeaderModes() {
        val headers = WatchBuddyStreamResolver.StreamRequestHeaders(
            targetUrl = "https://cdn-edge.example.net/hls/master.m3u8",
            userAgent = "CustomUA/1.0",
            referer = "https://player.example.org/embed/42",
            origin = "https://player.example.org",
            extraHeaders = mapOf(
                "Cookie" to "cf_clearance=abc; token=old",
                "Host" to "bad.example",
                "Accept-Encoding" to "gzip",
                "X-Custom" to "ok"
            )
        )

        val full = headers.toRequestPropertyMap(cookieHeader = null)
        assertEquals("https://player.example.org/embed/42", full["Referer"])
        assertEquals("https://player.example.org", full["Origin"])
        assertEquals("cf_clearance=abc; token=old", full["Cookie"])
        assertEquals("ok", full["X-Custom"])
        assertFalse(full.containsKey("Host"))
        assertFalse(full.containsKey("Accept-Encoding"))

        val merged = headers.toRequestPropertyMap(cookieHeader = "token=new; session=xyz")
        assertTrue(merged["Cookie"]?.contains("cf_clearance=abc") == true)
        assertTrue(merged["Cookie"]?.contains("token=new") == true)
        assertTrue(merged["Cookie"]?.contains("session=xyz") == true)

        val streamOrigin = headers.toRequestPropertyMap(
            cookieHeader = null,
            headerMode = WatchBuddyStreamResolver.StreamHeaderMode.STREAM_ORIGIN
        )
        assertEquals("https://cdn-edge.example.net/", streamOrigin["Referer"])
        assertFalse(streamOrigin.containsKey("Origin"))
        assertEquals("cf_clearance=abc; token=old", streamOrigin["Cookie"])

        val none = headers.toRequestPropertyMap(
            cookieHeader = null,
            headerMode = WatchBuddyStreamResolver.StreamHeaderMode.NONE
        )
        assertFalse(none.containsKey("Referer"))
        assertFalse(none.containsKey("Origin"))
        assertEquals("cf_clearance=abc; token=old", none["Cookie"])
    }

    @Test
    fun hdFilmCehennemiDirectSearchUsesPostAndFiltersUnrelatedHomepageCards() {
        var sawPostSearch = false
        var sawXhrHeader = false
        val fakeHttp = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.method == "POST" && req.url.encodedPath.startsWith("/search")) {
                    sawPostSearch = true
                    sawXhrHeader = req.header("X-Requested-With") == "XMLHttpRequest"
                }
                val body = when {
                    req.method == "POST" && req.url.encodedPath.startsWith("/search") ->
                        """{"results":[]}"""
                    req.url.encodedPath.startsWith("/search") && req.method == "GET" ->
                        """
                        <html><body>
                          <a class="poster" href="/alakasiz-yeni-film/">
                            <img src="/uploads/other.jpg" alt="Alakasız Yeni Film" />
                            <strong class="poster-title">Alakasız Yeni Film</strong>
                          </a>
                          <a class="poster" href="/orumcek-adam-eve-donus/">
                            <img src="/uploads/spidey.jpg" alt="Örümcek Adam: Eve Dönüş" />
                            <strong class="poster-title">Örümcek Adam: Eve Dönüş</strong>
                          </a>
                        </body></html>
                        """.trimIndent()
                    else -> "<html><body></body></html>"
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
        val res = kotlinx.coroutines.runBlocking {
            com.example.data.HdFilmCehennemiDirectClient(fallback).search("örümcek adam")
        }
        assertTrue(sawPostSearch)
        assertTrue(sawXhrHeader)
        assertTrue(res.isSuccess)
        val items = res.getOrThrow()
        assertEquals(1, items.size)
        assertEquals("Örümcek Adam: Eve Dönüş", items.first().title)
    }

    @Test
    fun youTubeQualityLabelMapsExpectedResolutions() {
        assertEquals("1080p", com.example.ui.player.formatYouTubeQualityLabel("hd1080"))
        assertEquals("720p", com.example.ui.player.formatYouTubeQualityLabel("hd720"))
        assertEquals("480p", com.example.ui.player.formatYouTubeQualityLabel("large"))
        assertEquals("360p", com.example.ui.player.formatYouTubeQualityLabel("medium"))
        assertEquals(null, com.example.ui.player.formatYouTubeQualityLabel("auto"))
    }

    @Test
    fun hdFilmCehennemiDiscoversLiveSearchFormAndParsesGetAjaxJson() {
        val samplePage = """
            <html><body>
              <form action="/ara-endpoint/" method="post">
                <input type="search" name="aranan" placeholder="Film veya dizi ara..." />
              </form>
            </body></html>
        """.trimIndent()
        val form = com.example.data.HdFilmCehennemiDirectClient.extractSearchFormInfo(
            html = samplePage,
            origin = "https://www.hdfilmcehennemi.nl"
        )
        assertNotNull(form)
        assertEquals("https://www.hdfilmcehennemi.nl/ara-endpoint/", form!!.actionUrl)
        assertEquals("POST", form.method)
        assertEquals("aranan", form.queryParam)

        val fakeHttp = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val body = when {
                    req.method == "GET" && req.url.encodedPath == "/search" && req.url.queryParameter("q") == "matrix" ->
                        """{"results":[{"title":"The Matrix","slug":"the-matrix-izle","poster":"/uploads/matrix.jpg"}]}"""
                    else -> """{"results":[]}"""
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
        val res = kotlinx.coroutines.runBlocking {
            com.example.data.HdFilmCehennemiDirectClient(fallback).search("matrix")
        }
        assertTrue(res.isSuccess)
        assertEquals(1, res.getOrThrow().size)
        assertEquals("The Matrix", res.getOrThrow().first().title)
        assertEquals("https://www.hdfilmcehennemi.nl/the-matrix-izle/", res.getOrThrow().first().url)
    }

    @Test
    fun diziFilmControllerUsesOnlyHdFilmCehennemiDirectWithoutCallingWatchBuddy() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sharedPrefs = context.getSharedPreferences("test_direct_only_prefs", Context.MODE_PRIVATE)
        sharedPrefs.edit().clear().commit()
        val prefs = WatchBuddyPrefs(sharedPrefs)
        val hitHosts = mutableListOf<String>()
        val fakeHttp = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                hitHosts.add(chain.request().url.host)
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"results":[]}""".toResponseBody(null))
                    .build()
            }
            .build()
        val client = WatchBuddyClient(
            baseUrl = "https://stream.watchbuddy.tv",
            httpClient = fakeHttp,
            directFallback = com.example.data.DirectSiteFallback(context = null, httpClient = fakeHttp)
        )
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val controller = com.example.ui.screens.DiziFilmController(client, prefs, scope)
        controller.ensureLoaded()

        assertEquals(2, controller.activePlugins.size)
        assertEquals(
            listOf(
                com.example.data.HdFilmCehennemiDirectClient.PLUGIN_NAME,
                com.example.data.FullHdFilmizleseneDirectClient.PLUGIN_NAME
            ),
            controller.activePlugins.map { it.name }
        )
        assertTrue(controller.deletedPlugins.isEmpty())
        assertEquals(com.example.data.HdFilmCehennemiDirectClient.BASE_URL, controller.verificationUrl)
        assertFalse(hitHosts.contains("stream.watchbuddy.tv"))
    }

    @Test
    fun directSiteFallbackDecodesNamedAndNumericTurkishHtmlEntities() {
        assertEquals(
            "Örümcek Adam 2",
            com.example.data.DirectSiteFallback.decodeHtmlEntities("&Ouml;r&uuml;mcek Adam 2")
        )
        assertEquals(
            "İnanılmaz Çiçek & Şölen",
            com.example.data.DirectSiteFallback.decodeHtmlEntities("&#304;nan&#x131;lmaz &Ccedil;i&ccedil;ek &amp; &Scedil;&ouml;len")
        )
    }

    @Test
    fun hdFilmCehennemiExtractsCategoriesFromNavAndSkipsPosterCards() {
        val homeHtml = """
            <html><body>
              <header>
                <nav>
                  <a href="/">Ana Sayfa</a>
                  <a href="/yabanci-diziler/">Diziler</a>
                  <a href="/kategori/aksiyon-filmleri/">Aksiyon</a>
                  <a href="/tur/komedi/">Komedi</a>
                  <a href="/animasyon/">Animasyon</a>
                </nav>
              </header>
              <main>
                <a href="/street-fighter-film-izle/">
                  <img src="/uploads/sf.jpg" alt="Street Fighter" />
                  <strong>Street Fighter</strong>
                </a>
              </main>
            </body></html>
        """.trimIndent()

        val categories = com.example.data.HdFilmCehennemiDirectClient.extractCategoriesFromHome(
            html = homeHtml,
            origin = "https://www.hdfilmcehennemi.nl"
        )
        val labels = categories.map { it.displayName }
        assertTrue(labels.contains("Yeni Eklenenler"))
        assertTrue(labels.contains("Diziler"))
        assertTrue(labels.contains("Aksiyon"))
        assertTrue(labels.contains("Komedi"))
        assertTrue(labels.contains("Animasyon"))
        assertFalse(labels.contains("Street Fighter"))
    }

    @Test
    fun hdFilmCehennemiUpgradesLowResPosterAndRenumbersHlsFirst() {
        assertEquals(
            "https://image.tmdb.org/t/p/w500/abc123.jpg",
            com.example.data.HdFilmCehennemiDirectClient.upgradePosterUrl("https://image.tmdb.org/t/p/w185/abc123.jpg")
        )
        assertEquals(
            "https://cdn.example.com/poster.jpg?w=500&q=90",
            com.example.data.HdFilmCehennemiDirectClient.upgradePosterUrl("https://cdn.example.com/poster.jpg?w=120&q=90")
        )

        val rawLinks = listOf(
            WatchBuddyVideoLink("Doğrudan Akış 1", "https://cdn.example.com/video.mp4"),
            WatchBuddyVideoLink("Doğrudan Akış 1", "https://cdn.example.com/hls/master.m3u8"),
            WatchBuddyVideoLink("Doğrudan Akış 1", "https://cdn2.example.com/stream/master.txt")
        )
        val renumbered = com.example.data.HdFilmCehennemiDirectClient.renumberVideoLinks(rawLinks)
        assertEquals(listOf("HLS Akış 1", "HLS Akış 2", "MP4 Akış 1"), renumbered.map { it.name })
    }

    @Test
    fun hdFilmCehennemiUnpacksDeanEdwardsPackedJsHlsSource() {
        val packed = """
            <script>
            eval(function(p,a,c,k,e,d){e=function(c){return c};if(!''.replace(/^/,String)){while(c--){d[c]=k[c]||c}k=[function(e){return d[e]}];e=function(){return'\\w+'};c=1};while(c--){if(k[c]){p=p.replace(new RegExp('\\b'+e(c)+'\\b','g'),k[c])}}return p}('0 1="2://3.4/5/6.7";',8,8,'var|src|https|cdn|example|hls|master|m3u8'.split('|'),0,{}))
            </script>
        """.trimIndent()
        val links = com.example.data.HdFilmCehennemiDirectClient.extractStreamLinks(
            html = packed,
            pageUrl = "https://player.example.com/embed/1"
        )
        assertEquals(1, links.size)
        assertEquals("https://cdn.example/hls/master.m3u8", links.first().url)
        assertEquals("HLS Akış 1", links.first().name)
    }

    @Test
    fun diziFilmControllerDoesNotLoadCategoriesInBackground() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sharedPrefs = context.getSharedPreferences("test_no_bg_prefs", Context.MODE_PRIVATE)
        sharedPrefs.edit().clear().commit()
        val prefs = WatchBuddyPrefs(sharedPrefs)
        var httpCalls = 0
        val fakeHttp = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                httpCalls++
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("".toResponseBody(null))
                    .build()
            }
            .build()
        val client = WatchBuddyClient(
            baseUrl = "https://stream.watchbuddy.tv",
            httpClient = fakeHttp,
            directFallback = com.example.data.DirectSiteFallback(context = null, httpClient = fakeHttp)
        )
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val controller = com.example.ui.screens.DiziFilmController(client, prefs, scope)

        controller.ensureLoaded()
        controller.ensureCategoryRowLoaded(
            controller.directPlugin.name,
            com.example.data.WatchBuddyCategory("https://www.hdfilmcehennemi.nl/", "Yeni", "Yeni")
        )
        controller.refreshDirectHome()

        assertTrue(controller.directPlugin.mainPage.isEmpty())
        assertEquals(0, httpCalls)
    }

    @Test
    fun posterCandidatesUpgradeThumbAndCloudflareUrlsWithOriginalFallback() {
        val thumbCandidates = com.example.data.HdFilmCehennemiDirectClient.buildPosterCandidates(
            "https://www.hdfilmcehennemi.nl/uploads/poster/thumb/spider-man-2.webp"
        )
        assertEquals("https://www.hdfilmcehennemi.nl/uploads/poster/cover/spider-man-2.webp", thumbCandidates.first())
        assertEquals("https://www.hdfilmcehennemi.nl/uploads/poster/thumb/spider-man-2.webp", thumbCandidates.last())

        val cfCandidates = com.example.data.HdFilmCehennemiDirectClient.buildPosterCandidates(
            "https://www.hdfilmcehennemi.nl/cdn-cgi/image/width=92,height=138,quality=50/uploads/poster/spidey.jpg"
        )
        assertEquals(
            "https://www.hdfilmcehennemi.nl/cdn-cgi/image/width=500,quality=90/uploads/poster/spidey.jpg",
            cfCandidates.first()
        )
        assertEquals(
            "https://www.hdfilmcehennemi.nl/cdn-cgi/image/width=92,height=138,quality=50/uploads/poster/spidey.jpg",
            cfCandidates.last()
        )

        val suffixCandidates = com.example.data.HdFilmCehennemiDirectClient.buildPosterCandidates(
            "https://www.hdfilmcehennemi.nl/uploads/spider-man-150x225.jpg"
        )
        assertTrue(suffixCandidates.contains("https://www.hdfilmcehennemi.nl/uploads/spider-man.jpg"))
        assertEquals("https://www.hdfilmcehennemi.nl/uploads/spider-man-150x225.jpg", suffixCandidates.last())

        val jsonHtmlPoster = com.example.data.HdFilmCehennemiDirectClient.parseSearchJson(
            """{"results":[{"title":"Örümcek Adam 2","slug":"orumcek-adam-2","poster":"<img src='/uploads/poster/thumb/spidey.jpg' srcset='/uploads/poster/cover/spidey.jpg 2x' />"}]}""",
            "https://www.hdfilmcehennemi.nl"
        )
        assertEquals(1, jsonHtmlPoster.size)
        assertEquals("https://www.hdfilmcehennemi.nl/uploads/poster/cover/spidey.jpg", jsonHtmlPoster.first().poster)
    }

    @Test
    fun playerIframeExtractorIgnoresBareNumericIdsAndSnifferMatchesMp4AndHls() {
        val html = """
            <html><body>
              <button data-video="123456">Alternatif 1</button>
              <iframe data-src="https://player.example.com/embed/99"></iframe>
              <iframe src="/embed/local-player/"></iframe>
            </body></html>
        """.trimIndent()
        val iframes = com.example.data.HdFilmCehennemiDirectClient.extractPlayerIframes(
            html = html,
            pageUrl = "https://www.hdfilmcehennemi.nl/orumcek-adam-2-izle/"
        )
        assertEquals(
            listOf(
                "https://player.example.com/embed/99",
                "https://www.hdfilmcehennemi.nl/embed/local-player/"
            ),
            iframes
        )
        assertTrue(com.example.data.DirectStreamSniffer.looksLikePlayableStream("https://cdn.example.com/movie.mp4?token=1"))
        assertTrue(com.example.data.DirectStreamSniffer.looksLikePlayableStream("https://cdn.example.com/movie.m4v"))
        assertTrue(com.example.data.DirectStreamSniffer.looksLikePlayableStream("https://cdn.example.com/hls/playlist.txt"))
        assertFalse(com.example.data.DirectStreamSniffer.looksLikePlayableStream("https://cdn.example.com/assets/bg.webm"))
    }

    @Test
    fun webEmbedHelperWrapsUnwrapsAndControllerSelectsWebPlayerImmediately() {
        val raw = "https://www.hdfilmcehennemi.nl/orumcek-adam-2-izle/"
        val wrapped = com.example.data.WebEmbedHelper.wrapWebPlayerUrl(raw)
        assertEquals("https://www.hdfilmcehennemi.nl/orumcek-adam-2-izle/#senkron_web=1", wrapped)
        assertTrue(com.example.data.WebEmbedHelper.isWebPlayerUrl(wrapped))
        assertFalse(com.example.data.WebEmbedHelper.isWebPlayerUrl(raw))
        assertEquals(raw, com.example.data.WebEmbedHelper.unwrapWebPlayerUrl(wrapped))
        assertEquals(wrapped, com.example.data.WebEmbedHelper.wrapWebPlayerUrl(wrapped))

        // Confirm MediaUrlParser keeps sourceType as DIRECT (compatible with firestore.rules)
        val parsed = MediaUrlParser.parse(wrapped, "Örümcek Adam 2").getOrThrow()
        assertEquals(VideoSourceType.DIRECT, parsed.sourceType)
        assertEquals(wrapped, parsed.canonicalUrl)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val sharedPrefs = context.getSharedPreferences("test_web_player_prefs", Context.MODE_PRIVATE)
        sharedPrefs.edit().clear().commit()
        val prefs = WatchBuddyPrefs(sharedPrefs)
        var httpCalls = 0
        val fakeHttp = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                httpCalls++
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("".toResponseBody(null))
                    .build()
            }
            .build()
        val client = WatchBuddyClient(
            baseUrl = "https://stream.watchbuddy.tv",
            httpClient = fakeHttp,
            directFallback = com.example.data.DirectSiteFallback(context = null, httpClient = fakeHttp)
        )
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val controller = com.example.ui.screens.DiziFilmController(client, prefs, scope)
        val ep = com.example.data.WatchBuddyEpisode(
            season = 1,
            episode = 1,
            title = "1. Bölüm",
            url = raw
        )
        controller.selectEpisodeAndFetchLinks(com.example.data.HdFilmCehennemiDirectClient.PLUGIN_NAME, ep)

        assertEquals(0, httpCalls)
        assertFalse(controller.isLoadingLinks)
        assertEquals(1, controller.videoLinks.size)
        assertEquals("Web Oynatıcı (Sitedeki)", controller.videoLinks.first().name)
        val payload = controller.buildSelectionPayload()
        assertNotNull(payload)
        assertEquals(wrapped, payload!!.first)
    }
}


