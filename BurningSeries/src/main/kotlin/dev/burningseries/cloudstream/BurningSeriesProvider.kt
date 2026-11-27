package dev.burningseries.cloudstream

import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.network.addGoogleDns
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.nicehttp.Requests
import dev.burningseries.cloudstream.BurningSeriesPages.EpisodeData
import dev.burningseries.cloudstream.BurningSeriesPages.EpisodeRow
import dev.burningseries.cloudstream.BurningSeriesPages.Series
import dev.burningseries.cloudstream.BurningSeriesPages.VideoFormat
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class BurningSeriesProvider : MainAPI() {
    override var name = BurningSeriesPages.NAME
    override var mainUrl = BurningSeriesPages.BASE_URL
    override var lang = "de"
    override val supportedTypes = setOf(TvType.TvSeries)
    override val hasMainPage = true
    override val mainPage = mainPageOf("/" to "Aktuell")

    private val secureDnsRequests by lazy {
        Requests(
            baseClient = OkHttpClient.Builder().addGoogleDns().build(),
            defaultHeaders = app.defaultHeaders,
        )
    }

    private val site = BurningSeriesSite { url, secureDns ->
        val client = if (secureDns) secureDnsRequests else app
        val response = client.get(url, timeout = 8, allowRedirects = false)
        BurningSeriesSite.Response(
            response.url,
            response.code,
            if (response.isSuccessful) response.document else null,
        )
    }

    private val catalogLock = Mutex()
    private var catalog = emptyList<Series>()
    private var catalogFetchedAt = 0L

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (page != 1) return newHomePageResponse(emptyList<HomePageList>(), hasNext = false)
        val document = requirePage(request.data, "Die Startseite konnte nicht geladen werden.").document
        val sections = listOf(
            "Neueste Serien" to "#newest_series li > a[href]",
            "Serien mit neuen Episoden" to "#newest_episodes li > a[href]",
        ).mapNotNull { (title, selector) ->
            val entries = BurningSeriesPages.series(document, selector).map(::searchResult)
            entries.takeIf { it.isNotEmpty() }?.let { HomePageList(title, it) }
        }
        if (sections.isEmpty()) throw ErrorLoadingException("Die Startseite konnte nicht gelesen werden.")
        return newHomePageResponse(sections, hasNext = false)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val normalized = BurningSeriesPages.normalize(query)
        if (normalized.isBlank()) return emptyList()
        val words = normalized.split(' ')

        return getCatalog().mapNotNull { series ->
            val score = when {
                series.searchTitles.any { it == normalized } -> 0
                series.searchTitles.any { it.startsWith(normalized) } -> 1
                series.searchTitles.any { title -> words.all { it in title } } -> 2
                else -> return@mapNotNull null
            }
            score to series
        }.sortedWith(compareBy({ it.first }, { it.second.searchTitles.first() }))
            .take(60)
            .map { searchResult(it.second) }
    }

    private fun searchResult(series: Series) = newTvSeriesSearchResponse(series.title, series.url, fix = false)

    private suspend fun getCatalog(): List<Series> = catalogLock.withLock {
        val now = System.nanoTime()
        if (catalog.isEmpty() || now - catalogFetchedAt >= TimeUnit.MINUTES.toNanos(20)) {
            val document = requirePage("/andere-serien", "Der Serienkatalog konnte nicht geladen werden.").document
            val entries = BurningSeriesPages.series(document, "#seriesContainer li > a[href]")
            if (entries.isEmpty()) throw ErrorLoadingException("Der Serienkatalog konnte nicht gelesen werden.")
            catalog = entries
            catalogFetchedAt = System.nanoTime()
        }
        catalog
    }

    override suspend fun load(url: String): LoadResponse = coroutineScope {
        val seriesUrl = BurningSeriesPages.canonicalSeriesUrl(url)
            ?: throw ErrorLoadingException("Ungültige Serienadresse.")
        val seriesPage = requirePage(seriesUrl.removePrefix(BurningSeriesPages.BASE_URL), "Die Serie wurde nicht gefunden.")
        val document = seriesPage.document
        val details = BurningSeriesPages.details(document, seriesPage.url)
            ?: throw ErrorLoadingException("Die Serie konnte nicht gelesen werden.")
        val currentLanguage = BurningSeriesPages.currentLanguage(document)
        val languages = BurningSeriesPages.languages(document).ifEmpty { listOf("de") }
        val initialRows = BurningSeriesPages.episodes(document, seriesUrl)
        val initialSeason = initialRows.firstOrNull()?.season
        val seasons = BurningSeriesPages.seasons(document, seriesUrl)

        val rows = seasons.chunked(5).flatMap { batch ->
            batch.map { season ->
                async {
                    val candidates = if (season.number == initialSeason && currentLanguage == languages.first()) {
                        initialRows
                    } else {
                        seasonEpisodes(seriesUrl, season, languages)
                    }
                    candidates.ifEmpty { initialRows.filter { it.season == season.number } }
                }
            }.awaitAll().flatten()
        }.ifEmpty { initialRows }

        val episodes = rows.sortedWith(compareBy(EpisodeRow::season, EpisodeRow::number)).map { row ->
            newEpisode(EpisodeData(row.path, languages)) {
                name = row.title.ifBlank { "Folge ${row.number}" }
                season = row.season
                episode = row.number
            }
        }
        if (episodes.isEmpty() && seasons.isNotEmpty()) {
            throw ErrorLoadingException("Die Staffeln konnten nicht geladen werden.")
        }

        newTvSeriesLoadResponse(details.title, seriesPage.url, TvType.TvSeries, episodes) {
            uniqueUrl = seriesUrl
            plot = details.plot
            posterUrl = details.poster
            tags = details.genres
            year = details.year
        }
    }

    private suspend fun seasonEpisodes(
        seriesUrl: String,
        season: BurningSeriesPages.Season,
        languages: List<String>,
    ): List<EpisodeRow> {
        for (language in languages) {
            val document = optionalPage("${season.path}/$language")?.document ?: continue
            val rows = BurningSeriesPages.episodes(document, seriesUrl).filter { it.season == season.number }
            if (rows.isNotEmpty()) return rows
        }
        return emptyList()
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val episode = tryParseJson<EpisodeData>(data) ?: return false
        val seen = Collections.synchronizedSet(mutableSetOf<String>())
        val emitted = AtomicBoolean(false)

        for ((language, episodePath) in episode.playbackPaths()) {
            val episodePage = playablePage(episodePath) ?: continue
            val hosterPaths = BurningSeriesPages.hosterPaths(episodePage.document, episodePath)
            val paths = listOf(episodePath) + hosterPaths

            for (path in paths) {
                val page = if (path == episodePath) episodePage else optionalPage(path) ?: continue
                val url = page.url
                val sources = BurningSeriesPages.publicSources(page.document, url)
                val label = BurningSeriesPages.languageName(language)
                for (media in sources.media) {
                    val link = media.uri.toString()
                    if (!seen.add(link)) continue
                    val type = when (media.format) {
                        VideoFormat.HLS -> ExtractorLinkType.M3U8
                        VideoFormat.DASH -> ExtractorLinkType.DASH
                        VideoFormat.FILE -> ExtractorLinkType.VIDEO
                    }
                    callback(newExtractorLink(name, "$name · $label", link, type) { referer = url })
                    emitted.set(true)
                }
                for (embed in sources.embeds) {
                    if (!seen.add(embed.toString())) continue
                    loadExtractor(embed.toString(), url, subtitleCallback) { link ->
                        if (!seen.add(link.url)) return@loadExtractor
                        callback(link)
                        emitted.set(true)
                    }
                }
            }
        }

        return emitted.get()
    }

    internal suspend fun episodeBrowserUrls(episode: EpisodeData): List<Pair<String, String>> = coroutineScope {
        episode.playbackPaths().map { (language, path) ->
            async { playablePage(path)?.let { language to it.url } }
        }.awaitAll().filterNotNull()
    }

    private suspend fun playablePage(path: String): BurningSeriesSite.Page? = optionalPage(path) { page ->
        BurningSeriesPages.hasPlayer(page.document, path, page.url)
    }

    private suspend fun requirePage(path: String, missingMessage: String): BurningSeriesSite.Page = try {
        site.get(path) ?: throw ErrorLoadingException(missingMessage)
    } catch (error: BurningSeriesSite.Unavailable) {
        val message = if (error.tlsFailure) {
            "Burning Series ist in diesem Netzwerk nicht erreichbar. Mindestens eine Adresse hat ein ungültiges HTTPS-Zertifikat geliefert."
        } else {
            "Burning Series ist in diesem Netzwerk momentan nicht erreichbar."
        }
        throw ErrorLoadingException(message)
    }

    private suspend fun optionalPage(
        path: String,
        accept: ((BurningSeriesSite.Page) -> Boolean)? = null,
    ): BurningSeriesSite.Page? = try {
        site.get(path, accept)
    } catch (_: BurningSeriesSite.Unavailable) {
        null
    }
}
