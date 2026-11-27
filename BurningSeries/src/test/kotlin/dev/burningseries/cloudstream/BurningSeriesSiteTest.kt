package dev.burningseries.cloudstream

import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException
import javax.net.ssl.SSLPeerUnverifiedException

class BurningSeriesSiteTest {
    private val primary = BurningSeriesPages.BASE_URL
    private val alternate = "https://burningseries.cx"
    private val lastAlternate = "https://bs.cine.to"

    @Test
    fun wrongHostnameUsesAlternateForFollowingRequests() = runBlocking {
        val requests = mutableListOf<String>()
        val site = BurningSeriesSite { url, _ ->
            requests += url
            if (url.startsWith(primary)) throw SSLPeerUnverifiedException("Hostname not verified")
            page(url)
        }

        assertEquals("$alternate/", site.get("/")?.url)
        assertEquals("$alternate/andere-serien", site.get("/andere-serien")?.url)
        assertEquals(listOf("$primary/", "$alternate/", "$alternate/andere-serien"), requests)
    }

    @Test
    fun unrecognizedPageIsSkippedAndMissingEpisodeDoesNotChangeDomain() = runBlocking {
        val requests = mutableListOf<String>()
        val site = BurningSeriesSite { url, _ ->
            requests += url
            when (url) {
                "$primary/" -> BurningSeriesSite.Response(url, 200, Jsoup.parse("<h1>Netzwerkhinweis</h1>"))
                "$alternate/" -> throw UnknownHostException()
                "$lastAlternate/serie/Missing" -> BurningSeriesSite.Response(url, 404, null)
                else -> page(url)
            }
        }

        assertEquals("$lastAlternate/", site.get("/")?.url)
        assertNull(site.get("/serie/Missing"))
        assertEquals(listOf("$primary/", "$alternate/", "$lastAlternate/", "$lastAlternate/serie/Missing"), requests)
    }

    @Test
    fun reportsTlsErrorWhenNoDomainIsReachable() = runBlocking {
        val site = BurningSeriesSite { url, _ ->
            if (url.startsWith(primary)) throw SSLPeerUnverifiedException("Hostname not verified")
            throw UnknownHostException()
        }

        val failure = runCatching { site.get("/") }.exceptionOrNull()
        assertTrue(failure is BurningSeriesSite.Unavailable && failure.tlsFailure)
    }

    @Test
    fun retriesWithSecureDnsAfterNormalResolutionFails() = runBlocking {
        val attempts = mutableListOf<Pair<String, Boolean>>()
        val site = BurningSeriesSite { url, secureDns ->
            attempts += url to secureDns
            if (!secureDns) throw SSLPeerUnverifiedException("Hostname not verified")
            page(url)
        }

        assertEquals("$primary/", site.get("/")?.url)
        assertEquals("$primary/andere-serien", site.get("/andere-serien")?.url)
        assertEquals(
            listOf(
                "$primary/" to false, "$alternate/" to false, "$lastAlternate/" to false,
                "$primary/" to true, "$primary/andere-serien" to true,
            ),
            attempts,
        )
    }

    @Test
    fun episodeLookupUsesAnotherDomainWhenFirstPageHasNoPlayer() = runBlocking {
        val path = "/serie/Test/1/2/de"
        val site = BurningSeriesSite { url, _ ->
            when (url) {
                "$primary$path" -> page(url)
                "$alternate$path" -> BurningSeriesSite.Response(url, 404, null)
                else -> page(url, """<div class="hoster-player" data-lid="123"></div>""")
            }
        }
        val result = site.get(path) { BurningSeriesPages.hasPlayer(it.document, path, it.url) }
        assertEquals("$lastAlternate$path", result?.url)
    }

    @Test
    fun detectsPublicLazyVideoSourcesAndExternalPlayerLinks() {
        val document = Jsoup.parse(
            """<div class="hoster-player">
                 <video><source src="about:blank" data-src="https://cdn.example.org/manifest"
                        type="application/vnd.apple.mpegurl"></video>
                 <a href="https://cdn.example.org/sample.mp4">Video</a>
                 <iframe src="about:blank" data-src="https://host.example.org/embed"></iframe>
                 <a target="_blank" href="https://other.example.org/embed">Hoster</a>
               </div>""",
        )
        val sources = BurningSeriesPages.publicSources(document, "$primary/serie/Test/1/2/de")

        assertEquals(
            listOf(BurningSeriesPages.VideoFormat.HLS, BurningSeriesPages.VideoFormat.FILE),
            sources.media.map { it.format },
        )
        assertEquals(
            listOf("https://host.example.org/embed", "https://other.example.org/embed"),
            sources.embeds.map { it.toString() },
        )
    }

    @Test
    fun browserCanOpenSavedEpisodeWhenAppCannotVerifyHosters() = runBlocking {
        val site = BurningSeriesSite { url, _ ->
            when (url) {
                "$primary/" -> throw SSLPeerUnverifiedException("Hostname not verified")
                "$alternate/" -> page(url)
                else -> throw UnknownHostException()
            }
        }
        val path = "/serie/Test/1/2-Example"
        val episode = BurningSeriesPages.EpisodeData(path, listOf("de", "en"))

        assertEquals("$alternate/", site.get("/")?.url)
        assertEquals(
            listOf("de" to "$alternate$path/de", "en" to "$alternate$path/en"),
            site.episodeBrowserUrls(episode),
        )
    }

    @Test
    fun savedEpisodePathsAndSeriesIdsWorkOnAlternateDomain() {
        val series = "/serie/Test"
        val episode = BurningSeriesPages.EpisodeData("$series/1/2-Example", listOf("de"))
        val document = Jsoup.parse(
            """<div id="sp_left"><h2>Example</h2></div>
               <div id="sp_right"><img src="$primary/public/images/example.jpg"></div>""",
        )

        assertEquals("$primary$series", BurningSeriesPages.canonicalSeriesUrl("$alternate$series/1/de"))
        assertEquals(listOf("de" to "$series/1/2-Example/de"), episode.playbackPaths())
        assertEquals(
            "$alternate/public/images/example.jpg",
            BurningSeriesPages.details(document, "$alternate$series")?.poster,
        )
    }

    private fun page(url: String, body: String = "") = BurningSeriesSite.Response(
        url,
        200,
        Jsoup.parse("""<head><base href="$url"></head><body><ul id="menu"></ul>$body</body>"""),
    )
}
