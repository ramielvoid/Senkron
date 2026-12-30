package com.example.data

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FullHdFilmizleseneDirectClientTest {

    @Test
    fun parseCardsPrefersFilmListItemsAndExcludesSidebar() {
        val html = """
            <html>
              <body>
                <aside class="sidebar">
                  <a href="https://www.fullhdfilmizlesene.so/film/yan-menu-reklami">
                    <img src="https://cdn.example.com/sidebar.jpg" alt="Yan Menu" />
                  </a>
                </aside>
                <ul class="list">
                  <li class="film">
                    <a class="tt" href="/film/orumcek-adam-eve-donus-yok-izle/">
                      <img data-src="https://cdn.example.com/poster1.jpg" alt="Örümcek Adam Poster" />
                      <span class="film-title">Örümcek-Adam: Eve Dönüş Yok &amp; 4K</span>
                    </a>
                  </li>
                  <li class="film">
                    <a class="tt" href="/tur/aksiyon/">
                      <img src="https://cdn.example.com/genre.jpg" alt="Aksiyon" />
                    </a>
                  </li>
                </ul>
              </body>
            </html>
        """.trimIndent()

        val items = FullHdFilmizleseneDirectClient.parseCards(html, "https://www.fullhdfilmizlesene.so")
        assertEquals(1, items.size)
        val item = items.first()
        assertEquals("Örümcek-Adam: Eve Dönüş Yok & 4K", item.title)
        assertEquals("https://www.fullhdfilmizlesene.so/film/orumcek-adam-eve-donus-yok-izle/", item.url)
        assertEquals("https://cdn.example.com/poster1.jpg", item.poster)
        assertEquals(FullHdFilmizleseneDirectClient.PLUGIN_NAME, item.pluginName)
    }

    @Test
    fun parseDetailCleansTitleExtractsRatingTagsAndSummary() {
        val html = """
            <html>
              <head>
                <title>Matrix İzle | FullHDFilmizlesene</title>
                <meta property="og:image:secure_url" content="https://cdn.example.com/matrix-hd.jpg" />
              </head>
              <body>
                <div class="imdb">IMDb Puanı: 8,7</div>
                <a href="/tur/bilim-kurgu/">Bilim Kurgu</a>
                <a href="/tur/aksiyon/">Aksiyon</a>
                <div class="ozet-ic">Thomas Anderson, simülasyon gerçekliğini keşfeden bir yazılımcıdır.</div>
              </body>
            </html>
        """.trimIndent()

        val detail = FullHdFilmizleseneDirectClient.parseDetail(
            html,
            "https://www.fullhdfilmizlesene.so/film/matrix-izle/"
        )
        assertTrue(detail.title.contains("Matrix"))
        assertEquals("8.7", detail.rating)
        assertEquals(listOf("Bilim Kurgu", "Aksiyon"), detail.tags)
        assertTrue(detail.description.orEmpty().contains("Thomas Anderson"))
        assertEquals("https://cdn.example.com/matrix-hd.jpg", detail.poster)
    }

    @Test
    fun extractScxEmbedUrlsDecodesBase64AndReversedRot13Payloads() {
        val plainIframe = """<iframe src="https://rapidvid.example.net/v/abc123"></iframe>"""
        val b64Plain = Base64.encodeToString(plainIframe.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

        val directUrl = "https://vidmoxy.example.net/embed/xyz789"
        val b64Direct = Base64.encodeToString(directUrl.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val reversedToken = b64Direct.reversed()

        val html = """
            <script>
              var scx = {
                "t": {"id": 1, "link": "$b64Plain"},
                "m": {"id": 2, "link": "$reversedToken"}
              };
            </script>
        """.trimIndent()

        val embeds = FullHdFilmizleseneDirectClient.extractScxEmbedUrls(
            html,
            "https://www.fullhdfilmizlesene.so/film/test/"
        )
        assertEquals(
            listOf(
                "https://rapidvid.example.net/v/abc123",
                "https://vidmoxy.example.net/embed/xyz789"
            ),
            embeds
        )
    }

    @Test
    fun watchBuddyPrefsPersistsCustomDomainsAndClientReflectsUpdates() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sharedPrefs = context.getSharedPreferences("test_direct_domains_prefs", Context.MODE_PRIVATE)
        sharedPrefs.edit().clear().commit()

        val prefs = WatchBuddyPrefs(sharedPrefs)
        assertEquals(HdFilmCehennemiDirectClient.BASE_URL, prefs.getHdFilmBaseUrl())
        assertEquals(FullHdFilmizleseneDirectClient.BASE_URL, prefs.getFullHdBaseUrl())

        prefs.setHdFilmBaseUrl("hdfilmcehennemi.cx/")
        prefs.setFullHdBaseUrl("https://www.fullhdfilmizlesene.tv/anasayfa")

        assertEquals("https://hdfilmcehennemi.cx", prefs.getHdFilmBaseUrl())
        assertEquals("https://www.fullhdfilmizlesene.tv", prefs.getFullHdBaseUrl())
        assertEquals("", WatchBuddyPrefs.normalizeSiteOrigin("gecersiz adres"))

        val fullHdClient = FullHdFilmizleseneDirectClient()
        fullHdClient.setConfiguredBaseUrl(prefs.getFullHdBaseUrl())
        assertEquals("https://www.fullhdfilmizlesene.tv", fullHdClient.activeBaseUrl())
    }
}
