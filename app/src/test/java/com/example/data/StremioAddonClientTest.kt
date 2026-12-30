package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StremioAddonClientTest {

    @Test
    fun normalizeAddonBaseUrl_handlesManifestStremioAndLocalHosts() {
        assertEquals(
            "https://my-addon.example.com",
            StremioAddonClient.normalizeAddonBaseUrl("stremio://my-addon.example.com/manifest.json")
        )
        assertEquals(
            "https://my-addon.example.com",
            StremioAddonClient.normalizeAddonBaseUrl("https://my-addon.example.com/manifest.json/")
        )
        assertEquals(
            "http://192.168.1.10:7000",
            StremioAddonClient.normalizeAddonBaseUrl("192.168.1.10:7000/manifest.json")
        )
        assertEquals(
            "http://localhost:7000",
            StremioAddonClient.normalizeAddonBaseUrl("localhost:7000")
        )
    }

    @Test
    fun parseManifest_readsNameVersionResourcesAndSearchableCatalogs() {
        val json = """
            {
              "id": "org.hdfilmcehennemi.stremio",
              "name": "HDFilmCehennemi",
              "version": "1.2.0",
              "description": "Türkçe film ve dizi",
              "types": ["movie", "series"],
              "resources": ["stream", {"name": "meta"}],
              "catalogs": [
                {"type": "movie", "id": "hdf_search", "name": "Arama", "extra": [{"name": "search"}]}
              ]
            }
        """.trimIndent()
        val manifest = StremioAddonClient.parseManifest(json, "http://192.168.1.10:7000")
        assertEquals("HDFilmCehennemi", manifest.name)
        assertEquals("1.2.0", manifest.version)
        assertTrue(manifest.resources.contains("stream"))
        assertTrue(manifest.resources.contains("meta"))
        assertEquals(1, manifest.catalogs.size)
        assertTrue(manifest.catalogs[0].supportsSearch)
    }

    @Test
    fun parseCatalogAndMeta_extractsImdbIdPostersAndEpisodes() {
        val catalogJson = """
            {
              "metas": [
                {"id": "tt0316654", "type": "movie", "name": "Spider-Man 2", "releaseInfo": "2004", "poster": "https://images.metahub.space/poster/medium/tt0316654/img"}
              ]
            }
        """.trimIndent()
        val items = StremioAddonClient.parseCatalog(catalogJson, "movie")
        assertEquals(1, items.size)
        assertEquals("Spider-Man 2 (2004)", items[0].title)
        assertEquals("stremio://movie/tt0316654", items[0].url)

        val metaJson = """
            {
              "meta": {
                "id": "tt0944947",
                "type": "series",
                "name": "Game of Thrones",
                "releaseInfo": "2011–2019",
                "imdbRating": "9.2",
                "genres": ["Action", "Drama"],
                "videos": [
                  {"id": "tt0944947:1:2", "season": 1, "episode": 2, "name": "The Kingsroad"},
                  {"id": "tt0944947:1:1", "season": 1, "episode": 1, "name": "Winter Is Coming"}
                ]
              }
            }
        """.trimIndent()
        val detail = StremioAddonClient.parseMeta(metaJson, "series", "tt0944947")
        assertNotNull(detail)
        assertEquals(2, detail!!.episodes.size)
        assertEquals(1, detail.episodes[0].episode)
        assertEquals("stremio://series/tt0944947:1:1", detail.episodes[0].url)
    }

    @Test
    fun parseStreams_keepsDirectHttpStreamsWithHeadersAndSkipsInfoHashOnly() {
        val streamJson = """
            {
              "streams": [
                {
                  "name": "TorrentOnly",
                  "infoHash": "0123456789abcdef0123456789abcdef01234567"
                },
                {
                  "name": "HDFilmCehennemi",
                  "title": "1080p Türkçe Dublaj\nRapidVid",
                  "url": "/proxy/m3u8?url=https%3A%2F%2Fcdn.example.com%2Fmaster.m3u8",
                  "behaviorHints": {
                    "proxyHeaders": {
                      "request": {
                        "Referer": "https://www.hdfilmcehennemi.nl/",
                        "Origin": "https://www.hdfilmcehennemi.nl",
                        "User-Agent": "SenkronTestUA"
                      }
                    }
                  },
                  "subtitles": [
                    {"lang": "tur", "url": "https://cdn.example.com/tr.vtt"}
                  ]
                }
              ]
            }
        """.trimIndent()
        val links = StremioAddonClient.parseStreams(streamJson, "http://192.168.1.10:7000")
        assertEquals(1, links.size)
        assertEquals("HDFilmCehennemi • 1080p Türkçe Dublaj", links[0].name)
        assertEquals("http://192.168.1.10:7000/proxy/m3u8?url=https%3A%2F%2Fcdn.example.com%2Fmaster.m3u8", links[0].url)
        assertEquals("https://www.hdfilmcehennemi.nl/", links[0].referer)
        assertEquals("SenkronTestUA", links[0].userAgent)
        assertEquals("https://www.hdfilmcehennemi.nl", links[0].extraHeaders["Origin"])
        assertEquals(1, links[0].subtitles.size)
    }

    @Test
    fun isLocalOrPrivateHost_detectsLanAndPublicHosts() {
        assertTrue(WatchBuddyStreamResolver.isLocalOrPrivateHost("http://localhost:7000/proxy/m3u8"))
        assertTrue(WatchBuddyStreamResolver.isLocalOrPrivateHost("http://192.168.1.44:7000/stream.m3u8"))
        assertTrue(WatchBuddyStreamResolver.isLocalOrPrivateHost("http://10.0.2.2:7000/stream.m3u8"))
        assertTrue(WatchBuddyStreamResolver.isLocalOrPrivateHost("http://172.16.0.5:7000/stream.m3u8"))
        assertFalse(WatchBuddyStreamResolver.isLocalOrPrivateHost("https://cdn.example.com/master.m3u8"))
    }
}
