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
                    .body(okhttp3.ResponseBody.create(null, bodyJson))
                    .build()
            }
            .build()

        val client = WatchBuddyClient(baseUrl = "https://stream.watchbuddy.tv", httpClient = fakeClient)
        val result = kotlinx.coroutines.runBlocking { client.getAllPlugins(forceRefresh = true) }
        assertTrue(result.isSuccess)
        val names = result.getOrThrow().map { it.name }
        assertEquals(listOf("DiziPal", "HDFilmCehennemi"), names)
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
                    .body(okhttp3.ResponseBody.create(null, "<html><title>Just a moment...</title></html>"))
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
}

