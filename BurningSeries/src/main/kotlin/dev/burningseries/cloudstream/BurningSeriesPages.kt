package dev.burningseries.cloudstream

import org.jsoup.nodes.Document
import java.net.URI
import java.text.Normalizer
import java.util.Locale

internal object BurningSeriesPages {
    const val BASE_URL = "https://burningseries.ac"
    const val NAME = "Burning Series"
    val origins = listOf(BASE_URL, "https://burningseries.cx", "https://bs.cine.to")
    private val hosts = origins.map { URI(it).host }.toSet()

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
        fun playbackPaths(): List<Pair<String, String>> {
            val episode = episodePath.matchEntire(path) ?: return emptyList()
            if (episode.groupValues[1] != path || sitePath(path) != path) return emptyList()
            return languages.distinct().mapNotNull { language ->
                language.takeIf(languageCode::matches)?.let { it to "$path/$it" }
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

    enum class VideoFormat { FILE, HLS, DASH }

    data class VideoSource(val uri: URI, val format: VideoFormat)

    data class PlayerSources(val media: List<VideoSource>, val embeds: List<URI>)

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

    fun details(document: Document, pageUrl: String): Details? {
        val title = document.selectFirst("#sp_left > h2")?.ownText()?.ifBlank { null } ?: return null
        val info = document.select("#sp_left .infos > div").associateBy { it.selectFirst("span")?.text() }
        val origin = siteOrigin(pageUrl) ?: return null
        val cover = document.selectFirst("#sp_right > img[src]")
            ?.let { httpUrl(it.attr("src"), "$origin/") }
        return Details(
            title = title,
            plot = document.selectFirst("#sp_left > p")?.text()?.ifBlank { null },
            poster = cover?.let {
                if (isSite(it)) {
                    val query = it.rawQuery?.let { value -> "?$value" }.orEmpty()
                    "$origin${it.rawPath}$query"
                } else {
                    it.toString()
                }
            },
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

    fun hosterPaths(document: Document, episodePath: String): List<String> {
        return document.select(".hoster-tabs a[href]").mapNotNull { anchor ->
            val path = sitePath(anchor.attr("href")) ?: return@mapNotNull null
            val hoster = path.removePrefix("$episodePath/")
            if (hoster == path || hoster.isBlank() || '/' in hoster) return@mapNotNull null
            path
        }.distinct()
    }

    fun publicSources(document: Document, pageUrl: String): PlayerSources {
        val media = document.select("video, video source").mapNotNull { element ->
            val uri = sequenceOf(element.attr("src"), element.attr("data-src"), element.attr("data-url"))
                .firstNotNullOfOrNull { httpUrl(it, pageUrl) } ?: return@mapNotNull null
            VideoSource(uri, videoFormat(uri, element.attr("type")) ?: VideoFormat.FILE)
        }
        val playerLinks = document.select(".hoster-player a[href]").mapNotNull { element ->
            httpUrl(element.attr("href"), pageUrl)?.let { element to it }
        }
        val linkedMedia = playerLinks.mapNotNull { (element, uri) ->
            videoFormat(uri, element.attr("type"))?.let { VideoSource(uri, it) }
        }
        val frames = document.select(".hoster-player iframe").mapNotNull { element ->
            sequenceOf(element.attr("src"), element.attr("data-src"))
                .firstNotNullOfOrNull { httpUrl(it, pageUrl) }
        }
        val linkedEmbeds = playerLinks.filter { (element, _) ->
            element.hasClass("external") || element.attr("target") == "_blank" || element.hasAttr("data-hoster")
        }.map { it.second }
        val direct = (media + linkedMedia).distinctBy(VideoSource::uri)
        val directUrls = direct.map(VideoSource::uri).toSet()
        val embeds = (frames + linkedEmbeds).distinct().filter {
            it.host.lowercase(Locale.ROOT) !in hosts && it !in directUrls
        }
        return PlayerSources(direct, embeds)
    }

    fun hasPlayer(document: Document, episodePath: String, pageUrl: String): Boolean {
        if (document.selectFirst(".hoster-player[data-lid]") != null || hosterPaths(document, episodePath).isNotEmpty()) {
            return true
        }
        val sources = publicSources(document, pageUrl)
        return sources.media.isNotEmpty() || sources.embeds.isNotEmpty()
    }

    private fun videoFormat(uri: URI, contentType: String): VideoFormat? {
        val mime = contentType.substringBefore(';').trim().lowercase(Locale.ROOT)
        val extension = uri.path.substringAfterLast('.').lowercase(Locale.ROOT)
        return when {
            extension == "m3u8" || mime in setOf("application/vnd.apple.mpegurl", "application/x-mpegurl") -> VideoFormat.HLS
            extension == "mpd" || mime == "application/dash+xml" -> VideoFormat.DASH
            mime.startsWith("video/") || extension in setOf("mp4", "webm", "m4v", "mkv", "mov") -> VideoFormat.FILE
            else -> null
        }
    }

    fun languageName(code: String): String = when (code) {
        "de" -> "Deutsch"
        "des" -> "Deutsch (Untertitel)"
        "en" -> "Englisch"
        else -> Locale(code).getDisplayLanguage(Locale.GERMAN).ifBlank { code }
    }

    fun siteOrigin(value: String): String? =
        httpUrl(value, "$BASE_URL/")?.takeIf(::isSite)?.let { "https://${it.host.lowercase(Locale.ROOT)}" }

    fun sitePath(value: String): String? =
        httpUrl(value, "$BASE_URL/")?.takeIf(::isSite)?.rawPath?.trimEnd('/')

    private fun isSite(url: URI): Boolean =
        url.scheme == "https" && url.host.lowercase(Locale.ROOT) in hosts &&
            (url.port == -1 || url.port == 443)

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
