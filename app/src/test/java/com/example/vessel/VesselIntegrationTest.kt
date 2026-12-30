package com.example.vessel

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.DirectSiteFallback
import com.example.data.WatchBuddyClient
import com.example.data.WatchBuddyPrefs
import com.example.ui.screens.DiziFilmController
import com.example.ui.screens.DiziFilmSourceMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VesselIntegrationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
    }

    @Test
    fun parseRepoJsonCorrectlyExtractsPluginsAndFlagsDefaultInstalled() {
        val client = VesselRepositoryClient(context)
        val sampleRepoJson = """
        {
          "id": "anthology-vessel",
          "name": "Anthology (Vessel)",
          "description": "Vessel Türkçe eklenti deposu",
          "plugins": [
            {
              "id": "anthology-tv",
              "name": "Anthology TV",
              "version": "1.2.0",
              "description": "Canlı TV Kanalları",
              "capabilities": ["live-tv"],
              "contentTypes": ["tv"],
              "languages": ["tr"]
            },
            {
              "id": "hdfilmcehennemi",
              "name": "HDFilmCehennemi",
              "version": "2.0.1",
              "description": "Türkçe dublaj ve altyazılı filmler",
              "capabilities": ["movies", "series"],
              "contentTypes": ["movie", "series"],
              "languages": ["tr"]
            },
            {
              "id": "rare-anime-plugin",
              "name": "Rare Anime",
              "version": "0.9.0",
              "description": "Nadir animeler",
              "capabilities": ["anime"],
              "contentTypes": ["anime"],
              "languages": ["ja", "tr"]
            }
          ]
        }
        """.trimIndent()

        val repo = client.parseRepoJson(sampleRepoJson)
        assertEquals("anthology-vessel", repo.id)
        assertEquals("Anthology (Vessel)", repo.name)
        assertEquals(3, repo.plugins.size)

        val tvPlugin = repo.plugins.first { it.id == "anthology-tv" }
        assertEquals("Anthology TV", tvPlugin.name)
        assertTrue(tvPlugin.isInstalled)
        assertTrue(tvPlugin.isEnabled)

        val hdfPlugin = repo.plugins.first { it.id == "hdfilmcehennemi" }
        assertTrue(hdfPlugin.isInstalled)
        assertTrue(hdfPlugin.isEnabled)

        val rarePlugin = repo.plugins.first { it.id == "rare-anime-plugin" }
        assertFalse(rarePlugin.isInstalled)
    }

    @Test
    fun parseLiveChannelsFromTsExtractsChannelsAndGroups() {
        val client = VesselRepositoryClient(context)
        val sampleTs = """
        export const EMBEDDED_CHANNELS: readonly EmbeddedChannel[] = [
          {
            "id": "trt1",
            "name": "TRT 1",
            "group": "Ulusal",
            "logo": "https://cdn.example.com/trt1.png",
            "urls": [
              "https://stream.example.com/trt1/master.m3u8",
              "https://backup.example.com/trt1/master.m3u8"
            ]
          },
          {
            "id": "beinsports-haber",
            "name": "beIN SPORTS HABER",
            "group": "Spor",
            "logo": "https://cdn.example.com/bein.png",
            "urls": [
              "https://stream.example.com/bein/live.m3u8"
            ]
          }
        ];
        """.trimIndent()

        val channels = client.parseLiveChannelsFromTs(sampleTs)
        assertEquals(2, channels.size)

        val trt1 = channels.first { it.id == "trt1" }
        assertEquals("TRT 1", trt1.name)
        assertEquals("Ulusal", trt1.group)
        assertEquals("https://stream.example.com/trt1/master.m3u8", trt1.streamUrl)
        assertEquals(1, trt1.backupUrls.size)
        assertEquals("https://backup.example.com/trt1/master.m3u8", trt1.backupUrls.first())

        val bein = channels.first { it.id == "beinsports-haber" }
        assertEquals("Spor", bein.group)
        assertEquals("beIN SPORTS HABER", bein.name)
        assertEquals("https://stream.example.com/bein/live.m3u8", bein.streamUrl)
        assertTrue(bein.backupUrls.isEmpty())
    }

    @Test
    fun pluginSettingsAndTogglesPersistCorrectly() {
        val client = VesselRepositoryClient(context)
        client.setPluginSetting("hdfilmcehennemi", "mirrorUrl", "https://hdfilmcehennemi.nl")
        assertEquals(
            "https://hdfilmcehennemi.nl",
            client.getPluginSetting("hdfilmcehennemi", "mirrorUrl")
        )

        client.setPluginEnabled("hdfilmcehennemi", false)
        assertTrue(client.getDisabledPluginIds().contains("hdfilmcehennemi"))

        client.setPluginEnabled("hdfilmcehennemi", true)
        assertFalse(client.getDisabledPluginIds().contains("hdfilmcehennemi"))
    }

    @Test
    fun engineManagerInitializesGracefullyAndExposesCatalogAndSearch() = runBlocking {
        val manager = VesselEngineManager(context)
        val ready = manager.initializeEngine()
        assertNotNull(ready)

        if (manager.isNativeEngineReady) {
            val shelves = manager.fetchHomeFeed()
            assertNotNull(shelves)
            val searchResults = manager.search("Spider", "all")
            assertNotNull(searchResults)
        } else {
            // JVM/Robolectric cannot load the Android native library: no fake catalog or search results.
            val homeResult = runCatching { manager.fetchHomeFeed() }
            assertTrue(homeResult.isFailure || homeResult.getOrNull().isNullOrEmpty())
            val searchResult = runCatching { manager.search("Spider", "all") }
            assertTrue(searchResult.isFailure || searchResult.getOrNull().isNullOrEmpty())
            assertNotNull(manager.engineInitError)
        }
    }

    @Test
    fun vesselControllerSubTabsAndSelectionPayloadBuildCorrectly() {
        val manager = VesselEngineManager(context)
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val controller = VesselController(manager, scope)

        assertEquals(VesselSubTab.CATALOG, controller.subTab)
        controller.subTab = VesselSubTab.LIVE_TV
        assertEquals(VesselSubTab.LIVE_TV, controller.subTab)

        val dummyChannel = VesselLiveChannel(
            id = "test-ch",
            name = "Test Kanalı",
            group = "Ulusal",
            logo = null,
            streamUrl = "https://example.com/live.m3u8"
        )
        controller.selectLiveChannel(dummyChannel)

        val livePayload = controller.buildSelectionPayload()
        assertNotNull(livePayload)
        assertEquals("https://example.com/live.m3u8", livePayload!!.first)
        assertEquals("Test Kanalı", livePayload.second)

        // Clear channel and test VOD detail selection
        controller.selectedLiveChannel = null
        controller.selectedDetail = VesselContentDetail(
            nativeId = "vod-123",
            pluginId = "hdfilmcehennemi",
            pluginName = "HDFilmCehennemi",
            title = "Test Filmi",
            year = 2024
        )
        controller.videoStreams = listOf(
            VesselStreamLink(
                url = "https://example.com/video.m3u8",
                label = "1080p Türkçe Dublaj",
                quality = "1080p"
            )
        )

        val vodPayload = controller.buildSelectionPayload()
        assertNotNull(vodPayload)
        assertEquals("https://example.com/video.m3u8", vodPayload!!.first)
        assertEquals("Test Filmi", vodPayload.second)
    }

    @Test
    fun diziFilmControllerSwitchesBetweenFullHdAndVesselWithoutBreakingFullHd() {
        val sharedPrefs = context.getSharedPreferences("test_switch_prefs", Context.MODE_PRIVATE)
        sharedPrefs.edit().clear().commit()
        val prefs = WatchBuddyPrefs(sharedPrefs)
        val fakeHttp = okhttp3.OkHttpClient()
        val client = WatchBuddyClient(
            baseUrl = "https://stream.watchbuddy.tv",
            httpClient = fakeHttp,
            directFallback = DirectSiteFallback(context = context, httpClient = fakeHttp)
        )
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val controller = DiziFilmController(client, prefs, scope, context = context)

        // Default mode is FULLHD
        assertEquals(DiziFilmSourceMode.FULLHD, controller.sourceMode)
        assertFalse(controller.useVesselMode)

        // Switch to VESSEL
        controller.selectSourceMode(DiziFilmSourceMode.VESSEL)
        assertEquals(DiziFilmSourceMode.VESSEL, controller.sourceMode)
        assertTrue(controller.useVesselMode)
        assertNotNull(controller.vesselController)

        // Switch back to FULLHD - confirm all FullHD properties intact
        controller.selectSourceMode(DiziFilmSourceMode.FULLHD)
        assertEquals(DiziFilmSourceMode.FULLHD, controller.sourceMode)
        assertFalse(controller.useVesselMode)
        assertEquals(com.example.data.FullHdFilmizleseneDirectClient.PLUGIN_NAME, controller.fullHdPlugin.name)
        assertEquals(com.example.data.HdFilmCehennemiDirectClient.PLUGIN_NAME, controller.directPlugin.name)
    }
}
