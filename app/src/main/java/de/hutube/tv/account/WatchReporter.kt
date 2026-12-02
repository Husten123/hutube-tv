package de.hutube.tv.account

import android.util.Log
import de.hutube.tv.data.Store
import de.hutube.tv.util.o
import de.hutube.tv.util.path
import de.hutube.tv.util.str
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.Locale
import kotlin.random.Random

/**
 * Meldet angeschaute Videos an YouTube (Verlauf + Wiedergabezeit), damit Verlauf,
 * "Weiterschauen" und Empfehlungen im echten Konto stimmen – auch auf dem Handy.
 * Abschaltbar in den Einstellungen ("Verlauf an YouTube senden").
 * Aus HuTube übernommen, angepasst an die TV-Anmeldung.
 */
object WatchReporter {
    private const val TAG = "WatchReporter"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private const val CPN_CHARS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_"

    private class Session(
        val videoId: String,
        val watchtimeUrl: String,
        val cpn: String,
        var lastReportedSec: Double = 0.0,
    )

    @Volatile private var session: Session? = null

    private fun enabled() = Profiles.signedIn && Store.settings.reportHistory

    private fun sep(url: String) = if (url.contains('?')) "&" else "?"

    /** Wird beim Start eines Videos aufgerufen. */
    fun start(videoId: String, startSec: Double) {
        session = null
        if (!enabled()) return
        scope.launch {
            runCatching {
                val r = InnerTube.post("player") {
                    put("videoId", videoId)
                    putJsonObject("playbackContext") {
                        putJsonObject("contentPlaybackContext") { put("html5Preference", "HTML5_PREF_WANTS") }
                    }
                }
                val tracking = r.o("playbackTracking")
                val pb = tracking.path("videostatsPlaybackUrl", "baseUrl").str() ?: return@runCatching
                val wt = tracking.path("videostatsWatchtimeUrl", "baseUrl").str() ?: ""
                val cpn = (1..16).map { CPN_CHARS[Random.nextInt(CPN_CHARS.length)] }.joinToString("")
                session = Session(videoId, wt, cpn, lastReportedSec = startSec)
                // "Video wurde gestartet" → erscheint im YouTube-Verlauf
                InnerTube.get("$pb${sep(pb)}ver=2&cpn=$cpn&fs=0&rt=0.0&cmt=${fmt(startSec)}&el=leanback")
            }.onFailure { Log.w(TAG, "Verlauf konnte nicht gemeldet werden", it) }
        }
    }

    /** Wiedergabezeit melden (regelmäßig, beim Pausieren und am Ende). */
    fun progress(videoId: String, positionSec: Double, durationSec: Double, playing: Boolean) {
        val s = session ?: return
        if (s.videoId != videoId || s.watchtimeUrl.isEmpty() || !enabled()) return
        val st = s.lastReportedSec
        val et = positionSec
        if (et <= st + 1 && playing) return
        s.lastReportedSec = et
        scope.launch {
            runCatching {
                InnerTube.get(
                    "${s.watchtimeUrl}${sep(s.watchtimeUrl)}ver=2&cpn=${s.cpn}&cmt=${fmt(et)}&st=${fmt(st)}&et=${fmt(et)}" +
                        "&len=${fmt(durationSec)}&state=${if (playing) "playing" else "paused"}&el=leanback&fs=1&volume=100&muted=0"
                )
            }
        }
    }

    fun stop() { session = null }

    private fun fmt(d: Double) = String.format(Locale.US, "%.3f", d.coerceAtLeast(0.0))
}
