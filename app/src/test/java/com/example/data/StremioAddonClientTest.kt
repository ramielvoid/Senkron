package com.example.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StremioAddonClientTest {

    @Test
    fun normalizeEndpointPreservesQueryParamsConfigPathAndStremioScheme() {
        val ep1 = StremioAddonClient.normalizeEndpoint("stremio://torrentio.strem.fun/sort=quality/manifest.json?token=abc")
        assertEquals("https://torrentio.strem.fun/sort=quality", ep1?.baseUrl)
        assertEquals("token=abc", ep1?.queryString)
        assertEquals("https://torrentio.strem.fun/sort=quality/stream/movie/tt0145487.json?token=abc", ep1?.buildUrl("stream/movie/tt0145487.json"))

        val ep2 = StremioAddonClient.normalizeEndpoint("192.168.1.40:7000")
        assertEquals("http://192.168.1.40:7000", ep2?.baseUrl)
        assertEquals("http://192.168.1.40:7000/manifest.json", ep2?.manifestUrl)

        assertNull(StremioAddonClient.normalizeEndpoint(""))
        assertNull(StremioAddonClient.normalizeEndpoint("not a valid host"))
    }

    @Test
    fun fetchManifestFollowsRedirectsAndPreservesFinalBaseUrl() = runBlocking {
        val client = StremioAddonClient { url ->
            assertEquals("https://short.example.com/manifest.json?key=123", url)
            StremioHttpResponse(
                finalUrl = "https://cdn-addon.example.com/tr/cfg1/manifest.json?key=123",
                statusCode = 200,
                body = """
                    {
                      "id": "org.example.tr",
                      "name": "TR Addon",
                      "version": "1.2.0",
                      "types": ["movie", "series"],
                      "resources": [
                        {"name": "stream", "types": ["movie", "series"], "idPrefixes": ["tt", "tmdb:"]}
                      ],
                      "catalogs": []
                    }
                """.trimIndent()
            )
        }

        val manifest = client.fetchManifest("https://short.example.com/manifest.json?key=123").getOrThrow()
        assertEquals("https://cdn-addon.example.com/tr/cfg1", manifest.baseUrl)
        assertEquals("key=123", manifest.queryString)
        assertTrue(manifest.supportsStreams)
        assertEquals(listOf("tt", "tmdb:"), manifest.streamIdPrefixes())
    }

    @Test
    fun loadStreamsRecoversFrom404UsingTmdbIdFallback() = runBlocking {
        val requestedUrls = mutableListOf<String>()
        val client = StremioAddonClient { url ->
            requestedUrls.add(url)
            when {
                url.contains("/stream/movie/tt0145487.json") ->
                    StremioHttpResponse(url, 404, """{"err":"not found"}""")
                url.contains("/stream/movie/tmdb:557.json") ->
                    StremioHttpResponse(
                        url,
                        200,
                        """
                        {
                          "streams": [
                            {
                              "name": "TR Dublaj",
                              "title": "1080p MP4",
                              "url": "https://cdn.example.com/spiderman.mp4",
                              "behaviorHints": {
                                "proxyHeaders": {
                                  "request": {
                                    "Referer": "https://player.example.com/"
                                  }
                                }
                              }
                            }
                          ]
                        }
                        """.trimIndent()
                    )
                else -> StremioHttpResponse(url, 404, "")
            }
        }

        val manifest = StremioManifest(
            id = "org.tmdb.addon",
            name = "TMDB Addon",
            version = "1.0.0",
            description = "",
            logo = null,
            baseUrl = "https://addon.example.com/cfg",
            manifestUrl = "https://addon.example.com/cfg/manifest.json",
            queryString = "lang=tr",
            types = listOf("movie"),
            idPrefixes = listOf("tt", "tmdb:"),
            resources = listOf(StremioResourceDef(name = "stream", types = listOf("movie"), idPrefixes = listOf("tt", "tmdb:"))),
            catalogs = emptyList()
        )
        val metaContext = StremioMetaContext(
            detail = WatchBuddyContentDetail(
                title = "Spider-Man",
                url = StremioAddonClient.buildStremioUri("movie", "tt0145487"),
                poster = null,
                cover = null,
                description = null,
                year = "2002",
                rating = "7.4",
                duration = "121 min",
                tags = emptyList(),
                actors = null,
                episodes = emptyList()
            ),
            imdbId = "tt0145487",
            tmdbId = "557",
            cleanTitle = "Spider-Man",
            year = "2002",
            mediaType = "movie"
        )

        val links = client.loadStreams(
            manifest = manifest,
            targetUri = StremioAddonClient.buildStremioUri("movie", "tt0145487"),
            metaContext = metaContext
        ).getOrThrow()

        assertEquals(1, links.size)
        assertEquals("https://cdn.example.com/spiderman.mp4", links.first().url)
        assertEquals("https://player.example.com/", links.first().referer)
        assertTrue(requestedUrls.any { it == "https://addon.example.com/cfg/stream/movie/tt0145487.json?lang=tr" })
        assertTrue(requestedUrls.any { it == "https://addon.example.com/cfg/stream/movie/tmdb:557.json?lang=tr" })
    }

    @Test
    fun loadStreamsRecoversFrom404BySearchingAddonsOwnCatalogByTitle() = runBlocking {
        val client = StremioAddonClient { url ->
            when {
                url.contains("/stream/movie/tt0145487.json") ->
                    StremioHttpResponse(url, 404, "")
                url.contains("/catalog/movie/hdf_movies/search=Spider-Man.json") ||
                    url.contains("/catalog/movie/hdf_movies/search=Spider-Man.json") ->
                    StremioHttpResponse(
                        url,
                        200,
                        """{"metas":[{"id":"hdf:spider-man-izle","type":"movie","name":"Spider-Man","releaseInfo":"2002"}]}"""
                    )
                url.contains("/stream/movie/hdf%3Aspider-man-izle.json") ||
                    url.contains("/stream/movie/hdf:spider-man-izle.json") ->
                    StremioHttpResponse(
                        url,
                        200,
                        """{"streams":[{"name":"HDFilm","url":"https://stream.example.com/hdf/master.m3u8"}]}"""
                    )
                else -> StremioHttpResponse(url, 404, "")
            }
        }

        val manifest = StremioManifest(
            id = "org.hdf.stremio",
            name = "HDF Stremio",
            version = "1.0.0",
            description = "",
            logo = null,
            baseUrl = "https://hdf.example.com",
            manifestUrl = "https://hdf.example.com/manifest.json",
            types = listOf("movie"),
            resources = listOf(
                StremioResourceDef(name = "catalog"),
                StremioResourceDef(name = "stream", types = listOf("movie"))
            ),
            catalogs = listOf(
                StremioCatalogDef(type = "movie", id = "hdf_movies", name = "Filmler", supportsSearch = true)
            )
        )
        val metaContext = StremioMetaContext(
            detail = WatchBuddyContentDetail(
                title = "Spider-Man",
                url = StremioAddonClient.buildStremioUri("movie", "tt0145487"),
                poster = null,
                cover = null,
                description = null,
                year = "2002",
                rating = null,
                duration = null,
                tags = emptyList(),
                actors = null,
                episodes = emptyList()
            ),
            imdbId = "tt0145487",
            tmdbId = null,
            cleanTitle = "Spider-Man",
            year = "2002",
            mediaType = "movie"
        )

        val links = client.loadStreams(
            manifest = manifest,
            targetUri = StremioAddonClient.buildStremioUri("movie", "tt0145487"),
            metaContext = metaContext
        ).getOrThrow()

        assertEquals(1, links.size)
        assertEquals("https://stream.example.com/hdf/master.m3u8", links.first().url)
    }

    @Test
    fun loadStreamsReportsHelpfulErrorWhenAddonHasNoStreamResource() = runBlocking {
        val client = StremioAddonClient { url -> StremioHttpResponse(url, 404, "") }
        val catalogOnlyManifest = StremioManifest(
            id = "com.linvo.cinemeta",
            name = "Cinemeta",
            version = "3.0.0",
            description = "",
            logo = null,
            baseUrl = "https://v3-cinemeta.strem.io",
            manifestUrl = "https://v3-cinemeta.strem.io/manifest.json",
            types = listOf("movie", "series"),
            resources = listOf(StremioResourceDef("catalog"), StremioResourceDef("meta")),
            catalogs = emptyList()
        )

        val result = client.loadStreams(
            manifest = catalogOnlyManifest,
            targetUri = StremioAddonClient.buildStremioUri("movie", "tt0145487"),
            metaContext = null
        )

        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(msg.contains("stream", ignoreCase = true))
        assertFalse(msg.contains("404"))
    }

    @Test
    fun stremioPrefsPersistUrlAndPrivateLanStreamBypassesRemoteProxy() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sharedPrefs = context.getSharedPreferences("test_stremio_prefs", Context.MODE_PRIVATE)
        sharedPrefs.edit().clear().commit()
        val prefs = WatchBuddyPrefs(sharedPrefs)

        prefs.setStremioAddonUrl("https://addon.example.com/manifest.json?token=1")
        val reloaded = WatchBuddyPrefs(sharedPrefs)
        assertEquals("https://addon.example.com/manifest.json?token=1", reloaded.getStremioAddonUrl())

        val lanLink = WatchBuddyVideoLink(
            name = "Local Stream",
            url = "http://192.168.1.25:11470/stream.mp4"
        )
        assertEquals(
            "http://192.168.1.25:11470/stream.mp4",
            WatchBuddyStreamResolver.buildPlayableRoomUrl(lanLink)
        )
    }

    @Test
    fun normalizeEndpointHandlesDoubleSchemeWebInstallLinksAndConfigureSuffix() {
        val epDouble = StremioAddonClient.normalizeEndpoint("stremio://https://hdf.example.com/configure")
        assertEquals("https://hdf.example.com", epDouble?.baseUrl)
        assertEquals("https://hdf.example.com/manifest.json", epDouble?.manifestUrl)

        val epWebInstall = StremioAddonClient.normalizeEndpoint(
            "https://web.stremio.com/#/addons?addon=https%3A%2F%2Fmyaddon.example.com%2Fcfg1%2Fmanifest.json%3Fkey%3D9"
        )
        assertEquals("https://myaddon.example.com/cfg1", epWebInstall?.baseUrl)
        assertEquals("key=9", epWebInstall?.queryString)
    }

    @Test
    fun loadStreamsFallsBackToInitialEndpointWhenRedirectedHostReturns404() = runBlocking {
        val client = StremioAddonClient { url ->
            when (url) {
                "https://entry.example.com/manifest.json" -> StremioHttpResponse(
                    finalUrl = "https://cdn-static.example.com/manifest.json",
                    statusCode = 200,
                    body = """
                        {
                          "id": "org.redirect.addon",
                          "name": "Redirect Addon",
                          "version": "1.0.0",
                          "types": ["movie"],
                          "resources": ["stream"]
                        }
                    """.trimIndent()
                )
                "https://cdn-static.example.com/stream/movie/tt0145487.json" ->
                    StremioHttpResponse(url, 404, "")
                "https://entry.example.com/stream/movie/tt0145487.json" ->
                    StremioHttpResponse(
                        url,
                        200,
                        """{"streams":[{"name":"Proxy","url":"/proxy/spiderman.m3u8","subtitles":[{"lang":"tr","url":"/subs/tr.vtt"}]}]}"""
                    )
                else -> StremioHttpResponse(url, 404, "")
            }
        }

        val manifest = client.fetchManifest("https://entry.example.com/configure").getOrThrow()
        assertEquals("https://entry.example.com", manifest.fallbackEndpoint?.baseUrl)

        val links = client.loadStreams(
            manifest = manifest,
            targetUri = StremioAddonClient.buildStremioUri("movie", "tt0145487")
        ).getOrThrow()

        assertEquals(1, links.size)
        assertEquals("https://entry.example.com/proxy/spiderman.m3u8", links.first().url)
        assertEquals("https://entry.example.com/subs/tr.vtt", links.first().subtitles.first().url)
    }

    @Test
    fun loadMetaSkipsAddonMeta404WhenAddonHasNoMetaResourceAndSynthesizesFallback() = runBlocking {
        val calledUrls = mutableListOf<String>()
        val client = StremioAddonClient { url ->
            calledUrls.add(url)
            StremioHttpResponse(url, 404, "")
        }
        val streamOnlyManifest = StremioManifest(
            id = "org.hdf.stremio",
            name = "HDF",
            version = "1.0.0",
            description = "",
            logo = null,
            baseUrl = "https://hdf.example.com",
            manifestUrl = "https://hdf.example.com/manifest.json",
            types = listOf("movie"),
            resources = listOf(StremioResourceDef("catalog"), StremioResourceDef("stream")),
            catalogs = emptyList()
        )

        val meta = client.loadMeta(
            itemUri = StremioAddonClient.buildStremioUri("movie", "hdf:spider-man-2", "https://hdf.example.com"),
            manifest = streamOnlyManifest,
            fallbackTitle = "Spider-Man 2 (2004)"
        ).getOrThrow()

        assertFalse(calledUrls.any { it.startsWith("https://hdf.example.com/meta/") })
        assertEquals("Spider-Man 2", meta.cleanTitle)
        assertEquals("2004", meta.year)
        assertEquals("hdf:spider-man-2", meta.addonNativeId)
    }

    @Test
    fun loadStreamsSurfacesConfigurationRequiredAndTorrentOnlyErrorsClearly() = runBlocking {
        val configClient = StremioAddonClient { url -> StremioHttpResponse(url, 404, "") }
        val configManifest = StremioAddonClient.parseManifest(
            rawJson = """
                {
                  "id": "org.cfg.addon",
                  "name": "CfgAddon",
                  "version": "1.0.0",
                  "types": ["movie"],
                  "resources": ["stream"],
                  "behaviorHints": { "configurationRequired": true }
                }
            """.trimIndent(),
            endpoint = StremioAddonEndpoint("https://cfg.example.com")
        )
        assertTrue(configManifest.configurationRequired)
        val cfgRes = configClient.loadStreams(
            manifest = configManifest,
            targetUri = StremioAddonClient.buildStremioUri("movie", "tt0145487")
        )
        assertTrue(cfgRes.isFailure)
        assertTrue(cfgRes.exceptionOrNull()?.message.orEmpty().contains("yapılandırma", ignoreCase = true))

        val torrentClient = StremioAddonClient { url ->
            StremioHttpResponse(
                url,
                200,
                """{"streams":[{"name":"Torrentio","infoHash":"0123456789abcdef0123456789abcdef01234567","fileIdx":0}]}"""
            )
        }
        val streamManifest = configManifest.copy(configurationRequired = false)
        val torrentRes = torrentClient.loadStreams(
            manifest = streamManifest,
            targetUri = StremioAddonClient.buildStremioUri("movie", "tt0145487")
        )
        assertTrue(torrentRes.isFailure)
        assertTrue(torrentRes.exceptionOrNull()?.message.orEmpty().contains("infoHash", ignoreCase = true))
    }
}
