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
        val site = BurningSeriesSite { url ->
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
        val site = BurningSeriesSite { url ->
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
        val site = BurningSeriesSite { url ->
            if (url.startsWith(primary)) throw SSLPeerUnverifiedException("Hostname not verified")
            throw UnknownHostException()
        }

        val failure = runCatching { site.get("/") }.exceptionOrNull()
        assertTrue(failure is BurningSeriesSite.Unavailable && failure.tlsFailure)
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

    private fun page(url: String) = BurningSeriesSite.Response(
        url,
        200,
        Jsoup.parse("""<head><base href="$url"></head><body><ul id="menu"></ul></body>"""),
    )
}
