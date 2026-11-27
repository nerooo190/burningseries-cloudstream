package dev.burningseries.cloudstream

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.actions.VideoClickAction
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.ui.result.LinkLoadingResult
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.txt
import dev.burningseries.cloudstream.BurningSeriesPages.EpisodeData

@CloudstreamPlugin
class BurningSeriesPlugin : Plugin() {
    override fun load(context: Context) {
        val provider = BurningSeriesProvider()
        registerMainAPI(provider)
        registerVideoClickAction(OpenEpisodeInBrowser(provider))
    }
}

private class OpenEpisodeInBrowser(private val provider: BurningSeriesProvider) : VideoClickAction() {
    override val name = txt("Auf Burning Series abspielen")
    override val sourceTypes = emptySet<ExtractorLinkType>()

    override fun shouldShow(context: Context?, video: ResultEpisode?): Boolean =
        video?.apiName == BurningSeriesPages.NAME

    override suspend fun runAction(
        context: Context?,
        video: ResultEpisode,
        result: LinkLoadingResult,
        index: Int?,
    ) {
        val activity = context as? Activity ?: return
        if (!shouldShow(context, video)) return
        val episode = tryParseJson<EpisodeData>(video.data) ?: return
        val urls = provider.episodeBrowserUrls(episode)
        if (urls.isEmpty()) {
            throw ErrorLoadingException("Für diese Folge wurde auf den erreichbaren Burning-Series-Adressen kein Hoster gefunden.")
        }

        uiThread {
            if (urls.size == 1) {
                activity.openEpisode(urls.single().second)
            } else {
                val labels = urls.map { BurningSeriesPages.languageName(it.first) }.toTypedArray()
                AlertDialog.Builder(activity)
                    .setTitle("Sprache auswählen")
                    .setItems(labels) { _, selected -> activity.openEpisode(urls[selected].second) }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
    }

    private fun Activity.openEpisode(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(this, "Kein Webbrowser verfügbar.", android.widget.Toast.LENGTH_LONG).show()
        }
    }
}
