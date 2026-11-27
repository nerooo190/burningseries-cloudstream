package dev.burningseries.cloudstream

import org.jsoup.nodes.Document
import java.net.URI
import java.text.Normalizer
import java.util.Locale

internal object BurningSeriesPages {
    private const val HOST = "burningseries.ac"
    const val BASE_URL = "https://$HOST"
    const val NAME = "Burning Series"

    private val seriesPath = Regex("""^/serie/[^/]+""")
    private val seasonPath = Regex("""(/serie/[^/]+)/(\d+)(?:/[^/]+)?""")
    private val episodePath = Regex("""(/serie/[^/]+/(\d+)/(\d+)(?:-[^/]*)?)(?:/[^/]+)?""")
    private val languageCode = Regex("[a-z]{2,8}")
    private val combiningMarks = Regex("\\p{M}+")
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private val yearPattern = Regex("""\b(?:19|20)\d{2}\b""")

    data class Series(val title: String, val url: String) {
        val searchTitles = title.split('|').map(::normalize)
    }

    data class Season(val number: Int, val path: String)

    data class EpisodeRow(val title: String, val path: String, val season: Int, val number: Int)

    data class EpisodeData(val path: String, val languages: List<String>) {
        fun playbackUrls(): List<Pair<String, String>> {
            val episode = episodePath.matchEntire(path) ?: return emptyList()
            if (episode.groupValues[1] != path || sitePath(path) != path) return emptyList()
            return languages.distinct().mapNotNull { language ->
                language.takeIf(languageCode::matches)?.let { it to "$BASE_URL$path/$it" }
            }
        }
    }

    data class Details(
        val title: String,
        val plot: String?,
        val poster: String?,
        val genres: List<String>,
        val year: Int?,
    )

    data class PlayerSources(val media: List<URI>, val embeds: List<URI>)

    fun canonicalSeriesUrl(value: String): String? {
        val path = sitePath(value) ?: return null
        return seriesPath.find(path)?.let { BASE_URL + it.value }
    }

    fun series(document: Document, selector: String): List<Series> =
        document.select(selector).mapNotNull { anchor ->
            val url = canonicalSeriesUrl(anchor.attr("href")) ?: return@mapNotNull null
            val title = anchor.text().ifBlank { return@mapNotNull null }
            Series(title, url)
        }.distinctBy(Series::url)

    fun normalize(value: String): String = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(combiningMarks, "")
        .replace("ß", "ss")
        .replace(separators, " ")
        .trim()

    fun details(document: Document): Details? {
        val title = document.selectFirst("#sp_left > h2")?.ownText()?.ifBlank { null } ?: return null
        val info = document.select("#sp_left .infos > div").associateBy { it.selectFirst("span")?.text() }
        return Details(
            title = title,
            plot = document.selectFirst("#sp_left > p")?.text()?.ifBlank { null },
            poster = document.selectFirst("#sp_right > img[src]")
                ?.let { httpUrl(it.attr("src"), "$BASE_URL/")?.toString() },
            genres = info["Genres"]?.select("p span:not(.no-entry)")?.eachText().orEmpty(),
            year = info["Produktionsjahre"]?.text()?.let { yearPattern.find(it)?.value?.toInt() },
        )
    }

    fun languages(document: Document): List<String> =
        document.select("select.series-language option[value]")
            .map { it.attr("value").lowercase(Locale.ROOT) }
            .filter(languageCode::matches)
            .distinct()
            .sortedBy { when (it) { "de" -> 0; "des" -> 1; "en" -> 2; else -> 3 } }

    fun currentLanguage(document: Document): String? =
        document.selectFirst("select.series-language option[selected]")?.attr("value")

    fun seasons(document: Document, seriesUrl: String): List<Season> {
        val showPath = sitePath(seriesUrl) ?: return emptyList()
        return document.select("#seasons a[href]").mapNotNull { anchor ->
            val path = sitePath(anchor.attr("href")) ?: return@mapNotNull null
            val match = seasonPath.matchEntire(path) ?: return@mapNotNull null
            if (match.groupValues[1] != showPath) return@mapNotNull null
            val number = match.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            Season(number, "$showPath/$number")
        }.distinctBy(Season::number).sortedBy(Season::number)
    }

    fun episodes(document: Document, seriesUrl: String): List<EpisodeRow> {
        val showPath = sitePath(seriesUrl) ?: return emptyList()
        return document.select("table.episodes tr").mapNotNull { row ->
            val anchor = row.selectFirst("td:nth-child(2) > a[href]") ?: return@mapNotNull null
            val path = sitePath(anchor.attr("href")) ?: return@mapNotNull null
            val match = episodePath.matchEntire(path) ?: return@mapNotNull null
            val (url, season, number) = match.destructured
            if (!url.startsWith("$showPath/")) return@mapNotNull null
            EpisodeRow(
                title = anchor.text(),
                path = url,
                season = season.toIntOrNull() ?: return@mapNotNull null,
                number = number.toIntOrNull() ?: return@mapNotNull null,
            )
        }.distinctBy { it.season to it.number }
    }

    fun hosterPages(document: Document, episodeUrl: String): List<String> {
        val episode = sitePath(episodeUrl) ?: return emptyList()
        return document.select(".hoster-tabs a[href]").mapNotNull { anchor ->
            val path = sitePath(anchor.attr("href")) ?: return@mapNotNull null
            val hoster = path.removePrefix("$episode/")
            if (hoster == path || hoster.isBlank() || '/' in hoster) return@mapNotNull null
            BASE_URL + path
        }.distinct()
    }

    fun publicSources(document: Document, pageUrl: String): PlayerSources {
        val media = document.select("video[src], video source[src]")
            .mapNotNull { httpUrl(it.attr("src"), pageUrl) }
            .distinct()
        val embeds = document.select(".hoster-player iframe, .hoster-player a.external[href]")
            .mapNotNull { element ->
                val value = element.attr("src").ifBlank {
                    element.attr("data-src").ifBlank { element.attr("href") }
                }
                httpUrl(value, pageUrl)?.takeIf { !it.host.equals(HOST, ignoreCase = true) }
            }.distinct()
        return PlayerSources(media, embeds)
    }

    fun languageName(code: String): String = when (code) {
        "de" -> "Deutsch"
        "des" -> "Deutsch (Untertitel)"
        "en" -> "Englisch"
        else -> Locale(code).getDisplayLanguage(Locale.GERMAN).ifBlank { code }
    }

    private fun sitePath(value: String): String? =
        httpUrl(value, "$BASE_URL/")?.takeIf {
            it.scheme == "https" && it.host.equals(HOST, ignoreCase = true) &&
                (it.port == -1 || it.port == 443)
        }?.rawPath?.trimEnd('/')

    private fun httpUrl(value: String, baseUrl: String): URI? {
        if (value.isBlank()) return null
        val url = try {
            URI(baseUrl).resolve(value.trim()).normalize()
        } catch (_: IllegalArgumentException) {
            return null
        }
        return url.takeIf { (it.scheme == "https" || it.scheme == "http") && it.host != null && it.userInfo == null }
    }
}
