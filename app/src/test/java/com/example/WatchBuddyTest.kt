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
}
