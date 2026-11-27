package dev.burningseries.cloudstream

import dev.burningseries.cloudstream.BurningSeriesPages.EpisodeData
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.jsoup.nodes.Document
import java.io.IOException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal class BurningSeriesSite(
    private val request: suspend (String, secureDns: Boolean) -> Response,
) {
    data class Response(val url: String, val code: Int, val document: Document?)
    data class Page(val url: String, val document: Document)
    private data class Route(val origin: String, val secureDns: Boolean)

    class Unavailable(val tlsFailure: Boolean) : IOException()

    @Volatile
    private var preferredRoute = Route(BurningSeriesPages.BASE_URL, false)

    suspend fun get(path: String, accept: ((Page) -> Boolean)? = null): Page? {
        require(path.startsWith('/') && BurningSeriesPages.sitePath(path) == path.trimEnd('/'))
        val preferred = preferredRoute
        val origins = listOf(preferred.origin) + BurningSeriesPages.origins.filterNot { it == preferred.origin }
        val routes = (listOf(preferred) + origins.map { Route(it, false) } + origins.map { Route(it, true) }).distinct()
        var tlsFailure = false
        var dnsFailure = false
        var reachedSite = false

        for (route in routes) {
            if (route.secureDns && route != preferred && (!dnsFailure || reachedSite)) continue
            val response = try {
                request(route.origin + path, route.secureDns)
            } catch (error: IOException) {
                if (error is SSLException) tlsFailure = true
                if (error is UnknownHostException || error is SSLException) dnsFailure = true
                continue
            }
            if (BurningSeriesPages.siteOrigin(response.url) != route.origin) continue
            if (response.code == 404 || response.code == 410) {
                if (accept == null) return null
                reachedSite = true
                continue
            }
            val document = response.document ?: continue
            val declaredBase = document.selectFirst("base[href]")?.attr("href") ?: continue
            if (document.selectFirst("#menu") == null || BurningSeriesPages.siteOrigin(declaredBase) == null) continue

            reachedSite = true
            val page = Page(response.url, document)
            if (accept != null && !accept(page)) continue
            preferredRoute = route
            return page
        }

        if (reachedSite) return null
        throw Unavailable(tlsFailure)
    }

    suspend fun playablePage(path: String): Page? = try {
        get(path) { page -> BurningSeriesPages.hasPlayer(page.document, path, page.url) }
    } catch (_: Unavailable) {
        null
    }

    suspend fun episodeBrowserUrls(episode: EpisodeData): List<Pair<String, String>> = coroutineScope {
        val paths = episode.playbackPaths()
        val verified = paths.map { (language, path) ->
            async { playablePage(path)?.let { language to it.url } }
        }.awaitAll().filterNotNull()
        verified.ifEmpty {
            val origin = preferredRoute.origin
            paths.map { (language, path) -> language to (origin + path) }
        }
    }
}
