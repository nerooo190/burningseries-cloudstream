package dev.burningseries.cloudstream

import org.jsoup.nodes.Document
import java.io.IOException
import javax.net.ssl.SSLException

internal class BurningSeriesSite(private val request: suspend (String) -> Response) {
    data class Response(val url: String, val code: Int, val document: Document?)
    data class Page(val url: String, val document: Document)

    class Unavailable(val tlsFailure: Boolean) : IOException()

    @Volatile
    var baseUrl = BurningSeriesPages.BASE_URL
        private set

    suspend fun get(path: String): Page? {
        require(path.startsWith('/') && BurningSeriesPages.sitePath(path) == path.trimEnd('/'))
        val preferred = baseUrl
        val origins = listOf(preferred) + BurningSeriesPages.origins.filterNot { it == preferred }
        var tlsFailure = false

        for (origin in origins) {
            val response = try {
                request(origin + path)
            } catch (error: IOException) {
                if (error is SSLException) tlsFailure = true
                continue
            }
            if (BurningSeriesPages.siteOrigin(response.url) != origin) continue
            if (response.code == 404 || response.code == 410) return null
            val document = response.document ?: continue
            val declaredBase = document.selectFirst("base[href]")?.attr("href") ?: continue
            if (document.selectFirst("#menu") == null || BurningSeriesPages.siteOrigin(declaredBase) == null) continue

            baseUrl = origin
            return Page(response.url, document)
        }

        throw Unavailable(tlsFailure)
    }
}
